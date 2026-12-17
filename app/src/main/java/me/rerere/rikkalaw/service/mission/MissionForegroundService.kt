package me.rerere.rikkalaw.service.mission

import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.os.IBinder
import android.os.PowerManager
import android.provider.Settings
import android.util.Log
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import me.rerere.rikkalaw.MISSION_ACTIVE_NOTIFICATION_CHANNEL_ID
import me.rerere.rikkalaw.R

private const val TAG = "MissionFgs"

/**
 * Batch H — resident front desk service for task wheels.
 *
 * Why it is needed: `ChatGenerationForegroundService` only covers the "one generation in progress" window.
 * The real long-distance running of the task is "between rounds" - supervising other events, running inspection orders, and issuing the next round. There may be a few minutes in between.
 * No build is running. During that period, the process did not have foreground service protection. After being recycled by the manufacturer's power saving policy, the process could only wait for the scan to be restarted.
 * The performance is "the task stops in a certain round for no reason".
 *
 * This service does not hold any task status (the authority of the status is the run ledger and task table), and only does two things:
 * 1. Keep the process in the foreground priority when there is a task running;
 * 2. Notify the user "There is a task running now, which round it is", and click to return to the task details.
 *
 * Deliberately not adding wake lock: the generation of the task round itself has the lock of ChatGenerationForegroundService.
 * Waiting between rounds does not require the CPU to be always on - what is important here is "not to be killed", not "not allowed to sleep".
 */
class MissionForegroundService : Service() {

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (active.isEmpty()) {
            stopForeground(STOP_FOREGROUND_REMOVE)
            stopSelfResult(startId)
            return START_NOT_STICKY
        }
        if (!startForegroundCompat()) {
            // The foreground service is rejected by the system (notification permission is turned off, background startup is restricted): Stop directly, don't leave an empty shell service.
            stopSelf(startId)
            return START_NOT_STICKY
        }
        // Do not use START_STICKY: it is meaningless to reschedule a service with no tasks running after the process is killed.
        // True recovery goes to MissionWatchdogWorker.
        return START_NOT_STICKY
    }

    private fun startForegroundCompat(): Boolean = try {
        val text = summaryText(active.values.firstOrNull().orEmpty(), active.size)
            .ifBlank { getString(R.string.notification_channel_mission_active) }
        val notification = NotificationCompat.Builder(this, MISSION_ACTIVE_NOTIFICATION_CHANNEL_ID)
            .setSmallIcon(R.drawable.small_icon)
            .setContentTitle(getString(R.string.notification_channel_mission_active))
            .setContentText(text)
            .setContentIntent(buildLaunchPendingIntent())
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setShowWhen(false)
            .setCategory(NotificationCompat.CATEGORY_PROGRESS)
            .setForegroundServiceBehavior(NotificationCompat.FOREGROUND_SERVICE_IMMEDIATE)
            .build()
        startForeground(NOTIFICATION_ID, notification)
        true
    } catch (error: Throwable) {
        // Android 12+ background startup restrictions/user permission to turn off notifications will come here. The task itself continues to run,
        // Just lose front-end protection - keep a log and let watchdog take care of it.
        Log.w(TAG, "Unable to start mission foreground service", error)
        false
    }

    private fun buildLaunchPendingIntent(): PendingIntent = PendingIntent.getActivity(
        this,
        0,
        packageManager.getLaunchIntentForPackage(packageName),
        PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
    )

    companion object {
        private const val ACTION_RECONCILE = "me.rerere.rikkalaw.action.RECONCILE_MISSION_FGS"
        private const val NOTIFICATION_ID = 2003
        private const val BATTERY_NOTIFICATION_ID = 2004

        /**
         * Running task: missionId → notification copy.
         *
         * Use a set instead of Boolean because two tasks (one scheduled and one manual) may be run in parallel on the mobile phone.
         * When finishing, you must remove your own item by id, otherwise the task that ends first will turn off the foreground protection of the other task.
         */
        private val active = java.util.concurrent.ConcurrentHashMap<String, String>()

        /**
         * Start running when there is a task: start the front desk service and register.
         *
         * Idempotent - repeated calls will only refresh the notification copy. Failure to start does not affect the task itself.
         */
        fun start(context: Context, missionId: String, label: String) {
            active[missionId] = label
            requestReconcile(context)
            maybeWarnBatteryOptimization(context)
        }

        /** Refresh notification when round/stage changes (does not change running status). */
        fun update(context: Context, missionId: String, label: String) {
            if (!active.containsKey(missionId)) return
            active[missionId] = label
            requestReconcile(context)
        }

        /** The end of a certain task: remove its registration; if there are no other tasks, remove the front desk service. */
        fun stop(context: Context, missionId: String) {
            active.remove(missionId)
            requestReconcile(context)
        }

        /**
         * Batch H — Power saving whitelist boot.
         *
         * The front-end service is not a death-free gold medal: the "power saving strategy/background cleanup" of domestic ROM will still kill the process. real
         * The safe way is to add the app to the battery optimization whitelist, but this step can only be clicked by the user, so what is done here is
         * **One-time, ignorable reminder** (at most once per process), rather than popping up every time it is started.
         *
         * Use system list page `ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS` instead
         * `ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS`: The latter requires additional application for sensitive permissions and application store
         * There are also restrictions, and the decision of "whether to add white" is directly given to a pop-up window, which makes it easier to be clicked by mistake.
         */
        private var batteryWarned = false

        private fun maybeWarnBatteryOptimization(context: Context) {
            if (batteryWarned) return
            batteryWarned = true
            runCatching {
                val power = context.getSystemService(Context.POWER_SERVICE) as? PowerManager ?: return
                if (power.isIgnoringBatteryOptimizations(context.packageName)) return
                val notifications = NotificationManagerCompat.from(context)
                if (!notifications.areNotificationsEnabled()) return
                val intent = Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS)
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                val pending = PendingIntent.getActivity(
                    context,
                    0,
                    intent,
                    PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
                )
                val notification = NotificationCompat.Builder(context, MISSION_ACTIVE_NOTIFICATION_CHANNEL_ID)
                    .setSmallIcon(R.drawable.small_icon)
                    .setContentTitle(context.getString(R.string.notification_channel_mission_active))
                    .setContentText("Long tasks may be interrupted by the system's power saving policy. It is recommended to add RikkaLaw to the battery optimization whitelist.")
                    .setContentIntent(pending)
                    .setAutoCancel(true)
                    .setOnlyAlertOnce(true)
                    .build()
                runCatching { notifications.notify(BATTERY_NOTIFICATION_ID, notification) }
            }.onFailure { Log.w(TAG, "battery optimization hint failed", it) }
        }

        /** Notification text: Display your own copy for single tasks, and display the count for multi-tasks. */
        internal fun summaryText(single: String, count: Int): String =
            if (count <= 1) single else "$count tasks are running"

        private fun requestReconcile(context: Context) {
            val app = context.applicationContext
            val intent = Intent(app, MissionForegroundService::class.java).apply {
                action = ACTION_RECONCILE
            }
            runCatching {
                if (active.isNotEmpty()) {
                    ContextCompat.startForegroundService(app, intent)
                } else {
                    // If it is running, use ordinary startService to deliver the "stop" status; if it is not running, it will throw.
                    // Fall into the trap of stopService below.
                    app.startService(intent)
                }
            }.recoverCatching {
                app.stopService(intent)
            }.onFailure {
                Log.w(TAG, "Unable to reconcile mission foreground service", it)
            }
        }
    }
}
