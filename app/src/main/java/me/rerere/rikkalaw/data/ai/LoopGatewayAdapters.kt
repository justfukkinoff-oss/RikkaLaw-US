package me.rerere.rikkalaw.data.ai

import me.rerere.rikkalaw.data.datastore.Settings
import me.rerere.rikkalaw.data.model.Assistant
import me.rerere.rikkalaw.data.model.AssistantMemory
import me.rerere.rikkalaw.data.repository.ConversationRepository
import me.rerere.rikkalaw.data.repository.MemoryRepository
import me.rerere.rikkalaw.data.repository.MemoryWriteGate
import me.rerere.rikkalaw.runtime.LoopAssistant
import me.rerere.rikkalaw.runtime.LoopMemory
import me.rerere.rikkalaw.runtime.LoopMemoryGateway
import me.rerere.rikkalaw.runtime.LoopMemoryWrite
import me.rerere.rikkalaw.runtime.LoopRecentChatsProvider
import me.rerere.rikkalaw.runtime.LoopSettings
import me.rerere.rikkalaw.runtime.RecentChatEntry
import me.rerere.rikkalaw.runtime.tools.MemoryKind
import me.rerere.rikkalaw.runtime.util.toLocalDate
import kotlin.uuid.Uuid

/**
 * Adapters from the :runtime loop gateways to the app's real repositories (P4).
 * Thin pass-throughs — no behaviour of their own.
 */

class MemoryGatewayAdapter(
    private val memoryRepo: MemoryRepository,
    /**
     * Every model-originated write goes through the gate: it is the only place that can see the
     * live bank and refuse a restatement. The repository stays behind it for reads and edits.
     */
    private val writeGate: MemoryWriteGate,
) : LoopMemoryGateway {
    override suspend fun addMemory(
        assistantId: String,
        content: String,
        kind: MemoryKind,
    ): LoopMemoryWrite = writeGate.create(assistantId, content, kind)

    override suspend fun updateContent(id: Int, content: String, ownerId: String): LoopMemory =
        memoryRepo.updateContent(id, content, ownerId).toLoopMemory()

    override suspend fun deleteMemory(id: Int, ownerId: String) {
        memoryRepo.deleteMemory(id, ownerId)
    }
}

class RecentChatsProviderAdapter(
    private val conversationRepo: ConversationRepository,
) : LoopRecentChatsProvider {
    override suspend fun recentChats(assistantId: Uuid, limit: Int): List<RecentChatEntry> =
        conversationRepo.getRecentConversations(assistantId, limit).map { conversation ->
            RecentChatEntry(
                title = conversation.title,
                lastChatDate = conversation.updateAt.toLocalDate(),
            )
        }
}

/**
 * Projections :app → :runtime (P4). One direction only: the loop reads these value
 * objects and never sees `Settings` / `Assistant` / `AssistantMemory` themselves.
 * Field-for-field hand-offs — the loop's KDoc lists exactly which fields it reads.
 */

fun Settings.toLoopSettings() = LoopSettings(
    providers = providers,
    responseStreamMaxRetries = responseStreamMaxRetries,
    parseTextToolCalls = parseTextToolCalls,
    streamFirstOutputTimeoutSeconds = networkSetting.streamFirstOutputTimeoutSeconds,
    streamStallTimeoutSeconds = networkSetting.streamStallTimeoutSeconds,
)

fun Assistant.toLoopAssistant() = LoopAssistant(
    id = id,
    systemPrompt = systemPrompt,
    temperature = temperature,
    topP = topP,
    maxTokens = maxTokens,
    streamOutput = streamOutput,
    contextMessageLimit = contextMessageLimit,
    reasoningLevel = reasoningLevel,
    customHeaders = customHeaders,
    customBodies = customBodies,
    enableMemory = enableMemory,
    useGlobalMemory = useGlobalMemory,
    enableRecentChatsReference = enableRecentChatsReference,
    enableToolExecutionRetry = enableToolExecutionRetry,
    allowConversationSystemPrompt = allowConversationSystemPrompt,
    toolResultMaxTokens = toolResultMaxTokens,
)

fun AssistantMemory.toLoopMemory() = LoopMemory(
    id = id,
    content = content,
)
