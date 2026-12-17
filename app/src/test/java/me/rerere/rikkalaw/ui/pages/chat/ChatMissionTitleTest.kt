package me.rerere.rikkalaw.ui.pages.chat

import org.junit.Assert.assertEquals
import org.junit.Test

/**
 * When "Start mission with this message", the title is pushed out from the target.
 *
 * A message of several hundred words can be directly used as a title and will be stretched into a whole sentence in the drawer/workbench list; truncation cannot cut the title into
 * Half a word.
 */
class ChatMissionTitleTest {

    @Test
    fun `first non-blank line becomes the title`() {
        assertEquals("Sorting out third quarter contracts", missionTitleFromGoal("\n\nComplete the third quarter contract\nBy the way, take a look at the attachments"))
    }

    @Test
    fun `long titles are cut with an ellipsis`() {
        val goal = "one".repeat(120)
        val title = missionTitleFromGoal(goal)
        assertEquals(MAX_TITLE_CHARS + 1, title.length)
        assertEquals("…", title.takeLast(1))
    }

    @Test
    fun `blank goal yields no title so the sheet stays empty`() {
        assertEquals("", missionTitleFromGoal(""))
        assertEquals("", missionTitleFromGoal("   \n\t "))
    }
}
