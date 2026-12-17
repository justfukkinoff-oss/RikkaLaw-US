package me.rerere.rikkalaw.service.mission

import android.util.Log
import me.rerere.rikkalaw.data.mission.MissionHook
import me.rerere.rikkalaw.data.mission.MissionHookContext
import me.rerere.rikkalaw.data.mission.MissionHookSpec
import me.rerere.rikkalaw.data.mission.MissionHookWhen
import me.rerere.rikkalaw.data.mission.MissionRepository
import me.rerere.rikkalaw.data.mission.limits
import me.rerere.rikkalaw.data.runevent.RunEventRepository
import me.rerere.rikkalaw.data.runevent.RunEventType

private const val TAG = "MissionToolHooks"

/**
 * Batch I — Tool-level hooks (PreToolUse/PostToolUse).
 *
 * The hook of Batch F only has three opportunities: "end of round/before completion/after failure", the granularity is too coarse: I want to "run lint after writing the file"
 * Or "block a dangerous command before running the shell", which can only happen after the round is over - by then the error has spread.
 *
 * Two opportunities are added here, the scope is still **only in the mission session** (session registered in [MissionSessions]):
 * - [MissionHookWhen.TOOL_BEFORE]: Run before tool execution. Failure of `block` will **intercept the call** (the tool will not execute,
 * The model received an error description); failures with `warn` are only logged. This is the position of "policy pre-positioning" - for example, disabling `git push`,
 * Disable `curl` from sending data.
 * - [MissionHookWhen.TOOL_AFTER]: Run after tool execution. Only observe, do not intercept (the tool has been executed, there is no point in blocking);
 * Failures are recorded in the run journal for the next round of handover and running report statistics (for example, "an error is reported every time after writing lint").
 *
 * Why put it outside [MissionEngine]: engine should not rely on shell (it must be testable in pure JVM),
 * The execution environment of the hook must be consistent with the model's own shell tool. After separation, both sides can be tested individually.
 */
class MissionToolHooks(
    private val missionRepository: MissionRepository,
    private val runEventRepository: RunEventRepository,
    private val executor: MissionHookExecutor,
) {

    /**
     * Execute the pre-hook; returning non-null means **interception**, and the content is the reason for the model to see.
     *
     * The failure semantics are consistent with batch F: the command cannot be run (no workspace / shell crashes) and will be allowed - check if the infrastructure is broken,
     * This does not mean there is a problem with this tool call.
     */
    suspend fun before(conversationId: String, toolName: String, argsJson: String): String? {
        val mission = missionFor(conversationId) ?: return null
        val hooks = MissionHookSpec.runnableForTool(mission.limits, MissionHookWhen.TOOL_BEFORE, toolName)
        if (hooks.isEmpty()) return null
        for (hook in hooks) {
            val outcome = executor.run(
                mission = mission,
                hook = hook,
                round = mission.resumeCount + 1,
                runId = mission.lastRunId,
                // Enter the tool name into `tool` and leave `status` blank: {tool} / {status} are two placeholders,
                // In the past, the status slot was shared, so `{tool}` would always be empty.
                tool = toolName,
            ) ?: continue
            if (outcome.skippedReason != null) {
                journal(mission.id, conversationId, mission.lastRunId, "tool_hook_skipped", outcome.describe())
                continue
            }
            if (!outcome.failed) continue
            journal(
                mission.id,
                conversationId,
                mission.lastRunId,
                if (outcome.blocking) "tool_hook_blocked" else "tool_hook_warn",
                "${toolName}: ${outcome.describe()}",
            )
            if (outcome.blocking) {
                return "Intercepted by the task's pre-check ($toolName). Check command: ${hook.command}\n${outcome.result?.summary().orEmpty()}"
            }
        }
        return null
    }

    /**
     * Execute post hook. Deliberately not returning results: the tool has been executed, and the failure here is only used for recording and statistics.
     *
     * @param outputJson tool output (after truncation), used as a reference for hook; does not participate in command expansion.
     */
    suspend fun after(conversationId: String, toolName: String, outputJson: String) {
        val mission = missionFor(conversationId) ?: return
        val hooks = MissionHookSpec.runnableForTool(mission.limits, MissionHookWhen.TOOL_AFTER, toolName)
        if (hooks.isEmpty()) return
        for (hook in hooks) {
            val outcome = executor.run(
                mission = mission,
                hook = hook,
                round = mission.resumeCount + 1,
                runId = mission.lastRunId,
                // Enter the tool name into `tool` and leave `status` blank: {tool} / {status} are two placeholders,
                // In the past, the status slot was shared, so `{tool}` would always be empty.
                tool = toolName,
            ) ?: continue
            when {
                outcome.skippedReason != null -> journal(
                    mission.id,
                    conversationId,
                    mission.lastRunId,
                    "tool_hook_skipped",
                    outcome.describe(),
                )
                outcome.failed -> journal(
                    mission.id,
                    conversationId,
                    mission.lastRunId,
                    "tool_hook_failed",
                    "$toolName: ${outcome.describe()}",
                )
                else -> Unit // Avoid hundreds of thousands of "passes" by not keeping track of transactions
            }
        }
    }

    private suspend fun missionFor(conversationId: String) = runCatching {
        val missionId = MissionSessions.missionIdFor(conversationId)
            ?: missionRepository.findActiveByConversation(conversationId)?.id
            ?: return@runCatching null
        missionRepository.getById(missionId)
    }.getOrNull()

    private suspend fun journal(
        missionId: String,
        conversationId: String,
        runId: String?,
        title: String,
        detail: String,
    ) {
        runCatching {
            runEventRepository.emit(
                type = RunEventType.NOTE,
                title = title,
                detail = detail.take(500),
                missionId = missionId,
                conversationId = conversationId,
                runId = runId,
            )
        }.onFailure { Log.w(TAG, "tool hook journal failed ($title)", it) }
    }
}
