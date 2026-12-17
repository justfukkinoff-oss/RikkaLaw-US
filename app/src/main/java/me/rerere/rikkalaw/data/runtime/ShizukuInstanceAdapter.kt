package me.rerere.rikkalaw.data.runtime

import android.content.Context
import android.content.Intent
import android.net.Uri
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.update
import me.rerere.rikkalaw.shizuku.ShizukuManager
import me.rerere.rikkalaw.shizuku.ShizukuStatus
import rikka.shizuku.Shizuku

/**
 * Shizuku (including Sui): A privilege escalation channel at the same level as adb shell, root is its second dimension.
 *
 * `ShizukuStatus.READY` only indicates that the binder is alive and authorized to this application - the broker may be uid 2000 or
 * uid 0, so the capability is calculated according to [ShizukuManager.uid], and `root_exec` is bound to [Capability.PRIVILEGED_UID].
 * Squeezing these two things into one state will make it unexplainable when "Shizuku shows ready but root_exec keeps failing".
 */
class ShizukuInstanceAdapter(
    private val context: Context,
) : InstanceAdapter {

    override val kind: InstanceKind = InstanceKind.SHIZUKU

    private val version = MutableStateFlow(0L)

    private val binderReceived = object : Shizuku.OnBinderReceivedListener {
        override fun onBinderReceived() = invalidate()
    }

    private val binderDead = object : Shizuku.OnBinderDeadListener {
        override fun onBinderDead() = invalidate()
    }

    init {
        // The singleton adapter lives until the end of the process and therefore does not log out: the price of the listener is a static registration.
        runCatching { ShizukuManager.addBinderReceivedListener(binderReceived) }
        runCatching { ShizukuManager.addBinderDeadListener(binderDead) }
    }

    override fun observe(): Flow<List<RuntimeInstance>> = version.map { build(lastProbeAt = null) }

    /**
     * Shizuku's detection is cheap (one binder call), but doesn't have to be done every read - `observe()` already reads it once.
     * Keep the real read here so that "re-detection" has clear semantics: the status is asked at this moment.
     */
    override suspend fun probe(id: InstanceId?): List<RuntimeInstance> = build(lastProbeAt = System.currentTimeMillis())

    override fun backedToolNames(): Set<String> = setOf("shizuku_exec", "root_exec")

    override fun actions(id: InstanceId): List<InstanceAction> = when (val state = build(null).first().state) {
        is InstanceState.NeedsSetup -> when (state.step) {
            SetupStep.INSTALL_APP -> listOf(
                InstanceAction(ACTION_INSTALL, "Download Shizuku", SetupStep.INSTALL_APP),
            )

            SetupStep.START_SERVICE -> listOf(
                InstanceAction(ACTION_OPEN_APP, "Open the Shizuku app", SetupStep.START_SERVICE),
            )

            SetupStep.GRANT_PERMISSION -> listOf(
                InstanceAction(ACTION_REQUEST_PERMISSION, "Apply for Shizuku authorization", SetupStep.GRANT_PERMISSION),
            )

            else -> emptyList()
        }

        else -> emptyList()
    }

    override suspend fun invoke(id: InstanceId, actionId: String): ActionResult = when (actionId) {
        ACTION_INSTALL -> launch(
            Intent(Intent.ACTION_VIEW, Uri.parse("https://github.com/RikkaApps/Shizuku/releases/latest")),
            "Shizuku download page opened",
        )

        ACTION_OPEN_APP -> launch(
            context.packageManager.getLaunchIntentForPackage(SHIZUKU_PACKAGE)
                ?: Intent(Intent.ACTION_VIEW, Uri.parse("https://github.com/RikkaApps/Shizuku/releases/latest")),
            "Opened Shizuku",
        )

        ACTION_REQUEST_PERMISSION -> runCatching {
            ShizukuManager.requestPermission()
            ActionResult.Done
        }.getOrElse { ActionResult.Failed(it.message ?: "Unable to pop up authorization dialog box") }

        else -> ActionResult.Unsupported
    }

    override fun invalidate() {
        version.update { it + 1 }
    }

    private fun build(lastProbeAt: Long?): List<RuntimeInstance> {
        val status = runCatching { ShizukuManager.status(context) }.getOrDefault(ShizukuStatus.NOT_RUNNING)
        val uid = if (status == ShizukuStatus.READY) runCatching { ShizukuManager.uid() }.getOrNull() else null
        val capabilities =
            if (status == ShizukuStatus.READY) InstanceStateMappers.shizukuCapabilities(uid) else emptySet()

        val subtitle = when {
            status != ShizukuStatus.READY -> "Not available"
            uid == 0 -> "broker runs as root (uid 0)"
            uid != null -> "uid $uid (adb shell sibling)"
            else -> "Authorized"
        }

        return listOf(
            RuntimeInstance(
                id = InstanceId.local(InstanceKind.SHIZUKU),
                displayName = "Shizuku",
                subtitle = subtitle,
                state = InstanceStateMappers.shizuku(status),
                capabilities = capabilities,
                lastProbeAt = lastProbeAt,
            ),
        )
    }

    private fun launch(intent: Intent, message: String): ActionResult = runCatching {
        context.startActivity(intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        ActionResult.Launched(message)
    }.getOrElse { ActionResult.Failed(it.message ?: "Unable to open target interface") }

    private companion object {
        const val SHIZUKU_PACKAGE = "moe.shizuku.privileged.api"
        const val ACTION_INSTALL = "install"
        const val ACTION_OPEN_APP = "open_app"
        const val ACTION_REQUEST_PERMISSION = "request_permission"
    }
}
