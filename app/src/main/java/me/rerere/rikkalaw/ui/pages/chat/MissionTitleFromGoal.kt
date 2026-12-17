package me.rerere.rikkalaw.ui.pages.chat

/** The maximum length (words) of the task title when "Start the task with this". */
internal const val MAX_TITLE_CHARS: Int = 40

/**
 * Extract a title from the task target: take the first line of non-empty content and press it to [maxChars] words.
 *
 * A phonetic transcription of several hundred words can be directly used as a title and will be stretched into a whole sentence in the drawer/workbench list; ellipses will be added when truncating.
 * Instead of cutting the title into half a word. The target text itself remains intact in description without any information loss.
 */
internal fun missionTitleFromGoal(goal: String, maxChars: Int = MAX_TITLE_CHARS): String {
    val firstLine = goal.lineSequence()
        .map { it.trim() }
        .firstOrNull { it.isNotEmpty() }
        ?: return ""
    return if (firstLine.length <= maxChars) firstLine else firstLine.take(maxChars) + "…"
}
