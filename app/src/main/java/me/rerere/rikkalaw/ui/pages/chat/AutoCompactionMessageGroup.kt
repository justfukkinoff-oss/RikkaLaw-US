package me.rerere.rikkalaw.ui.pages.chat

import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import me.rerere.ai.core.MessageRole
import me.rerere.ai.ui.UIMessage
import me.rerere.ai.ui.UIMessagePart
import me.rerere.rikkalaw.data.ai.ContextCompactionPresentation
import me.rerere.rikkalaw.data.model.MessageNode
import kotlin.uuid.Uuid

/**
 * A display-only grouping of assistant nodes separated by automatic context compression,
 * and of interjection sandwiches (assistant half + user interjection + assistant half).
 *
 * Generation still retains every node independently, which keeps tool replay and provider
 * history correct. The UI renders the cards and continuation text as one assistant message.
 */
internal data class AutoCompactionMessageGroup(
    val nodes: List<MessageNode>,
) {
    init {
        require(nodes.isNotEmpty())
    }

    val id: Uuid = nodes.first().id
    val terminalNode: MessageNode = nodes.last()

    val displayMessage: UIMessage = terminalNode.currentMessage.copy(
        parts = nodes.flatMap { node ->
            val message = node.currentMessage
            if (message.role == MessageRole.USER) {
                // Interjection: Convert to Text part marked with `rikkalaw.interjection`,
                // The rendering layer (ChatMessage) draws it as an embedded card, with two paragraphs before and after the assistant
                // Visually maintain the same continuous message.
                listOf(interjectionPart(message))
            } else {
                message.parts
            }
        },
        annotations = nodes.flatMap { it.currentMessage.annotations },
        createdAt = nodes.first().currentMessage.createdAt,
    )
}

/** The interjection content is compressed into a piece of text; non-text attachments are demoted to placeholders, and at least what the user said can be seen in the card. */
private fun interjectionPart(message: UIMessage): UIMessagePart.Text {
    val text = message.parts.mapNotNull { part ->
        when (part) {
            is UIMessagePart.Text -> part.text
            is UIMessagePart.Image -> "[picture]"
            is UIMessagePart.Video -> "[video]"
            is UIMessagePart.Audio -> "[audio]"
            is UIMessagePart.Document -> "[File] ${part.fileName}"
            else -> null
        }
    }.filter { it.isNotBlank() }.joinToString("\n").ifBlank { "…" }
    return UIMessagePart.Text(
        text = text,
        metadata = JsonObject(mapOf("rikkalaw.interjection" to JsonPrimitive(true))),
    )
}

internal fun List<MessageNode>.groupAutomaticCompactionMessages(): List<AutoCompactionMessageGroup> {
    if (isEmpty()) return emptyList()

    val groups = mutableListOf<AutoCompactionMessageGroup>()
    var index = 0
    while (index < size) {
        val groupedNodes = mutableListOf(this[index])
        while (true) {
            val last = groupedNodes.last().currentMessage
            val next = getOrNull(index + 1)?.currentMessage
            val nextNext = getOrNull(index + 2)?.currentMessage
            when {
                // Automatic compression continuation: assistant (compression tool) + assistant
                last.role == MessageRole.ASSISTANT &&
                    ContextCompactionPresentation.hasDisplayTool(last) &&
                    next?.role == MessageRole.ASSISTANT -> {
                    index++
                    groupedNodes += this[index]
                }

                // Interjection sandwich: assistant (not finalized) + user + assistant.
                // The first half of finishedAt == null is the mark of interruption (GenerationLoop is only in the whole round
                // It is set only when it is actually finished), based on which the three paragraphs are combined into a group and rendered into a continuous message.
                // Stop/failure messages will be finalized and will not be merged by mistake.
                last.role == MessageRole.ASSISTANT &&
                    last.finishedAt == null &&
                    next?.role == MessageRole.USER &&
                    nextNext?.role == MessageRole.ASSISTANT -> {
                    groupedNodes += this[index + 1]
                    groupedNodes += this[index + 2]
                    index += 2
                }

                else -> break
            }
        }
        groups += AutoCompactionMessageGroup(groupedNodes)
        index++
    }
    return groups
}
