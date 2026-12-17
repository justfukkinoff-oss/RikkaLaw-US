package me.rerere.rikkalaw.data.mission

/**
 * Batch 4 - Visibility of task sessions in conversation list.
 *
 * The execution session of the task is the task's own private transcript, not a "conversation": it is created by `MissionLauncher`,
 * The supervisor writes the handover, and the model runs the tools inside. In the past, it was mixed with the user's daily conversations in the same list, and the user could not tell which one was which.
 * Is it me who is chatting, and which one is the system doing the work (M102 feedback ②).
 *
 * This round** does not add database columns** (`ConversationEntity.kind` needs to bump the schema version + generate DTO +
 * Update the import verification at the cost of two rounds of CI), but use the "conversationId referenced in the task table" to filter at the view layer:
 
 *
 * rule:
 * - The `conversationId` of the task is the only source of truth; blank is always treated as "no bound session".
 * - Setting item `showMissionConversations` opens without filtering at all (reversible, user can see the original list immediately).
 * - The filter only recognizes the id string, not [Conversation], so that pure functions can be tested separately from Room.
 */
object MissionConversationFilter {

    /** A collection of execution session ids referenced by the task (nulls and blanks are skipped). */
    fun conversationIds(missionConversationIds: Iterable<String?>): Set<String> =
        missionConversationIds.mapNotNull { it?.trim()?.takeIf(String::isNotEmpty) }.toSet()

    /** Whether the single item should appear in the conversation list. */
    fun isVisible(
        conversationId: String?,
        hiddenIds: Set<String>,
        showMissionConversations: Boolean,
    ): Boolean {
        if (showMissionConversations || hiddenIds.isEmpty()) return true
        return conversationId == null || conversationId !in hiddenIds
    }

    /** Filter a page (or group) of conversations, keeping the order. */
    fun <T> visible(
        items: List<T>,
        hiddenIds: Set<String>,
        showMissionConversations: Boolean,
        idOf: (T) -> String?,
    ): List<T> {
        if (showMissionConversations || hiddenIds.isEmpty()) return items
        return items.filter { isVisible(idOf(it), hiddenIds, showMissionConversations) }
    }

    /**
     * The corner mark on the entrance to the drawer "Tasks": the number of tasks that have not yet been completed = all non-final states (ACTIVE + BLOCKED + REVIEW).
     *
     * Caliber correction (`activeCount` in #442 only counts ACTIVE): BLOCKED and REVIEW are exactly the two states of "waiting for you",
     * Counting only ACTIVE will underestimate the corner mark. In the worst case, it will display 0 - the user thinks it's fine, but actually there are two things stuck waiting for him.
     *
     * Use task status instead of `execution_state == running`: What the user wants to know is "I still have a few things to finish",
     * The IDLE gap between rounds should not allow the corner mark to flash.
     *
     * Unknown status strings (enumeration names added in the future, libraries that have been manually modified) will not be counted, and it is better to count them less than to throw them away.
     */
    fun openCount(statuses: Iterable<String>): Int =
        statuses.count { statusOf(it)?.isTerminal == false }

    /**
     * The ones above that really require user action: BLOCKED (stuck, waiting for someone to give conditions/permissions) + REVIEW (finished, waiting for acceptance).
     *
     * There is only one number in the corner mark, so it is still a total number to the outside world; this number is used to color the corner mark + write it into the accessibility description,
     * Make "There are 3 things not over" and "There are 3 things waiting for you" visually separated.
     */
    fun needsUserCount(statuses: Iterable<String>): Int =
        statuses.count {
            when (statusOf(it)) {
                MissionStatus.BLOCKED, MissionStatus.REVIEW -> true
                else -> false
            }
        }

    private fun statusOf(name: String): MissionStatus? =
        MissionStatus.entries.firstOrNull { it.name == name }
}
