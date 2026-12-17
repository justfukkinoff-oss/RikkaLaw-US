package me.rerere.rikkalaw.service.mission

/**
 * B1 (Batch A · Mission Runtime) — prompt assembly for the mission runtime, as pure functions.
 *
 * Three products, all Chinese, all plain strings:
 * - [MissionContinueComposer.composeDirective]: the standing mission rules
 *   (MISSION_DIRECTIVE) that the launcher injects when a mission starts / a mission
 *   conversation is created.
 * - [MissionContinueComposer.compose]: the handoff prompt the supervisor injects when it
 *   auto-continues a mission whose previous round stopped before completion.
 * - [MissionContinueComposer.composeRework]: the prompt for a user-rejected delivery
 * (Batch D review gate), carrying the change request back to the model.
 *
 * No Android / Room dependencies — everything here is string building.
 */
data class HandoffContext(
    val title: String,
    /** The mission's stated goal (main objective). */
    val goal: String,
    /** Goal-breakdown items that are still open; empty when the mission has no breakdown. */
    val goalsChecked: List<String>,
    /** Produced artifact paths. */
    val artifacts: List<String>,
    /** Tail of the previous round's output; null/blank omits the section. */
    val lastRunTail: String?,
    /** 1-based number of the round being composed for. */
    val round: Int,
    val maxRounds: Int,
    /**
     * Batch F — Contents of `task-state.md` left over from the previous round (rendered into chunks). Empty = no injection.
     *
     * This is the piece that should be at the top of the handover strip: it is more structured than the "800 words at the end of the previous round" and is the only long-term memory that spans the round.
     */
    val stateBlock: String? = null,
    /**
     * Batch F — Failure output from the last end-of-round/post-failure check. If it is not empty, put it on top as "Fix this first" instead of letting the model discover it by itself.
     */
    val checkNote: String? = null,
    /**
     * Batch F - The current round of facts (number of tool calls, number of products, run status) summarized by the system from the journal. More reliable than model readme.
     */
    val roundDigest: String? = null,
)

object MissionContinueComposer {

    /** At most this many artifacts are listed; the rest collapse into `"…et N pieces"` (N = total count). */
    const val MAX_ARTIFACTS: Int = 20

    /** The previous round's tail is capped at this many characters. */
    const val MAX_TAIL_CHARS: Int = 800

    /** Batch F - Check the truncated length of failed output before entering the handoff prompt. */
    const val MAX_CHECK_CHARS: Int = 1_500

    /**
     * The standing mission directive, injected by the launcher (MISSION_DIRECTIVE).
     *
     * States: the agent is in mission mode; the mission title + goal + breakdown; outputs
     * go into the workspace; declare completion via `mission_report(done)` with a delivery
     * summary; declare a blockage via `mission_report(blocked)` with the reason; the system
     * will nudge when a round stops with the mission unfinished.
     */
    fun composeDirective(title: String, goal: String, goals: List<String>): String = buildString {
        appendLine("[Task Mode] You are now in task mode: please progress independently around the tasks below until they are completed or user intervention is truly required.")
        appendLine()
        appendLine("Task: $title")
        appendLine("Target: $goal")
        if (goals.isNotEmpty()) {
            appendLine()
            appendLine("Goal breakdown:")
            for (item in goals) appendLine("- $item")
        }
        appendLine()
        appendLine("Require:")
        appendLine("- Please put the output into the workspace: place it first before continuing, don't just describe the results in the conversation.")
        appendLine(me.rerere.rikkalaw.data.mission.MissionTaskState.directiveRule())
        appendLine("- When the task is completed, call mission_report(done) to declare completion and attach a delivery summary (what was done, where is the product).")
        appendLine("- When it is indeed stuck (requires user decision/permission/information), call mission_report(blocked) to declare and explain the reason.")
        appendLine("- If you stop but the task is not completed, the system will remind you to continue; please do not pretend to be completed when it is not completed.")
    }.trimEnd()

