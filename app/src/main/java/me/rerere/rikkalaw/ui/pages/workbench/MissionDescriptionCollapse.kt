package me.rerere.rikkalaw.ui.pages.workbench

/**
 * The folding rules of the "Target Text" in the Hero card of the mission details.
 *
 * The task description in RikkaLaw is usually the entire task prompt word (several thousand words). Expanded rendering will display the status pill, acceptance progress,
 * The start/stop controls that really need to be seen are all squeezed out of the first screen. Only pure judgment is done here: fold three lines, only the text really overflows
 * Only then should the "expand" entry be given - the short description should not have an extra useless button.
 *
 * The same idea as `ui/components/message/UserMessageCollapse` (pure function + unit test),
 * The difference is that it is judged by the number of lines instead of the pixel height, because the line height of Markdown/plain text is determined by the theme.
 */
internal object MissionDescriptionCollapse {

    /** The maximum number of rows to display when collapsed. */
    const val COLLAPSED_LINES = 3

    data class Layout(val maxLines: Int, val showToggle: Boolean)

    /**
     * @param expanded Whether the user clicked "Expand"
     * @param overflows Whether the text is really truncated in the folded state (from `TextLayoutResult.hasVisualOverflow`)
     */
    fun layout(expanded: Boolean, overflows: Boolean): Layout = when {
        expanded -> Layout(maxLines = Int.MAX_VALUE, showToggle = true)
        overflows -> Layout(maxLines = COLLAPSED_LINES, showToggle = true)
        else -> Layout(maxLines = COLLAPSED_LINES, showToggle = false)
    }
}
