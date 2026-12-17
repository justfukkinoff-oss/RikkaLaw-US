package me.rerere.rikkalaw.service.mission

import me.rerere.rikkalaw.data.mission.AcceptanceCheck
import me.rerere.rikkalaw.data.mission.AcceptanceCheckSpec
import me.rerere.rikkalaw.data.mission.AcceptanceKind
import me.rerere.rikkalaw.data.mission.AcceptanceOutcome
import me.rerere.rikkalaw.data.mission.MissionEntity
import me.rerere.rikkalaw.data.mission.limits
import me.rerere.rikkalaw.data.mission.workspaceIdOrNull

/**
 * Batch H — the execution layer for structured acceptance.
 *
 * All judgments go through the shell of the task workspace (the same [MissionHookShell] exit as [MissionHookExecutor]),
 * Do not open a separate file API. In this way, the world seen by the acceptance and the world seen by the model are the same:
 * The model is written into the rootfs file using the `workspace_*` tool, which is also recognized by `test -e`; the user runs `pytest` in the workspace,
 * The same result is obtained when running the same command. If there is one less layer of abstraction, there will be one less point where "the tool is said to be written, but the acceptance is said to be unavailable."
 *
 * The semantics are consistent with the inspection command of batch F:
 * - It is determined that it cannot run (no workspace / shell crashes) → [AcceptanceOutcome.passed] = null, no blocking;
 * Infrastructure failure does not equate to substandard work.
 * - [AcceptanceKind.MANUAL] only logs, does not block.
 * - Blocking is only considered if you get a clear fail (exit code is non-0, file does not exist, substring is missing).
 */
class MissionAcceptanceVerifier(
    private val shell: MissionHookShell,
) {

    /** Run one by one for acceptance; if any one fails to run, it will only affect itself and will not interrupt the entire batch. */
    suspend fun verify(
        mission: MissionEntity,
        runId: String? = null,
    ): List<AcceptanceOutcome> {
        val checks: List<AcceptanceCheck> = mission.limits.acceptanceChecks
        if (checks.isEmpty()) return emptyList()
        val workspaceId = mission.workspaceIdOrNull
            ?: return checks.map { AcceptanceOutcome(it, passed = null, detail = "The task has no workspace and the acceptance has not been executed.") }
        val results = mutableListOf<AcceptanceOutcome>()
        checks.forEach { check -> results.add(runOne(workspaceId, check)) }
        return results
    }

    private suspend fun runOne(workspaceId: String, check: AcceptanceCheck): AcceptanceOutcome {
        if (!check.machineCheckable) {
            return AcceptanceOutcome(check, passed = null, detail = "Manual confirmation items")
        }
        val command = commandFor(check) ?: return AcceptanceOutcome(check, passed = null, detail = "Condition is incomplete")
        val timeoutMs = check.timeoutSec.coerceIn(
            AcceptanceCheckSpec.MIN_TIMEOUT_SEC,
            AcceptanceCheckSpec.MAX_TIMEOUT_SEC,
        ) * 1_000L
        val result = runCatching { shell.execute(workspaceId, command, timeoutMs) }
            .getOrElse { error ->
                HookResult(error = error.message ?: error::class.simpleName ?: "unknown")
            }
        if (result.error != null) {
            return AcceptanceOutcome(check, passed = null, detail = "Not executed: ${result.error}")
        }
        if (result.timedOut) {
            return AcceptanceOutcome(check, passed = false, detail = "Judgment timeout is not completed")
        }
        return when (check.kind) {
            AcceptanceKind.MIN_BYTES -> {
                val actual = result.stdout.trim().toLongOrNull()
                if (actual == null) {
                    AcceptanceOutcome(check, passed = null, detail = "Unable to read file size")
                } else {
                    val need = check.value ?: 0L
                    AcceptanceOutcome(
                        check,
                        passed = actual >= need,
                        detail = if (actual >= need) "" else "actual ${actual} bytes",
                    )
                }
            }

            else -> AcceptanceOutcome(
                check,
                passed = result.exitCode == 0,
                detail = if (result.exitCode == 0) "" else result.summary(MAX_DETAIL_CHARS),
            )
        }
    }

    /**
     * Translate an acceptance into a shell command. The path and substring are all escaped with single quotes - spaces, quotes, etc. appear in the acceptance command.
     * `$` is the norm (e.g. `grep 'TODO:'`), misspelling a character will give false pass/fail.
     */
    private fun commandFor(check: AcceptanceCheck): String? {
        val target = check.target
        return when (check.kind) {
            AcceptanceKind.COMMAND -> target
            AcceptanceKind.FILE_EXISTS -> "test -e ${shellQuote(target)}"
            AcceptanceKind.FILE_CONTAINS ->
                "grep -qF -- ${shellQuote(target)} ${shellQuote(check.path)}"
            AcceptanceKind.FILE_NOT_CONTAINS ->
                "! grep -qF -- ${shellQuote(target)} ${shellQuote(check.path)}"
            AcceptanceKind.MIN_BYTES -> "wc -c < ${shellQuote(target)}"
            AcceptanceKind.MANUAL -> null
        }
    }

    companion object {
        private const val MAX_DETAIL_CHARS = 400

        /** POSIX single quote escape: turn `''` into `'\'''`. */
        fun shellQuote(raw: String): String = "'" + raw.replace("'", "'\\''") + "'"
    }
}
