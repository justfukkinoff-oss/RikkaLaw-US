package me.rerere.rikkalaw.data.mission

import kotlinx.serialization.Serializable

/**
 * Batch F — Custom check command (hook) for the task.
 *
 * The task is run unattended, so "did you finish it/did you do it correctly?" You cannot rely solely on the model's self-report. A hook is a
 * Shell commands executed at fixed timing: exit code 0 = pass, non-0 = fail. It removes "acceptance" from prompt
 * The request becomes a system executable gate.
 *
 * Three opportunities ([MissionHookWhen]):
 * - [WHEN_ROUND_END] - The end of a round and before the supervisor is ready to continue running. When it fails, you can choose to stop the task directly, or just
 * Bring the failure output into the next round of handover prompts (let the model repair itself).
 * - [WHEN_BEFORE_DONE] - After the model declares completion with `mission_report(done)`, but before the task is actually closed.
 * Failure = not considered completed, treat the check output as a rework requirement and run another round (limited by [MissionLimits.maxCheckFailures]).
 * - [WHEN_AFTER_FAILURE]——When this round of run ends with failure/timeout/process loss. for collecting on-site (logs, dumpsys),
 * The output will enter the next round of handover prompts.
 *
 * Storage: This object is serialized into `missions.limits_json` ([MissionLimits.hooks]), **no new columns, no migration**.
 * All fields have default values. The hooks solved by the old task are empty lists, and the behavior is exactly the same as batch E.
 *
 * The command is executed in the FILES root directory of the workspace (the same shell environment as the model's own shell tool). Supported placeholders
 * Expanded by [MissionHookSpec.expand]: `{mission}` `{round}` `{run}` `{status}`.
 */
@Serializable
data class MissionHook(
    /** The name of [MissionHookWhen] (lowercase), unknown values ​​are treated as [WHEN_ROUND_END]. */
    @kotlinx.serialization.SerialName("when")
    val at: String = WHEN_ROUND_END,
    /** Shell command to be executed; blank = not configured ([isRunnable] is false, the entire execution path is skipped directly). */
    val command: String = "",
    /** Timeout (in seconds) for a single command, [MissionHookSpec.sanitize] will be clamped to 5..1800. */
    val timeoutSec: Int = 120,
    /** Action on failure: [ACTION_BLOCK] block, [ACTION_WARN] just log and continue. */
    val failAction: String = ACTION_BLOCK,
    /**
     * Batch I — Tool matching for tool-level hooks (only used by [WHEN_TOOL_BEFORE] / [WHEN_TOOL_AFTER]).
     *
     * Empty = matches all tools; supports wildcards like `workspace_*` (`*` matches any suffix) and exact names.
     *Written as `write_*`, you can run lint only after writing the file, instead of running it every time you read the file.
     */
    val tool: String = "",
) {

    val whenKind: MissionHookWhen get() = MissionHookWhen.parse(at)

    val action: MissionHookAction get() = MissionHookAction.parse(failAction)

    /** A blank command is regarded as "this hook is not configured", and the execution layer is short-circuited accordingly. */
    val isRunnable: Boolean get() = command.isNotBlank()

    companion object {
        const val WHEN_ROUND_END: String = "round_end"
        const val WHEN_BEFORE_DONE: String = "before_done"
        const val WHEN_AFTER_FAILURE: String = "after_failure"
        const val WHEN_TOOL_BEFORE: String = "tool_before"
        const val WHEN_TOOL_AFTER: String = "tool_after"

        const val ACTION_BLOCK: String = "block"
        const val ACTION_WARN: String = "warn"
    }
}

/** The execution timing of the hook. */
enum class MissionHookWhen {
    ROUND_END,
    BEFORE_DONE,
    AFTER_FAILURE,
    /** Batch I — before tool execution (interceptable). */
    TOOL_BEFORE,
    /** Batch I — after tool execution (observation only, no interception). */
    TOOL_AFTER;

    /** The name used for serialization (lowercase), consistent with [MissionHook.when]. */
    val wireName: String get() = name.lowercase()