    /**
     * Compose the continuation handoff for a mission whose previous round stopped unfinished.
     *
     * Layout (Chinese, section order fixed):
     * 1. `[Mission Supervisor]` opener — the previous round stopped with the mission unfinished, keep going;
     * 2. mission title + goal;
     * 3. still-open goal-breakdown items (section omitted when the list is empty);
     * 4. produced artifacts — first [MAX_ARTIFACTS] listed, the remainder collapsed into
     * `"…etc. N pieces"` where N is the total artifact count; `"(None yet)"` when there are none;
     * 5. the previous round's tail, trimmed and capped at [MAX_TAIL_CHARS] characters
     *    (section omitted when null/blank);
     * 6. the round line `"This is the round/maxRounds round"`;
     * 7. closing rules: don't redo finished work; declare done/blocked via `mission_report`.
     */
    fun compose(ctx: HandoffContext): String = buildString {
        appendLine("[Task Supervision] The previous round was not completed, please continue to advance this task.")
        appendLine()
        appendLine("Task: ${ctx.title}")
        appendLine("Target: ${ctx.goal}")
        if (ctx.goalsChecked.isNotEmpty()) {
            appendLine()
            appendLine("Goal breakdown (unfinished items):")
            for (item in ctx.goalsChecked) appendLine("- $item")
        }
        val check = ctx.checkNote?.trim()?.takeIf { it.isNotEmpty() }
        if (check != null) {
            appendLine()
            appendLine("The last round of inspection did not pass, please fix it first before continuing with others:")
            appendLine(check.take(MAX_CHECK_CHARS))
        }
        val state = ctx.stateBlock?.trim()?.takeIf { it.isNotEmpty() }
        if (state != null) {
            appendLine()
            appendLine(state)
        }
        appendLine()
        if (ctx.artifacts.isEmpty()) {
            appendLine("List of products produced: (none yet)")
        } else {
            appendLine("Produced list:")
            for (artifact in ctx.artifacts.take(MAX_ARTIFACTS)) appendLine("- $artifact")
            if (ctx.artifacts.size > MAX_ARTIFACTS) {
                appendLine("...etc. ${ctx.artifacts.size} items")
            }
        }
        val digest = ctx.roundDigest?.trim()?.takeIf { it.isNotEmpty() }
        if (digest != null) {
            appendLine()
            appendLine("System records (actual execution facts of the previous round, not self-report):")
            appendLine(digest)
        }
        val tail = ctx.lastRunTail?.trim()?.takeIf { it.isNotEmpty() }
        if (tail != null) {
            appendLine()
            appendLine("End of last round:")
            appendLine(tail.take(MAX_TAIL_CHARS))
        }
        appendLine()
        appendLine("This is round ${ctx.round}/${ctx.maxRounds}.")
        appendLine()
        appendLine("Please keep moving forward and do not redo the completed parts; when the task is completed, use mission_report(done) to declare completion, and when it is indeed stuck, use mission_report(blocked) to explain the reason.")
    }.trimEnd()

    /**
     * Batch D — prompt for a rework round after the user rejects a delivery in REVIEW.
     *
     * Blank [feedback] is allowed: the round then self-checks against the mission goals and
     * acceptance criteria instead of following specific notes. The closing line keeps the
     * signal contract (`mission_report(done)`) so the reworked delivery goes through the same
     * confirmation gate again.
     */
    fun composeRework(feedback: String): String = buildString {
        appendLine("[Reject for acceptance] The user checked the last round of delivery and believed that it still needs modification.")
        val notes = feedback.trim()
        if (notes.isNotEmpty()) {
            appendLine()
            appendLine("Modification comments:")
            appendLine(notes)
        } else {
            appendLine()
            appendLine("Modification comments: If not filled in, please check yourself against the task objectives and acceptance criteria and make up for the deficiencies.")
        }
        appendLine()
        appendLine("Please re-execute and deliver accordingly. Do not redo parts that already meet the requirements; call mission_report(done) again after completion.")
    }.trimEnd()

    /**
     * Batch F - Rework prompt when pre-completion check fails.
     *
     * The difference between [composeRework] (user callback): the criterion here is **the exit code of a real command**, not human opinion.
     * So the wording needs to be tougher: first state clearly "your done did not pass the check", then post the command and output, and finally ask for revision and re-statement.
     * Check output may be long, truncated to [MAX_CHECK_CHARS] and tail retained (failure summary usually at the end).
     */
    fun composeCheckFailure(
        command: String,
        output: String,
        round: Int,
        maxCheckFailures: Int,
    ): String = buildString {
        appendLine("[Check failed] You declared completion, but the check command run by the system failed - this delivery is not considered completed.")
        appendLine()
        appendLine("Check command: ${command.trim()}")
        appendLine("Output:")
        appendLine(me.rerere.rikkalaw.data.mission.MissionHookSpec.clipOutput(output, MAX_CHECK_CHARS))
        appendLine()
        appendLine("This is the ${round}th rework (the upper limit is $maxCheckFailures times; after exceeding the limit, the task will be stopped and handed over to the user).")
        appendLine("Please modify the failed items above and do not redo the parts that have passed; call mission_report(done) again after repairing.")
    }.trimEnd()
}
