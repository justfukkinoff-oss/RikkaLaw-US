package me.rerere.rikkalaw.data.runtime

import android.content.Context
import android.content.Intent
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.update
import me.rerere.rikkalaw.data.ai.tools.local.TermuxIntegration

/**
 * Termux: Permanent shell, tmux session, apt, and transcribe capabilities that "must borrow the Termux tool chain".
 *
 * One thing you must be careful about: `RUN_COMMAND` will **timeout** instead of reporting an error when Termux is in the background, which behaves like
 * `AllowExternalAppsMissing`. This is not a fault, but "requires a foreground interaction", so it is mapped to
 * Possible actions for [SetupStep.ENABLE_FEATURE] instead of red errors.
 */
class TermuxInstanceAdapter(
    private val context: Context,
) : InstanceAdapter {

    override val kind: InstanceKind = InstanceKind.TERMUX

    private val version = MutableStateFlow(0L)

    /** The conclusion of the last smoke test; the process level is enough, and persistence is handled by verifiedAt of TermuxPreferences. */
    @Volatile
    private var lastProbe: TermuxProbeResult? = null

    @Volatile
    private var lastProbeAtMs: Long? = null

    override fun observe(): Flow<List<RuntimeInstance>> = version.map { build(lastProbeAtMs) }

    override suspend fun probe(id: InstanceId?): List<RuntimeInstance> {
        val result = mapState(TermuxIntegration.state(context))
            .takeIf { it != TermuxProbeResult.OK }
            ?: mapVerify(TermuxIntegration.verify(context))

        lastProbe = result
        lastProbeAtMs = System.currentTimeMillis()
        if (result == TermuxProbeResult.OK) {
            runCatching { TermuxIntegration.markVerifiedOk() }
        }
        version.update { it + 1 }
        return build(lastProbeAtMs)
    }

    override fun backedToolNames(): Set<String> = setOf(
        "termux_run_command",
        "termux_session_start",
        "termux_session_send",
        "termux_session_read",
        "termux_session_kill",
        "termux_session_list",
        "transcribe_audio_file",
        "whisper_status",
    )

    override fun actions(id: InstanceId): List<InstanceAction> {
        val state = build(lastProbeAtMs).first().state
        val step = (state as? InstanceState.NeedsSetup)?.step
        return when {
            step == SetupStep.INSTALL_APP -> listOf(
                InstanceAction(ACTION_OPEN_TERMUX, "Install/Open Termux", SetupStep.INSTALL_APP),
            )

            step == SetupStep.GRANT_PERMISSION -> listOf(
                InstanceAction(ACTION_OPEN_TERMUX, "Open Termux authorization", SetupStep.GRANT_PERMISSION),
            )

            step == SetupStep.ENABLE_FEATURE -> listOf(
                InstanceAction(ACTION_OPEN_TERMUX, "Bring Termux to the foreground", SetupStep.ENABLE_FEATURE),
            )

            else -> listOf(
                InstanceAction(ACTION_OPEN_TERMUX, "Open Termux", SetupStep.START_SERVICE),
            )
        }
    }

    override suspend fun invoke(id: InstanceId, actionId: String): ActionResult = when (actionId) {
        ACTION_OPEN_TERMUX -> runCatching {
            val intent = context.packageManager.getLaunchIntentForPackage(TERMUX_PACKAGE)
                ?: return ActionResult.Failed("Termux is not installed")
            context.startActivity(intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
            ActionResult.Launched("Switched to Termux; click \"Retest\" when you come back")
        }.getOrElse { ActionResult.Failed(it.message ?: "Can't open Termux") }

        else -> ActionResult.Unsupported
    }

    override fun invalidate() {
        version.update { it + 1 }
    }

    private fun build(lastProbeAt: Long?): List<RuntimeInstance> {
        val stateName = runCatching { TermuxIntegration.state(context) }
            .getOrDefault(TermuxIntegration.State.NOT_INSTALLED)
        val effective = lastProbe ?: mapState(stateName).takeIf { it != TermuxProbeResult.OK }
        val state = InstanceStateMappers.termux(effective)
        val capabilities = if (state is InstanceState.Ready) {
            setOf(Capability.SHELL_EXEC, Capability.INTERACTIVE_SESSION)
        } else {
            emptySet()
        }
        val subtitle = when {
            state is InstanceState.Ready -> "Installed · RUN_COMMAND available"
            stateName == TermuxIntegration.State.NOT_INSTALLED -> "Not installed"
            else -> "Not ready"
        }
        return listOf(
            RuntimeInstance(
                id = InstanceId.local(InstanceKind.TERMUX),
                displayName = "Termux",
                subtitle = subtitle,
                state = state,
                capabilities = capabilities,
                lastProbeAt = lastProbeAt,
            ),
        )
    }

    private fun mapState(state: TermuxIntegration.State): TermuxProbeResult = when (state) {
        TermuxIntegration.State.NOT_INSTALLED -> TermuxProbeResult.NOT_INSTALLED
        TermuxIntegration.State.NO_PERMISSION -> TermuxProbeResult.NO_PERMISSION
        // It is installed and has permissions: it only means "the channel is open". Whether it can actually run depends on the smoke test and leaves it to the probe's verify.
        TermuxIntegration.State.READY -> TermuxProbeResult.OK
    }

    private fun mapVerify(result: TermuxIntegration.VerifyResult): TermuxProbeResult = when (result) {
        TermuxIntegration.VerifyResult.NotInstalled -> TermuxProbeResult.NOT_INSTALLED
        TermuxIntegration.VerifyResult.NoPermission -> TermuxProbeResult.NO_PERMISSION
        TermuxIntegration.VerifyResult.AllowExternalAppsMissing -> TermuxProbeResult.ALLOW_EXTERNAL_APPS_MISSING
        TermuxIntegration.VerifyResult.Ok -> TermuxProbeResult.OK
        is TermuxIntegration.VerifyResult.UnexpectedOutput -> TermuxProbeResult.FAILED
        is TermuxIntegration.VerifyResult.OtherError -> TermuxProbeResult.FAILED
    }

    private companion object {
        const val TERMUX_PACKAGE = "com.termux"
        const val ACTION_OPEN_TERMUX = "open_termux"
    }
}