    companion object {
        /** Relaxed parsing: case-insensitive, unknown values ​​return [ROUND_END] (it is better to check once more than to discard silently). */
        fun parse(raw: String?): MissionHookWhen {
            val normalized = raw?.trim()?.lowercase().orEmpty()
            return entries.firstOrNull { it.wireName == normalized } ?: ROUND_END
        }
    }
}

/** Action when hook fails. Unknown values ​​​​are handled as [BLOCK] - if the check is configured, it will default to a hard door. */
enum class MissionHookAction {
    BLOCK,
    WARN;

    companion object {
        fun parse(raw: String?): MissionHookAction {
            val normalized = raw?.trim()?.lowercase().orEmpty()
            return entries.firstOrNull { it.name.lowercase() == normalized } ?: BLOCK
        }
    }
}

/** Replacement context for [MissionHookSpec.expand]. */
data class MissionHookContext(
    val missionId: String,
    val round: Int,
    val runId: String? = null,
    /** The final state name of this round of run (COMPLETED / FAILED / TIMED_OUT...), null if unknown. */
    val status: String? = null,
    /** Batch I - The name of the tool that triggered this hook (for tool-level hooks). */
    val tool: String? = null,
)

/**
 * Pure rules for hooks: pick out commands at a certain time, clean user input, expand placeholders.
 *
 * All are pure functions that do not rely on Android/Room and run directly in the bare JVM single test (see `MissionHookSpecTest`).
 */
object MissionHookSpec {

    /** A task can have at most this many hooks (maximum one for each opportunity, leaving a margin). */
    const val MAX_HOOKS: Int = 8

    /** Upper limit on command strings to prevent cramming the entire script into a JSON column. */
    const val MAX_COMMAND_CHARS: Int = 2_000

    const val MIN_TIMEOUT_SEC: Int = 5
    const val MAX_TIMEOUT_SEC: Int = 1_800

    /** The truncated length before the failed output enters the prompt word. */
    const val MAX_OUTPUT_CHARS: Int = 2_000

    /** Cleaning: discard empty commands, clamp timeouts, normalize timing/action names, truncate by upper limit. The order remains as given by the user. */
    fun sanitize(hooks: List<MissionHook>): List<MissionHook> = hooks
        .asSequence()
        .filter { it.command.isNotBlank() }
        .take(MAX_HOOKS)
        .map { hook ->
            hook.copy(
                at = hook.whenKind.wireName,
                command = hook.command.trim().take(MAX_COMMAND_CHARS),
                timeoutSec = hook.timeoutSec.coerceIn(MIN_TIMEOUT_SEC, MAX_TIMEOUT_SEC),
                failAction = hook.action.name.lowercase(),
            )
        }
        .toList()

    /** All executable hooks at a certain time (usually 0 or 1). */
    fun runnable(limits: MissionLimits, at: MissionHookWhen): List<MissionHook> =
        limits.hooks.filter { it.whenKind == at && it.isRunnable }

    /** Pack the three commands into limits.hooks (empty commands are automatically discarded). */
    fun of(
        roundEnd: String = "",
        beforeDone: String = "",
        afterFailure: String = "",
        failAction: String = MissionHook.ACTION_BLOCK,
    ): List<MissionHook> = sanitize(
        listOf(
            MissionHook(at = MissionHook.WHEN_ROUND_END, command = roundEnd, failAction = failAction),
            MissionHook(at = MissionHook.WHEN_BEFORE_DONE, command = beforeDone, failAction = failAction),
            MissionHook(at = MissionHook.WHEN_AFTER_FAILURE, command = afterFailure, failAction = failAction),
        )
    )

    /**
     * Batch I — Whether the tool name matches the hook's `tool` field. The empty pattern matches everything; `*` can only appear at the end.
     */
    fun matchesTool(hook: MissionHook, toolName: String): Boolean {
        val pattern = hook.tool.trim()
        if (pattern.isEmpty()) return true
        if (pattern == "*") return true
        return if (pattern.endsWith("*")) {
            toolName.startsWith(pattern.dropLast(1))
        } else {
            toolName.equals(pattern, ignoreCase = true)
        }
    }

