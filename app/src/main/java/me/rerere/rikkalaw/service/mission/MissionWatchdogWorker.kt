package me.rerere.rikkalaw.service.mission

import android.content.Context
import android.util.Log
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.NetworkType
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import me.rerere.rikkalaw.data.agentrun.AgentRunBootRecovery
import org.koin.core.component.KoinComponent
import org.koin.core.component.get
import java.util.concurrent.TimeUnit

private const val TAG = "MissionWatchdog"

/**
 * Batch H — task watchdog.
 *
 * What we are trying to fix is ​​the most embarrassing kind of failure: while the task is running, the process is killed, the phone goes silent, and the user never receives a notification.
 * Previous recovery only occurs when ** the process is restarted ** ([AgentRunBootRecovery] + `MissionSupervisor.onBoot`),
 * And "processing" happens when the user takes the initiative to open the App - for a function that is said to be unattended, this means there is no recovery.
 *
 * The periodic task of WorkManager is the only entry point that can wake up the process according to the constraints of the system without relying on the user. This worker
 * Do not implement the recovery logic yourself, only do two existing things:
 * 1. [AgentRunBootRecovery.runRecovery]: Judge in-flight runs that exceed the threshold and have no movement as process_lost
 * (Incidentally, send an aggregate notification - this is what the user sees as "task interrupted");
 * 2. [MissionSupervisor.onBoot]: Determine whether to continue running or park based on the ledger status.
 *
 * Deliberately do not set network constraints: the recovery judgment is purely local reading of the library, and it should be run even if there is no network; the real continuation will be blocked again by the token/time budget.
 * The 15-minute interval is the lower limit of WorkManager periodic tasks, and is also the commitment of "task interruption will be discovered within 15 minutes at most."
 */
class MissionWatchdogWorker(
    appContext: Context,
    params: WorkerParameters,
) : CoroutineWorker(appContext, params), KoinComponent {

    override suspend fun doWork(): Result {
        return runCatching {
            get<AgentRunBootRecovery>().runRecovery()
            get<MissionSupervisor>().onBoot()
            Result.success()
        }.getOrElse { error ->
            // Do not throw scan failures to WorkManager's retry mechanism: here are all idempotent scans, just try again in the next cycle.
            Log.w(TAG, "watchdog sweep failed", error)
            Result.success()
        }
    }

    companion object {
        /** The name of a unique periodic task (KEEP policy: repeated enqueues do not stack). */
        const val UNIQUE_NAME: String = "rikkalaw_mission_watchdog"

        /** Scan interval: The minimum period allowed by WorkManager. */
        private const val INTERVAL_MINUTES = 15L

        /**
         * Platoon watchdog. Idempotent - using [ExistingPeriodicWorkPolicy.KEEP], existing schedules will not be reset.
         * So calling every cold start will not push the timer back all the time.
         */
        fun enqueue(context: Context) {
            runCatching {
                val request = PeriodicWorkRequestBuilder<MissionWatchdogWorker>(
                    INTERVAL_MINUTES,
                    TimeUnit.MINUTES,
                )
                    .setConstraints(
                        Constraints.Builder()
                            .setRequiredNetworkType(NetworkType.NOT_REQUIRED)
                            .build()
                    )
                    .build()
                WorkManager.getInstance(context.applicationContext).enqueueUniquePeriodicWork(
                    UNIQUE_NAME,
                    ExistingPeriodicWorkPolicy.KEEP,
                    request,
                )
            }.onFailure { Log.w(TAG, "unable to enqueue mission watchdog", it) }
        }
    }
}
