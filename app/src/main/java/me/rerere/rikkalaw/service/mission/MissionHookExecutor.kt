package me.rerere.rikkalaw.service.mission

import me.rerere.rikkalaw.data.mission.MissionEntity
import me.rerere.rikkalaw.data.mission.MissionHook
import me.rerere.rikkalaw.data.mission.MissionHookContext
import me.rerere.rikkalaw.data.mission.MissionHookSpec
import me.rerere.rikkalaw.data.mission.workspaceIdOrNull

/**
 * Batch F - Check the execution layer of the command (hook).
 *
 * A command from "User writes in settings" to "Getting exit code" only goes through this: expand the placeholder → run in the shell of the task workspace
 * → Truncate output. The execution environment is exactly the same as the model's own shell tool (same workspace, same proot/host shell),
 * So user-written `pytest -q` or `./verify.sh` behaves the same on both sides.
 *
 * The failure semantics are borne by [MissionHookOutcome], and the judgment logic is deliberately placed here instead of in the supervisor to facilitate single testing:
 * - The command ran and the exit code was non-0 → [MissionHookOutcome.failed];
 * - The hook of `block` fails → [MissionHookOutcome.blocking], the task stops;
 * - The hook of `warn` fails, or the command cannot be run at all (no workspace/shell crashes) → only records, does not block tasks.
 *
 * The last point is intentional: if the inspection infrastructure is broken, it does not mean that the work being inspected is broken. The same principle as token metering failure to stop health tasks.
 */
class MissionHookExecutor(
    private val shell: MissionHookShell,
) {

    /** Runs a hook; unconfigured (blank command) returns null, and the caller skips it entirely. */
    /**
     * @param status The final state name of this round of run (for ROUND_END / BEFORE_DONE)
     * @param tool The name of the tool that triggers this hook (for TOOL_BEFORE / TOOL_AFTER)
     *
     * The two placeholders used to share a parameter slot: tool hook stuffed the tool name into `status`, and
     * [MissionHookContext.tool] is always null, so `{tool}` is always expanded into an empty string.
     */
    suspend fun run(
        mission: MissionEntity,
        hook: MissionHook,
        round: Int,
        runId: String? = null,
        status: String? = null,
        tool: String? = null,
    ): MissionHookOutcome? {
        if (!hook.isRunnable) return null
        val workspaceId = mission.workspaceIdOrNull ?: return MissionHookOutcome(
            hook = hook,
            result = null,
            skippedReason = "Task has no workspace, check not executed",
        )
        val command = MissionHookSpec.expand(
            hook.command,
            MissionHookContext(
                missionId = mission.id,
                round = round,
                runId = runId,
                status = status,
                tool = tool,
            ),
        )
        val startedAt = System.currentTimeMillis()
        val result = runCatching {
            shell.execute(
                workspaceId = workspaceId,
                command = command,
                timeoutMs = hook.timeoutSec.coerceIn(
                    MissionHookSpec.MIN_TIMEOUT_SEC,
                    MissionHookSpec.MAX_TIMEOUT_SEC,
                ) * 1_000L,
            )
        }.getOrElse { error ->
            HookResult(error = error.message ?: error::class.simpleName ?: "unknown")
        }
        return MissionHookOutcome(
            hook = hook,
            result = result,
            durationMs = System.currentTimeMillis() - startedAt,
        )
    }
}

/** The result of a shell execution (decoupled from the `WorkspaceCommandResult` of the workspace module for easy testing). */
data class HookResult(
    val exitCode: Int = -1,
    val stdout: String = "",
    val stderr: String = "",
    val timedOut: Boolean = false,
    /** The reason why the command did not run at all (no workspace, process creation failed...). If it is not null, it is regarded as "no conclusion has been reached". */
    val error: String? = null,
) {
    /** Only when the run is actually completed and the exit code is 0 will it be considered passed. */
    val ok: Boolean get() = error == null && !timedOut && exitCode == 0

    /** A short description for the prompt/notification: stderr takes precedence on failure (the test framework's failure summary is usually there). */
    fun summary(maxChars: Int = MissionHookSpec.MAX_OUTPUT_CHARS): String {
        if (error != null) return "Not executed: $error"
        if (timedOut) return "Timeout not completed"
        val body = stderr.trim().ifEmpty { stdout.trim() }
        if (body.isEmpty()) return "exit=$exitCode (no output)"
        return "exit=$exitCode\n" + MissionHookSpec.clipOutput(body, maxChars)
    }
}

/** The conclusion after running a hook. */
data class MissionHookOutcome(
    val hook: MissionHook,
    /** null = Not running (no workspace). */
    val result: HookResult?,
    val durationMs: Long = 0,
    val skippedReason: String? = null,
) {
    /**
     * Got a clear conclusion of failure - **Execution infrastructure failure does not count**.
     *
     * `error != null` means the command did not run at all (no workspace, shell not ready, process creation failed, transient timeout).
     * That's a conclusion about the environment, not the work: treat it as a verification failure, any shell jitter will block
     *ROUND_END / BEFORE_DONE, the task is stuck - just in violation of the soft failure agreement written by the supervisor
     * (Infrastructure exceptions are logged and released. Only when the run is really completed and the exit is not 0 will it be considered failed).
     */
    val failed: Boolean get() = result != null && !result.ok && result.error == null

    /** Whether the task should be blocked: Block only when the hook of `block` gets a clear failure conclusion. */
    val blocking: Boolean get() = failed && hook.action.name.equals("BLOCK", ignoreCase = true)

    /** One line summary (for notice/journal detail). */
    fun describe(): String {
        val label = when (hook.whenKind.name) {
            "ROUND_END" -> "End of round inspection"
            "BEFORE_DONE" -> "Check before completion"
            "AFTER_FAILURE" -> "Check after failure"
            else -> "examine"
        }
        return when {
            skippedReason != null -> "$label: $skippedReason"
            result == null -> "$label: not executed"
            result.ok -> "$label: Passed"
            else -> "$label: Not passed \n${result.summary()}"
        }
    }
}

/**
 * The exit that actually goes to the shell to run the command. DI connects to `WorkspaceRepository.executeCommand`, and the test is directly implemented as a fake.
 *
 * Convention: The implementation does not throw exceptions; if it does, it will be pocketed as `HookResult.error` by [MissionHookExecutor].
 */
fun interface MissionHookShell {
    suspend fun execute(workspaceId: String, command: String, timeoutMs: Long): HookResult
}