    /** A certain timing + a hook to be executed under a certain tool (cleaned, user order maintained). */
    fun runnableForTool(limits: MissionLimits, at: MissionHookWhen, toolName: String): List<MissionHook> =
        limits.hooks.filter { it.whenKind == at && it.isRunnable && matchesTool(it, toolName) }

    /** Get the first command at a certain time (for single-line editing in the UI); if not, the string is empty. */
    fun commandFor(limits: MissionLimits, at: MissionHookWhen): String =
        limits.hooks.firstOrNull { it.whenKind == at }?.command.orEmpty()

    /**
     * Batch I — Editor syntax for tool-level hooks (one per line):
     *
     * ```
     * Before: workspace_write_* | ./precheck.sh # Interception before execution
     * After: workspace_* | ./lint.sh # Observe after execution
     * ```
     *
     * When `*` is omitted, it will be treated as "all tools"; the command can have the `{tool}` placeholder. The failed action inherits the switch of the entire task
     * ([actionOf]), so the editor does not need to ask again "should the failure be blocked or just remembered".
     */
    fun parseToolHookLines(text: String, failAction: String): List<MissionHook> =
        text.lineSequence()
            .map { it.trim() }
            .filter { it.isNotEmpty() && !it.startsWith("#") }
            .mapNotNull { line ->
                val colon = line.indexOfFirst { it == ':' }
                if (colon <= 0) return@mapNotNull null
                val rawWhen = line.substring(0, colon).trim().lowercase()
                val at = when (rawWhen) {
                    "forward", "before", "tool_before" -> MissionHook.WHEN_TOOL_BEFORE
                    "back", "after", "tool_after" -> MissionHook.WHEN_TOOL_AFTER
                    else -> return@mapNotNull null
                }
                val rest = line.substring(colon + 1).trim()
                if (rest.isEmpty()) return@mapNotNull null
                val parts = rest.split("|").map { it.trim() }
                val tool = if (parts.size >= 2) parts[0] else ""
                val command = if (parts.size >= 2) parts.drop(1).joinToString("|").trim() else rest
                if (command.isEmpty()) return@mapNotNull null
                MissionHook(at = at, command = command, tool = tool, failAction = failAction)
            }
            .toList()

    /** Reverse: Render tool-level hooks back to the editor text (time/after-failure hooks are not shown here). */
    fun toToolHookLines(hooks: List<MissionHook>): String =
        hooks.filter { it.whenKind == MissionHookWhen.TOOL_BEFORE || it.whenKind == MissionHookWhen.TOOL_AFTER }
            .joinToString("\n") { hook ->
                val prefix = if (hook.whenKind == MissionHookWhen.TOOL_BEFORE) "forward" else "back"
                if (hook.tool.isBlank()) "$prefix: ${hook.command}" else "$prefix: ${hook.tool} | ${hook.command}"
            }

    /** All hooks share one failure action (the UI has only one switch); the first one shall prevail, if not, BLOCK. */
    fun actionOf(limits: MissionLimits): MissionHookAction =
        limits.hooks.firstOrNull()?.action ?: MissionHookAction.BLOCK

    /**
     * Expand placeholders in commands. Only known keys are replaced, unknown `{...}` are left intact (the shell's own curly brace syntax is not affected).
     */
    fun expand(command: String, ctx: MissionHookContext): String {
        if (command.isEmpty()) return command
        var out = command
        out = out.replace("{mission}", ctx.missionId)
        out = out.replace("{round}", ctx.round.toString())
        out = out.replace("{run}", ctx.runId.orEmpty())
        out = out.replace("{status}", ctx.status.orEmpty())
        out = out.replace("{tool}", ctx.tool.orEmpty())
        return out
    }

    /** Truncate long output: keep the tail (the reason for failure is almost always at the end) and note how many characters were omitted. */
    fun clipOutput(raw: String, maxChars: Int = MAX_OUTPUT_CHARS): String {
        val text = raw.trim()
        if (text.length <= maxChars) return text
        val head = "…(omit ${text.length - maxChars} characters)\n"
        return head + text.takeLast(maxChars)
    }
}
