package me.rerere.rikkalaw.data.model

import me.rerere.ai.ui.UIMessage
import me.rerere.ai.ui.UIMessagePart
import org.junit.Assert.assertEquals
import org.junit.Assert.assertSame
import org.junit.Test
import kotlin.uuid.Uuid

/**
 * Streaming hot path regression: StreamChunkHandler only copies the last message, and the previous UIMessage reference remains unchanged.
 * updateCurrentMessages must reuse these unchanged nodes, otherwise each token will rebuild the entire history,
 * Let the parameters of all visible items change and the entire page be reorganized (frame drops when long replies/multiple conversations and sending words).
 */
class ConversationUpdateCurrentMessagesTest {

    private fun conversation(vararg messages: UIMessage): Conversation =
        Conversation(
            assistantId = Uuid.random(),
            messageNodes = messages.map { it.toMessageNode() },
        )

    @Test
    fun `identical messages return the same conversation instance`() {
        val user = UIMessage.user("hi")
        val assistant = UIMessage.assistant("hello")
        val conversation = conversation(user, assistant)

        val updated = conversation.updateCurrentMessages(listOf(user, assistant))

        // The same instance must be returned when no nodes change: StateFlow uses reference equality to short-circuit and does not trigger reorganization.
        assertSame(conversation, updated)
    }

    @Test
    fun `unchanged history nodes keep their identity when only the tail streams`() {
        val user = UIMessage.user("hi")
        val assistant = UIMessage.assistant("hello")
        val conversation = conversation(user, assistant)

        val streamed = assistant.copy(parts = listOf(UIMessagePart.Text("hello world")))
        val updated = conversation.updateCurrentMessages(listOf(user, streamed))

        // Historical nodes are reused by reference, which is the premise for LazyColumn to skip the previous item reorganization.
        assertSame(conversation.messageNodes[0], updated.messageNodes[0])
        assertSame(streamed, updated.messageNodes[1].currentMessage)
    }

    @Test
    fun `a new message keeps every existing node by reference`() {
        val user = UIMessage.user("hi")
        val assistant = UIMessage.assistant("hello")
        val conversation = conversation(user, assistant)

        val next = UIMessage.assistant("again")
        val updated = conversation.updateCurrentMessages(listOf(user, assistant, next))

        assertEquals(3, updated.messageNodes.size)
        assertSame(conversation.messageNodes[0], updated.messageNodes[0])
        assertSame(conversation.messageNodes[1], updated.messageNodes[1])
        assertSame(next, updated.messageNodes[2].currentMessage)
    }
}