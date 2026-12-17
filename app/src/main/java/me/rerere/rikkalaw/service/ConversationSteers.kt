package me.rerere.rikkalaw.service

import java.util.concurrent.ConcurrentHashMap
import me.rerere.ai.ui.UIMessage
import kotlin.uuid.Uuid

/**
 * Temporary queue for interpolation during generation (per-conversation).
 *
 * Difference from [me.rerere.rikkalaw.data.ai.tools.ConversationInjections]: the notifications there are
 * request-only (no rendering, no persistence), and the interruption is **real user message**——GenerationLoop
 * Incorporate it into messages and emit before the next model request, so it not only enters the request context, but also serves as a normal
 * User bubble placement.
 *
 * Why do we need a queue instead of writing conversation directly: ChatService will use it during generation
 * `updateCurrentMessages(chunk.messages)` aligns the message list as a whole, external writes will be
 * chunk writeback coverage. The order is determined by GenerationLoop itself merging the messages into messages and then emitting them.
 *
 * Life cycle: valid within the process. Unconsumed items will be converted into ordinary queued messages by ChatService at the end of this round.
 * Will not be lost.
 */
object ConversationSteers {

    /** The maximum number of temporary interruptions in a single session; the oldest is discarded if exceeded to avoid infinite accumulation of abandoned sessions. */
    private const val MAX_PENDING = 8

    private val byConv = ConcurrentHashMap<Uuid, ArrayDeque<UIMessage>>()

    /** Temporarily stores a user message to be merged into the current round. */
    fun push(conversationId: Uuid, message: UIMessage) {
        val deque = byConv.computeIfAbsent(conversationId) { ArrayDeque() }
        synchronized(deque) {
            deque.addLast(message)
            while (deque.size > MAX_PENDING) deque.removeFirst()
        }
    }

    /** How many interrupts are currently waiting to be consumed (0 means none). */
    fun pendingCount(conversationId: Uuid): Int {
        val deque = byConv[conversationId] ?: return 0
        return synchronized(deque) { deque.size }
    }

    /** Atomicly removes all to-be-consumed interrupts (in the order in which they are queued) and clears the session's queue. */
    fun drain(conversationId: Uuid): List<UIMessage> {
        val deque = byConv[conversationId] ?: return emptyList()
        synchronized(deque) {
            if (deque.isEmpty()) return emptyList()
            val out = deque.toList()
            deque.clear()
            // Not removing key: When competing with computeIfAbsent of concurrent push, deleting the key will allow new messages to enter
            // A deque has been removed and is permanently lost. Empty deques are recycled by clear().
            return out
        }
    }

    /** Discard all unconsumed interrupts for this session (called when the user actively stops generation). */
    fun clear(conversationId: Uuid) {
        byConv.remove(conversationId)
    }
}
