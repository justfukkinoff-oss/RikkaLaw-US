package me.rerere.rikkalaw.runtime

import me.rerere.ai.ui.MessageInterject
import me.rerere.ai.ui.UIMessagePart
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class InterjectPolicyTest {

    // ---- plainTextOf -------------------------------------------------------

    @Test
    fun `single text part is trimmed`() {
        assertEquals("Replace Plan B", InterjectPolicy.plainTextOf(listOf(UIMessagePart.Text("  Replace Plan B "))))
    }

    @Test
    fun `multiple text parts are joined in order`() {
        val text = InterjectPolicy.plainTextOf(
            listOf(UIMessagePart.Text("first sentence"), UIMessagePart.Text("second sentence")),
        )
        assertEquals("The first sentence\nThe second sentence", text)
    }

    @Test
    fun `attachment messages are not interjections`() {
        assertNull(
            InterjectPolicy.plainTextOf(
                listOf(
                    UIMessagePart.Text("Look at the picture"),
                    UIMessagePart.Image(url = "file:///tmp/a.png"),
                ),
            ),
        )
    }

    @Test
    fun `blank input is not an interjection`() {
        assertNull(InterjectPolicy.plainTextOf(listOf(UIMessagePart.Text("   \n "))))
        assertNull(InterjectPolicy.plainTextOf(emptyList()))
    }

    // ---- canInterject ------------------------------------------------------

    @Test
    fun `needs a live generating session`() {
        assertTrue(InterjectPolicy.canInterject(hasSession = true, isGenerating = true, plainText = "Use B instead"))
        assertFalse(InterjectPolicy.canInterject(hasSession = false, isGenerating = true, plainText = "Use B instead"))
        assertFalse(InterjectPolicy.canInterject(hasSession = true, isGenerating = false, plainText = "Use B instead"))
        assertFalse(InterjectPolicy.canInterject(hasSession = true, isGenerating = true, plainText = null))
    }

    // ---- injectionText -----------------------------------------------------

    @Test
    fun `mission wording keeps the original directive`() {
        val text = InterjectPolicy.injectionText("Switch to Plan B", inMission = true)
        assertTrue(text.startsWith("[User interrupts · Effective immediately]"))
        assertTrue(text.contains("Switch to Plan B"))
        assertTrue(text.contains("Adjust the direction according to this starting from the next step"))
    }

    @Test
    fun `chat wording forbids double-counting the transcript copy`() {
        val text = InterjectPolicy.injectionText("  Switch to Plan B  ", inMission = false)
        assertTrue(text.startsWith("[User interrupts]"))
        assertTrue(text.contains("Switch to Plan B"))
        assertFalse(text.contains("  Switch to Plan B  ")) // trimmed user text, not the padded original
        assertTrue(text.contains("Not a new requirement"))
        assertTrue(text.contains("Click this to adjust from the next step"))
    }

    // ---- stage -------------------------------------------------------------

    @Test
    fun `mission round promises the next step`() {
        assertEquals(MessageInterject.NEXT_STEP, InterjectPolicy.stage(inMission = true, hasUnfinishedToolWork = false))
    }

    @Test
    fun `pending tool work promises the next step`() {
        assertEquals(MessageInterject.NEXT_STEP, InterjectPolicy.stage(inMission = false, hasUnfinishedToolWork = true))
    }

    @Test
    fun `plain chat answer only promises after the turn`() {
        assertEquals(MessageInterject.AFTER_TURN, InterjectPolicy.stage(inMission = false, hasUnfinishedToolWork = false))
    }
}
