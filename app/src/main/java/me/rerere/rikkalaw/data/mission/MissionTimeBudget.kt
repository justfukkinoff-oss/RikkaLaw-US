package me.rerere.rikkalaw.data.mission

/**
 * Batch H - Time dimension of the task: single round duration, deadline, closing window.
 *
 * All are pure functions, do not read the clock or touch IO: the caller passes `now` in, and the test can directly pin the time point.
 * It is placed in the data layer instead of the launcher because the three places need to share the same set of judgments——
 * `MissionLauncher` (how to run this round), `MissionSupervisor` (should we continue running), UI (how long is left).
 * Write the threshold in each of the three places, and sooner or later there will be a fight on the boundary.
 *
 * Semantic convention:
 * - **No deadline**: Each round is run according to [MissionLimits.roundTimeoutMinutes], and the ending window does not take effect.
 * - **With deadline**: timeout of this round = min (upper limit of single round, remaining time); refuse to start when remaining <= 0 (expired),
 * The supervisor will park the task to the user instead of letting the model continue to burn money in the "timed out" state.
 * - **Wrapper**: Remaining time <= wrapUpMinutes and > 0. The prompt word of this round will be appended with the ending command.
 * Request to stop opening new fronts and organize existing results into deliverables and report them.
 */
object MissionTimeBudget {

    /** The default upper limit for a single round is 60 minutes (increased from 30 starting from batch 4: a round of real tasks often runs for half an hour without being cleared). */
    const val DEFAULT_ROUND_MIN: Int = 60

    /** The upper and lower limits of a single round: less than 5 minutes, and the model will be pinched before it warms up. */
    const val MIN_ROUND_MIN: Int = 5

    /** The maximum limit for a single round: No matter how long it is, you should rely on checkpoints to continue running, rather than a hard run. */
    const val MAX_ROUND_MIN: Int = 180

    /** The closing window defaults to 10 minutes (consistent with the standard window; 5 minutes is not enough to organize the results into deliverables). */
    const val DEFAULT_WRAPUP_MIN: Int = 10

    /** The closing window is capped at 60 minutes (any longer and it’s not “closing”). */
    const val MAX_WRAPUP_MIN: Int = 60

    /** Time plan for a launch. */
    data class Plan(
        /** The upper limit of wall clock for this round of run. */
        val timeoutMs: Long,
        /** Whether to enter the closing round (the prompt word must be appended with the closing command). */
        val wrapUp: Boolean,
        /** The deadline has passed (or just arrived) and this round should not start. */
        val expired: Boolean,
        /** How many milliseconds are left before the deadline; null if there is no deadline. */
        val remainingMs: Long?,
    )

    fun clampRoundMinutes(minutes: Int): Int = minutes.coerceIn(MIN_ROUND_MIN, MAX_ROUND_MIN)

    fun clampWrapUpMinutes(minutes: Int): Int = minutes.coerceIn(0, MAX_WRAPUP_MIN)

    /**
     * Figure out how to run this round.
     *
     * @param now current time (epoch millis), injected by the caller.
     * @param defaultTimeoutMs The upper limit of a single round (used when the configuration is default or illegal).
     */
    fun plan(
        limits: MissionLimits,
        now: Long,
        defaultTimeoutMs: Long = DEFAULT_ROUND_MIN * 60_000L,
    ): Plan {
        val roundMs = clampRoundMinutes(limits.roundTimeoutMinutes) * 60_000L
        val deadline = limits.deadlineAt
            ?: return Plan(
                timeoutMs = roundMs,
                wrapUp = false,
                expired = false,
                remainingMs = null,
            )
        val remaining = deadline - now
        if (remaining <= 0L) {
            return Plan(timeoutMs = 0L, wrapUp = false, expired = true, remainingMs = remaining)
        }
        val wrapUpWindow = clampWrapUpMinutes(limits.wrapUpMinutes) * 60_000L
        return Plan(
            timeoutMs = minOf(roundMs, remaining).coerceAtLeast(1L),
            wrapUp = wrapUpWindow > 0L && remaining <= wrapUpWindow,
            expired = false,
            remainingMs = remaining,
        )
    }

    /** A description to the user that the deadline has expired (used for supervising park tasks and notification titles). */
    fun expiredReason(limits: MissionLimits): String =
        if (limits.deadlineAt == null) "The round limit has been reached" else "Task deadline has reached"

    /**
     * The command to append the ending wheel to the end of the prompt word. Deliberately write it short: What the model should do at this time is to close it, not continue planning.
     *
     * @param remainingMs remaining time; caller guaranteed > 0.
     */
    fun wrapUpDirective(remainingMs: Long): String {
        val minutes = (remainingMs / 60_000L).coerceAtLeast(1L)
        return """
            [System] There are about $minutes minutes left before the task deadline. This round is the final round.
            The closing wheel only does three things:
            1. Stop opening new fronts and do not start new research/reconstruction/experiments;
            2. Organize the completed parts into deliverables (update the output file and task-state.md in the workspace, and write down completed, unfinished, and next steps);
            3. Call mission_report to end this round: it will report done when it is completed, and it will report blocked if it is not completed and explain where it is stuck.
            Leave the unfinished parts to the next round or user, and don’t make up the results just to “look complete”.
        """.trimIndent()
    }

    /** Format remaining time (shared by UI and notification): `2h 05m` / `12m` / `<1m`. */
    fun formatRemaining(remainingMs: Long): String {
        if (remainingMs <= 0L) return "Expired"
        val minutes = remainingMs / 60_000L
        if (minutes <= 0L) return "<1m"
        val hours = minutes / 60
        val rest = minutes % 60
        return if (hours > 0) "${hours}h ${rest.toString().padStart(2, '0')}m" else "${minutes}m"
    }
}
