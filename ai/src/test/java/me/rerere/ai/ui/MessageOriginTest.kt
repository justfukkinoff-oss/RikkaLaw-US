package me.rerere.ai.ui

import kotlinx.serialization.json.Json
import me.rerere.ai.core.MessageRole
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Data layer contract of App bubble: origin uses message JSON (without DB migration), `speaker` is derived from origin,
 * And **role never changes** - the model still sees a user message.
 */
class MessageOriginTest {

    @Test
    fun `role decides speaker when origin is absent`() {
        assertEquals(MessageOrigin.USER, UIMessage.user("hi").speaker)
        assertEquals(MessageOrigin.ASSISTANT, UIMessage.assistant("hello").speaker)
        assertFalse(UIMessage.user("hi").speaker.isApp)
    }

    @Test
    fun `origin overrides the role derived speaker`() {
        val brief = UIMessage(
            role = MessageRole.USER,
            parts = listOf(UIMessagePart.Text("mission briefing")),
            origin = MessageOrigin.APP_BRIEF,
        )
        assertEquals(MessageRole.USER, brief.role) // Iron rule: don’t change role
        assertEquals(MessageOrigin.APP_BRIEF, brief.speaker)
        assertTrue(brief.speaker.isApp)
    }

    @Test
    fun `only user and assistant are not app speakers`() {
        assertFalse(MessageOrigin.USER.isApp)
        assertFalse(MessageOrigin.ASSISTANT.isApp)
        listOf(
            MessageOrigin.APP_BRIEF,
            MessageOrigin.APP_HANDOFF,
            MessageOrigin.APP_REWORK,
            MessageOrigin.APP_NOTICE,
            MessageOrigin.APP_REPORT,
            MessageOrigin.SUBAGENT_SUMMARY,
        ).forEach { assertTrue("$it should be an app speaker", it.isApp) }
    }

    @Test
    fun `origin survives the message json`() {
        val message = UIMessage(
            role = MessageRole.USER,
            parts = listOf(UIMessagePart.Text("Task: RikkaLaw global interjection")),
            origin = MessageOrigin.APP_BRIEF,
        )
        val encoded = Json.encodeToString(message)
        assertTrue(encoded.contains("APP_BRIEF"))

        val decoded = Json.decodeFromString<UIMessage>(encoded)
        assertEquals(MessageOrigin.APP_BRIEF, decoded.origin)
        assertEquals(MessageRole.USER, decoded.role)
        assertEquals(MessageOrigin.APP_BRIEF, decoded.speaker)
    }

    @Test
    fun `legacy message without origin still loads`() {
        // There is no origin field in the JSON of the old data: after decoding, origin = null, and the identity is deduced based on role.
        val legacy = Json.encodeToString(UIMessage.user("old news"))
        assertFalse(legacy.contains("origin"))

        val decoded = Json.decodeFromString<UIMessage>(legacy)
        assertNull(decoded.origin)
        assertEquals(MessageOrigin.USER, decoded.speaker)
    }
}
