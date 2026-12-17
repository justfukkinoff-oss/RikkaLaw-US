package me.rerere.rikkalaw.service.mission

import me.rerere.rikkalaw.data.mission.MissionStatus

/**
 * Echo copywriting (pure function, single testable).
 *
 * These few sentences are the only basis for users to judge "should I take a look now?" Therefore: there must be an explanation even if the title is empty, no matter how long the result is
 * Only leave one sentence (pasting the entire paragraph into the conversation is equivalent to copying the task report again), and the product number only appears when it is real.
 *
 * The copywriter and supervisor’s notice (`Task completed:…` / `Task to be confirmed:…`) are in the same Chinese language: this is what the App itself said,
 * Do not use the UI vocabulary of strings.xml.
 */
object MissionEchoText {

    /** The maximum number of words allowed in the abstract is consistent with the caliber of `ConversationBrief`. */
    const val MAX_SUMMARY_CHARS: Int = 180

    /** Mission Round 1 begins. */
    fun started(title: String, round: Int): String = buildString {
        append("Task started \"").append(title.display()).append("\" · round ")
        append(round.coerceAtLeast(1)).append("\n\n")
        append("It runs independently in the background, with progress and results passed back to this conversation; you can now move on to something else.")
    }

    /** Pending acceptance/completed/blocked. */
    fun settled(title: String, status: MissionStatus, summary: String?, artifacts: Int): String {
        val name = title.display()
        val head = when (status) {
            MissionStatus.REVIEW -> "The mission \"$name\" has been completed and is waiting for your acceptance."
            MissionStatus.DONE -> "Mission \"$name\" has been completed."
            MissionStatus.BLOCKED -> "The mission \"$name\" is stuck and needs you to handle it."
            else -> "Mission \"$name\" status update: ${status.name}."
        }
        val line = summary?.replace(WHITESPACE, " ")?.trim().orEmpty()
        return buildString {
            append(head)
            if (line.isNotEmpty()) {
                append("\n\n> ")
                append(if (line.length <= MAX_SUMMARY_CHARS) line else line.take(MAX_SUMMARY_CHARS) + "…")
            }
            if (artifacts > 0) {
                append("\n\n product ").append(artifacts).append(" , check it in the task details.")
            }
        }
    }

    private val WHITESPACE = Regex("\\s+")

    private fun String.display(): String = trim().ifEmpty { "Unnamed task" }
}
