package me.rerere.rikkalaw.ui.components.message

/** Set the upper limit of "number of steps displayed when folding" in the settings. The slider number is 0.., and the next higher is "all". */
internal const val THINKING_STEPS_VISIBLE_MAX = 10

/** Sentinel values ​​for storage: not collapsed, all steps shown. */
internal const val THINKING_STEPS_VISIBLE_ALL = -1

/**
 * When a group of thinking/tool ​​steps is collapsed, a few steps remain visible at the end.
 *
 * [setting] from DisplaySetting.thinkingStepsVisibleCount, default 2, consistent with original behavior.
 * 0 means that there is only one line of title "N steps executed" in the entire group. The last group being generated leaves at least one step behind,
 * Otherwise, no progress can be seen on the interface when the model is running the tool; press Settings to close it after the generation is completed.
 * [THINKING_STEPS_VISIBLE_ALL] returns Int.MAX_VALUE: the number of steps never exceeds this and ChainOfThought does not fold.
 */
internal fun thinkingStepsCollapsedVisibleCount(setting: Int, isStreamingTail: Boolean): Int {
    if (setting == THINKING_STEPS_VISIBLE_ALL) return Int.MAX_VALUE
    val count = setting.coerceIn(0, THINKING_STEPS_VISIBLE_MAX)
    return if (isStreamingTail) count.coerceAtLeast(1) else count
}

/** Slider position (0..MAX+1, top level is "all") → store value. */
internal fun thinkingStepsVisibleFromSlider(position: Int): Int =
    if (position > THINKING_STEPS_VISIBLE_MAX) THINKING_STEPS_VISIBLE_ALL
    else position.coerceIn(0, THINKING_STEPS_VISIBLE_MAX)

/** Store value → slider position. */
internal fun thinkingStepsVisibleToSlider(setting: Int): Int =
    if (setting == THINKING_STEPS_VISIBLE_ALL) THINKING_STEPS_VISIBLE_MAX + 1
    else setting.coerceIn(0, THINKING_STEPS_VISIBLE_MAX)
