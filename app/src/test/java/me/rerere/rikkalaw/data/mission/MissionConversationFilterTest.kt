package me.rerere.rikkalaw.data.mission

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Batch 4 - Task session filtering. The error here comes in two forms: the task session leaks into the main list (the user can't tell the difference again),
 * Or ordinary conversations are accidentally damaged (users cannot find their own chats). Pin both sides.
 */
class MissionConversationFilterTest {

    private data class Conv(val id: String, val title: String = "")

    private val hidden = setOf("m-1", "m-2")

    @Test
    fun `conversation ids skip nulls and blanks`() {
        val ids = MissionConversationFilter.conversationIds(listOf("m-1", null, "", "  ", "m-2"))
        assertEquals(setOf("m-1", "m-2"), ids)
    }

    @Test
    fun `mission conversations are hidden when the switch is off`() {
        assertFalse(MissionConversationFilter.isVisible("m-1", hidden, showMissionConversations = false))
        assertTrue(MissionConversationFilter.isVisible("chat-1", hidden, showMissionConversations = false))
        assertTrue("Sessions without bound tasks are always visible", MissionConversationFilter.isVisible(null, hidden, false))
    }

    @Test
    fun `switch on restores everything`() {
        assertTrue(MissionConversationFilter.isVisible("m-1", hidden, showMissionConversations = true))
    }

    @Test
    fun `visible keeps order and drops only mission rows`() {
        val page = listOf(Conv("chat-1"), Conv("m-1"), Conv("chat-2"), Conv("m-2"))
        val shown = MissionConversationFilter.visible(
            items = page,
            hiddenIds = hidden,
            showMissionConversations = false,
            idOf = { it.id },
        )
        assertEquals(listOf("chat-1", "chat-2"), shown.map { it.id })
    }

    @Test
    fun `empty hidden set is a no-op even with the switch off`() {
        val page = listOf(Conv("chat-1"), Conv("chat-2"))
        assertEquals(
            page,
            MissionConversationFilter.visible(page, emptySet(), showMissionConversations = false) { it.id },
        )
    }

    @Test
    fun `open count covers every non-terminal status`() {
        val statuses = listOf(
            MissionStatus.ACTIVE.name,
            MissionStatus.REVIEW.name,
            MissionStatus.ACTIVE.name,
            MissionStatus.DONE.name,
            MissionStatus.BLOCKED.name,
            MissionStatus.ARCHIVED.name,
        )
        // The old caliber (only counting ACTIVE) will give 2, swallowing up the two things of "waiting for acceptance/stuck waiting for someone".
        assertEquals(4, MissionConversationFilter.openCount(statuses))
        assertEquals(0, MissionConversationFilter.openCount(emptyList()))
    }

    @Test
    fun `needs user count is BLOCKED plus REVIEW`() {
        val statuses = listOf(
            MissionStatus.ACTIVE.name,
            MissionStatus.REVIEW.name,
            MissionStatus.BLOCKED.name,
            MissionStatus.BLOCKED.name,
            MissionStatus.DONE.name,
            MissionStatus.ARCHIVED.name,
        )
        assertEquals(3, MissionConversationFilter.needsUserCount(statuses))
        assertEquals(0, MissionConversationFilter.needsUserCount(emptyList()))
    }

    @Test
    fun `a mission blocked before it ever ran still shows in the badge`() {
        // The user was blocked for approval when creating: it has not been ACTIVE, and the old caliber index is 0.
        val statuses = listOf(MissionStatus.BLOCKED.name)
        assertEquals(1, MissionConversationFilter.openCount(statuses))
        assertEquals(1, MissionConversationFilter.needsUserCount(statuses))
    }

    @Test
    fun `needs user count never exceeds the open count`() {
        val statuses = MissionStatus.entries.map { it.name }
        assertTrue(
            MissionConversationFilter.needsUserCount(statuses) <=
                MissionConversationFilter.openCount(statuses)
        )
    }

    @Test
    fun `unknown status strings are ignored instead of throwing`() {
        val statuses = listOf("PAUSED", MissionStatus.ACTIVE.name, "")
        assertEquals(1, MissionConversationFilter.openCount(statuses))
        assertEquals(0, MissionConversationFilter.needsUserCount(statuses))
    }
}
