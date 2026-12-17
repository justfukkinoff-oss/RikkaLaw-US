package me.rerere.rikkalaw.data.mission

/**
 * Batch F — Task's cross-turn state file (`task-state.md`).
 *
 * The tasks are run in rounds, and each round is actually a "new employee taking over": what he saw was the handover note left by others. This previous handover
 The first article only has the 800-word tail + product list spelled out by the supervisor. After more than ten rounds, it is basically guesswork. This document describes "Where is the task now?"
 * Moved from the model brain to the disk, and the format is fixed - it is the only long-term memory for long tasks, and the compressed summary is just its backup.
 *
 * Agreement:
 * - Location: FILES root directory of task workspace, file name is fixed `task-state.md`.
 * - The content is maintained by the model (it already has a workspace file tool), and the system is only responsible for **injecting each round** and **checking whether there have been changes**.
 * - The system does not write this file: when the model forgets to update, the system only records a journal (`state_unchanged`) and does not compile it for the model.
 *
 * Here is pure string logic (testable by JVM), IO goes to [me.rerere.rikkalaw.service.mission.MissionStateSource].
 */
object MissionTaskState {

    /** The name of the state file in the root directory of the workspace FILES. */
    const val PATH: String = "task-state.md"

    /** The maximum number of characters injected in each round: enough to write a decent progress, but not overwhelming the prompt words. */
    const val MAX_INJECT_CHARS: Int = 4_000

    /** Fingerprint of empty/missing status (also in the form of records in the journal). */
    const val EMPTY_FINGERPRINT: String = "empty"

    /**
     * State block injected at the beginning of each round. File exists → Paste content (truncated to [MAX_INJECT_CHARS], keep the tail because of "Next step"
     * Usually written at the end); does not exist → explicitly requires the creation of files in this round.
     */
    fun composeBlock(content: String?): String {
        val text = content?.trim().orEmpty()
        if (text.isEmpty()) {
            return buildString {
                appendLine("[Quest Status] No $PATH yet.")
                appendLine("Before starting work, create it in the root directory of the workspace and record it in brief sections: Goal/Complete/In Progress/To-Do/Known Issues/Next Step.")
                append("Update it before the end of each round - you can only rely on this record for the next round.")
            }
        }
        val clipped = if (text.length > MAX_INJECT_CHARS) {
            "…(first ${text.length - MAX_INJECT_CHARS} characters omitted) \n" + text.takeLast(MAX_INJECT_CHARS)
        } else {
            text
        }
        return buildString {
            appendLine("[Task Status] $PATH in the workspace records the progress of the previous round:")
            appendLine(clipped)
            appendLine()
            append("Please update it before ending this round (Goal/Complete/In Progress/To-Do/Known Issues/Next Steps); if it conflicts with the actual situation, the actual situation shall prevail.")
        }
    }

    /** A rule that always appears in the mission rules (inject every round, even if everything else is compressed, keep this rule). */
    fun directiveRule(): String =
        "- Cross-wheel memory only recognizes $PATH in the workspace: read it before starting work and update it before finishing work (target/completed/in progress/to-do/ " +
            "Known Issues/Next Steps). Don't just describe progress in dialogue - your dialogue won't be visible in the next round."

    /**
     * Content fingerprint, used to determine whether the status file has been modified after a round.
     *
     * Do not pursue cryptographic strength: only "the same text is stable and changes if one word is changed." Empty/missing values ​​are unified to [EMPTY_FINGERPRINT].
     */
    fun fingerprint(content: String?): String {
        val text = content ?: return EMPTY_FINGERPRINT
        if (text.isBlank()) return EMPTY_FINGERPRINT
        return "${text.length}:${text.hashCode().toUInt().toString(16)}"
    }
}
