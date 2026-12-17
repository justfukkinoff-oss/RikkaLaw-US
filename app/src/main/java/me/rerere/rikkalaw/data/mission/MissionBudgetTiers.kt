package me.rerere.rikkalaw.data.mission

/**
 * Batch 4 — Task budget slot.
 *
 * The reason is that the default value is too low: old default `roundTimeoutMinutes=30 / maxResumeRounds=5 / tokenBudget=500_000`
 * In real tasks, it is only enough for one and a half rounds (a round of 60 minutes, dozens of tool calls often burns 150,000-300,000 tokens), most tasks are
 * The circuit breaker was shut down before work actually started. Instead of asking the user to adjust four numbers one by one, it is better to give him three gears with names.
 *
 * Only pure functions are placed here: mapping of gear → [MissionLimits], reverse check, and amount formatting. The UI is only responsible for setting the gear
 * Display as chip, display `null` as "custom".
 *
 * Agreement:
 * - The gear only controls four budget fields (single round minutes/continuation rounds/token budget/ending minutes),
 * Do not touch non-budget fields such as hooks, acceptance conditions, deadlines, requireConfirmation, etc.
 * - All values ​​have passed [MissionTimeBudget], even if the gear table is written incorrectly, no out-of-bounds values ​​will be written.
 * - [match] requires all four fields to be equal to be considered a hit; if one is missing, it is user-defined, and the UI will not guess.
 */
object MissionBudgetTiers {

    /**
     *Three preset gears.
     *
     * - [FAST]: Quick shot. It is suitable for tasks such as "check/make a short list" that can be completed within ten minutes.
     * - [STANDARD]: Default file. One round of 60 minutes × 12 rounds ≈ 12 hours of effective work, 3 million tokens.
     * - [LONG]: Long distance running. One round of 180 minutes × 40 rounds, with a closing window of 30 minutes, for “running all day” tasks.
     */
    enum class Tier(
        val roundTimeoutMinutes: Int,
        val maxResumeRounds: Int,
        val tokenBudget: Long,
        val wrapUpMinutes: Int,
    ) {
        FAST(roundTimeoutMinutes = 10, maxResumeRounds = 4, tokenBudget = 300_000L, wrapUpMinutes = 2),
        STANDARD(roundTimeoutMinutes = 60, maxResumeRounds = 12, tokenBudget = 3_000_000L, wrapUpMinutes = 10),
        LONG(roundTimeoutMinutes = 180, maxResumeRounds = 40, tokenBudget = 15_000_000L, wrapUpMinutes = 30),
    }

    /** The default gear when creating a new task. Consistent with the default value of [MissionLimits]. */
    val DEFAULT: Tier = Tier.STANDARD

    /**
     * Write the four budget fields of the stall into [limits], and leave the remaining fields (hooks/acceptance/deadline/confirmation required...) as they are.
     */
    fun apply(limits: MissionLimits, tier: Tier): MissionLimits = limits.copy(
        roundTimeoutMinutes = MissionTimeBudget.clampRoundMinutes(tier.roundTimeoutMinutes),
        maxResumeRounds = tier.maxResumeRounds.coerceAtLeast(0),
        tokenBudget = tier.tokenBudget.coerceAtLeast(0L),
        wrapUpMinutes = MissionTimeBudget.clampWrapUpMinutes(tier.wrapUpMinutes),
    )

    /** Back-checking: Only when all four budget fields are equal to a certain gear will the gear be returned; otherwise, null (= custom). */
    fun match(limits: MissionLimits): Tier? = Tier.entries.firstOrNull { tier ->
        tier.roundTimeoutMinutes == limits.roundTimeoutMinutes &&
            tier.maxResumeRounds == limits.maxResumeRounds &&
            tier.tokenBudget == limits.tokenBudget &&
            tier.wrapUpMinutes == limits.wrapUpMinutes
    }

    /** Budget conclusion for stalls (without localized wording, UI assembled with string templates). */
    fun summary(limits: MissionLimits): Summary = Summary(
        roundTimeoutMinutes = MissionTimeBudget.clampRoundMinutes(limits.roundTimeoutMinutes),
        maxResumeRounds = limits.maxResumeRounds.coerceAtLeast(0),
        tokenBudget = limits.tokenBudget.coerceAtLeast(0L),
        wrapUpMinutes = MissionTimeBudget.clampWrapUpMinutes(limits.wrapUpMinutes),
    )

    /**
     * Budget number display format: `3,000,000` → `3,000,000` (with thousandths),
     * If the magnitude is less than 10,000, give it directly to the number to avoid writing without information like `00,000`.
     */
    fun formatTokenBudget(tokens: Long): String {
        val safe = tokens.coerceAtLeast(0L)
        return buildString {
            val digits = safe.toString()
            digits.forEachIndexed { index, ch ->
                if (index > 0 && (digits.length - index) % 3 == 0) append(',')
                append(ch)
            }
        }
    }

    /** The carrier of [summary] prevents the UI from picking it up again. */
    data class Summary(
        val roundTimeoutMinutes: Int,
        val maxResumeRounds: Int,
        val tokenBudget: Long,
        val wrapUpMinutes: Int,
    )
}
