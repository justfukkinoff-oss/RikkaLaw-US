package me.rerere.rikkalaw.ui.pages.chat

import android.app.Application
import android.content.Context
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.tooling.preview.Preview
import androidx.core.net.toUri
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.datetime.TimeZone
import kotlinx.datetime.toInstant
import me.rerere.ai.core.MessageRole
import me.rerere.ai.core.ReasoningLevel
import me.rerere.ai.provider.Model
import me.rerere.ai.ui.UIMessage
import me.rerere.ai.ui.UIMessagePart
import me.rerere.ai.ui.isEmptyInputMessage
import me.rerere.rikkalaw.runtime.InterjectPolicy
import me.rerere.rikkalaw.R
import me.rerere.rikkalaw.data.datastore.Settings
import me.rerere.rikkalaw.data.datastore.SettingsStore
import me.rerere.rikkalaw.data.datastore.getCurrentAssistant
import me.rerere.rikkalaw.data.datastore.resolveChatModel
import me.rerere.rikkalaw.data.usage.TurnFooter
import me.rerere.rikkalaw.data.usage.TurnNode
import me.rerere.rikkalaw.data.usage.UsageLedger
import me.rerere.rikkalaw.data.usage.UsageTurnViewFactory
import me.rerere.rikkalaw.data.files.FilesManager
import me.rerere.rikkalaw.data.model.Assistant
import me.rerere.rikkalaw.data.model.Avatar
import me.rerere.rikkalaw.data.model.Conversation
import me.rerere.rikkalaw.data.model.MessageNode
import me.rerere.rikkalaw.data.model.NodeFavoriteTarget
import me.rerere.rikkalaw.data.repository.ConversationRepository
import me.rerere.rikkalaw.data.repository.FavoriteRepository
import me.rerere.rikkalaw.service.ChatError
import me.rerere.rikkalaw.service.ChatService
import me.rerere.rikkalaw.ui.hooks.writeStringPreference
import me.rerere.rikkalaw.ui.hooks.ChatInputState
import me.rerere.rikkalaw.utils.UiState
import java.util.Locale
import kotlin.uuid.Uuid

private const val TAG = "ChatVM"

/** D6 — how often the footer re-reads the ledger while a turn is running. */
private const val TURN_FOOTER_LIVE_REFRESH_MS = 1_000L

class ChatVM(
    id: String,
    private val context: Application,
    private val settingsStore: SettingsStore,
    private val conversationRepo: ConversationRepository,
    private val chatService: ChatService,
    private val filesManager: FilesManager,
    private val favoriteRepository: FavoriteRepository,
    private val usageLedger: UsageLedger,
) : ViewModel() {
    private val _conversationId: Uuid = Uuid.parse(id)
    val conversation: StateFlow<Conversation> = chatService.getConversationFlow(_conversationId)
    var chatListInitialized by mutableStateOf(false) // Whether the chat list has scrolled to the bottom

    // Chat input state - saved in ViewModel to avoid TransactionTooLargeException
    val inputState = ChatInputState()

    val voiceSession = VoiceSessionController(viewModelScope, context::getString) {
        chatService.enqueueVoiceMessage(_conversationId, it)
    }

    // Asynchronous task (obtained from ChatService, reactive)
    val conversationJob: StateFlow<Job?> =
        chatService
            .getGenerationJobStateFlow(_conversationId)
            .stateIn(viewModelScope, SharingStarted.Eagerly, null)

    /**
     * P2-12b / D6 - the ledger rows folded into a per-turn footer, keyed by assistant message id.
     *
     * Attribution is by time window: a node owns `[its createdAt, the next node's createdAt)`.
     * The window ends at the next node, not at `message.finishedAt`, because a streamed call
     * writes its ledger row just after the `Finish` chunk stamped `finishedAt` - a window
     * closed there would miss the whole default streaming path. Windows are recomputed only
     * when the node timestamps change, not on every streamed token, and a read failure simply
     * yields an empty map so the footer renders nothing rather than stale numbers.
     *
     * Two things make the footer real-time (D6):
     *  - while a turn is running the ledger is re-read on a short tick, so a call that just
     *    completed shows up without waiting for the whole turn (tool loop and all) to end;
     *  - the just-finished turn is re-read once `conversationJob` goes idle, because its last row
     *    lands after the message's `finishedAt` was persisted.
     *
     * `TurnFooter.startedAtMs` is the wall clock of the round the user started, so the UI can
     * count the turn's elapsed time up from there and freeze it when the reply ends.
     */
    val turnFooters: StateFlow<Map<String, TurnFooter>> =
        combine(
            conversation.map { conv ->
                val zone = TimeZone.currentSystemDefault()
                conv.messageNodes.mapNotNull { node ->
                    val message = runCatching { node.currentMessage }.getOrNull()
                        ?: return@mapNotNull null
                    TurnNode(
                        messageId = message.id.toString(),
                        role = message.role,
                        createdAtMs = message.createdAt.toInstant(zone).toEpochMilliseconds(),
                        finishedAtMs = message.finishedAt?.let { finished ->
                            runCatching { finished.toInstant(zone).toEpochMilliseconds() }.getOrNull()
                        },
                    )
                }
            },
            conversationJob.map { it != null },
        ) { nodes, busy -> nodes to busy }
            .distinctUntilChanged()
            .flatMapLatest { (nodes, busy) ->
                flow {
                    // Only an assistant node can be the turn being generated right now.
                    val liveMessageId = if (busy) {
                        nodes.lastOrNull()?.takeIf { it.role == MessageRole.ASSISTANT }?.messageId
                    } else {
                        null
                    }
                    suspend fun snapshot(): Map<String, TurnFooter> {
                        val records = runCatching {
                            usageLedger.recordsForConversation(_conversationId.toString())
                        }.getOrDefault(emptyList())
                        return UsageTurnViewFactory.footersFor(nodes, records, liveMessageId)
                    }
                    emit(snapshot())
                    while (busy) {
                        delay(TURN_FOOTER_LIVE_REFRESH_MS)
                        emit(snapshot())
                    }
                }
            }
            .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000L), emptyMap())

    val processingStatus: StateFlow<String?> =
        chatService
            .getProcessingStatusFlow(_conversationId)

    val conversationJobs = chatService
        .getConversationJobs()
        .stateIn(viewModelScope, SharingStarted.Eagerly, emptyMap())

    init {
        // Add conversation quotes
        chatService.addConversationReference(_conversationId)

        // Initialize conversation
        viewModelScope.launch {
            chatService.initializeConversation(_conversationId)
        }

        // Remember the conversation ID for easy recovery next time
        context.writeStringPreference("lastConversationId", _conversationId.toString())
    }

    override fun onCleared() {
        voiceSession.stop()
        super.onCleared()
        // Remove conversation reference
        chatService.removeConversationReference(_conversationId)
    }

    // User settings
    val settings: StateFlow<Settings> =
        settingsStore.settingsFlow.stateIn(viewModelScope, SharingStarted.Eagerly, Settings.dummy())

    // Web search (independent for each assistant)
    val enableWebSearch = settings.map {
        it.getCurrentAssistant().enableWebSearch
    }.stateIn(viewModelScope, SharingStarted.Eagerly, false)

    // Current model: the same parsing chain as the input field model selector (dialog coverage → dialog-owned assistant → global default),
    // Send interception is judged based on this. You cannot just look at the assistant/global default and miss the conversation coverage.
    val currentChatModel: StateFlow<Model?> = combine(settings, conversation) { s, conv ->
        s.resolveChatModel(conv.chatModelId, conv.assistantId)
    }.stateIn(viewModelScope, SharingStarted.Eagerly, null)

    // error status
    val errors: StateFlow<List<ChatError>> = chatService.errors

    fun dismissError(id: Uuid) = chatService.dismissError(id)

    fun clearAllErrors() = chatService.clearAllErrors()

    val messageQueue = chatService.getMessageQueueFlow(_conversationId)

    fun removeQueuedMessage(id: Uuid) = chatService.removeQueuedMessage(_conversationId, id)

    fun beginEditQueuedMessage(id: Uuid) = chatService.beginEditQueuedMessage(_conversationId, id)

    fun finishEditQueuedMessage(id: Uuid, parts: List<UIMessagePart>?) =
        chatService.finishEditQueuedMessage(_conversationId, id, parts)

    fun resumeMessageQueue() = chatService.resumeMessageQueue(_conversationId)

    // Generation completed
    val generationDoneFlow: SharedFlow<Uuid> = chatService.generationDoneFlow

    // MCP Manager
    val mcpManager = chatService.mcpManager

    // Update settings
    fun updateSettings(newSettings: Settings): Job {
        return viewModelScope.launch {
            val oldSettings = settings.value
            // Check whether the user's avatar has changed, and if so, delete the old avatar
            checkUserAvatarDelete(oldSettings, newSettings)
            settingsStore.update(newSettings)
        }
    }

    // 
    private fun checkUserAvatarDelete(oldSettings: Settings, newSettings: Settings) {
        val oldAvatar = oldSettings.displaySetting.userAvatar
        val newAvatar = newSettings.displaySetting.userAvatar

        if (oldAvatar is Avatar.Image && oldAvatar != newAvatar) {
            filesManager.deleteChatFiles(listOf(oldAvatar.url.toUri()))
        }
    }

    // Set chat model (global, affects the assistant's default model)
    fun setChatModel(assistant: Assistant, model: Model) {
        viewModelScope.launch {
            settingsStore.update { settings ->
                settings.copy(
                    assistants = settings.assistants.map {
                        if (it.id == assistant.id) {
                            it.copy(
                                chatModelId = model.id
                            )
                        } else {
                            it
                        }
                    })
            }
        }
    }

    // Set the model separately for the current conversation, without affecting the assistant's default model or other conversations
    fun setConversationChatModel(model: Model) {
        viewModelScope.launch {
            chatService.updateConversationState(_conversationId) { conversation ->
                conversation.copy(chatModelId = model.id)
            }
        }
    }

    fun setModelReasoningLevel(model: Model, reasoningLevel: ReasoningLevel) {
        viewModelScope.launch {
            settingsStore.updateModelReasoningLevel(model.id, reasoningLevel)
        }
    }

    /**
     * Handle message sending
     *
     * @param content message content
     * @param answer Whether to trigger message generation, if false, only add messages to the message list
     */
    fun handleMessageSend(content: List<UIMessagePart>,answer: Boolean = true) {
        if (content.isEmptyInputMessage()) return

        // Batch H - Message sent during generation = Interruption: directly send the next model request in this round instead of queuing to the end of the queue to wait for this round
        // Finished the run. Only plain text is processed (messages with pictures/files have complex semantics and are still queued as normal) - see the rules.
        // Runtime's InterjectPolicy (single testable).
        val plainText = InterjectPolicy.plainTextOf(content)
        if (answer && plainText != null && chatService.steer(_conversationId, plainText)) {
            return
        }

        chatService.sendMessage(_conversationId, content, answer)
    }

    /**
     * Insert during generation: Incorporated into the next model request of the current round.
     *
     * @return true has been staged; false there is currently no generation in progress, the caller keeps the draft and prompts.
     */
    fun interjectMessage(content: List<UIMessagePart>): Boolean {
        if (content.isEmptyInputMessage()) return false

        return chatService.interjectMessage(_conversationId, content)
    }

    fun handleMessageEdit(parts: List<UIMessagePart>, messageId: Uuid) {
        if (parts.isEmptyInputMessage()) return

        viewModelScope.launch {
            chatService.editMessage(_conversationId, messageId, parts)
        }
    }

    fun handleCompressContext(additionalPrompt: String, targetTokens: Int, keepRecentMessages: Int): Deferred<Result<Unit>> {
        return chatService.compressConversationAsync(
            conversationId = _conversationId,
            conversation = conversation.value,
            additionalPrompt = additionalPrompt,
            targetTokens = targetTokens,
            keepRecentMessages = keepRecentMessages,
        )
    }

    suspend fun forkMessage(message: UIMessage): Conversation {
        return chatService.forkConversationAtMessage(_conversationId, message.id)
    }

    fun deleteMessage(message: UIMessage) {
        viewModelScope.launch {
            chatService.deleteMessage(_conversationId, message)
        }
    }

    fun showDeleteBlockedWhileGeneratingError() {
        chatService.addError(
            error = IllegalStateException(context.getString(R.string.chat_stop_generation_before_delete)),
            conversationId = _conversationId,
            title = context.getString(R.string.error_title_operation)
        )
    }

    fun regenerateAtMessage(
        message: UIMessage,
        regenerateAssistantMsg: Boolean = true
    ) {
        chatService.regenerateAtMessage(_conversationId, message, regenerateAssistantMsg)
    }

    fun handleToolApproval(
        toolCallId: String,
        approved: Boolean,
        reason: String = "",
        scope: me.rerere.rikkalaw.service.ChatService.ApprovalScope =
            me.rerere.rikkalaw.service.ChatService.ApprovalScope.Once,
        toolName: String? = null,
    ) {
        chatService.handleToolApproval(
            conversationId = _conversationId,
            toolCallId = toolCallId,
            approved = approved,
            reason = reason,
            scope = scope,
            toolName = toolName,
        )
    }

    fun handleToolAnswer(
        toolCallId: String,
        answer: String,
    ) {
        chatService.handleToolApproval(_conversationId, toolCallId, approved = true, answer = answer)
    }

    suspend fun rerunTool(toolCallId: String): me.rerere.rikkalaw.service.ChatService.RerunToolResult =
        chatService.rerunTool(_conversationId, toolCallId)

    fun stopGeneration() {
        viewModelScope.launch {
            chatService.stopGeneration(_conversationId)
        }
    }

    fun saveConversationAsync() {
        viewModelScope.launch {
            chatService.saveConversation(_conversationId, conversation.value)
        }
    }

    fun deleteConversation(conversation: Conversation): Job =
        viewModelScope.launch {
            conversationRepo.deleteConversation(conversation)
        }

    fun updatePinnedStatus(conversation: Conversation) {
        viewModelScope.launch {
            conversationRepo.togglePinStatus(conversation.id)
        }
    }

    fun moveConversationToAssistant(conversation: Conversation, targetAssistantId: Uuid) {
        viewModelScope.launch {
            val conversationFull = conversationRepo.getConversationById(conversation.id) ?: return@launch
            // Folders are per-assistant groupings; after switching assistant the old folder is
            // not visible under the new one, so clear the assignment to avoid losing the chat.
            val updatedConversation = conversationFull.copy(
                assistantId = targetAssistantId,
                folderId = null,
            )
            // Drop any "Allow for this chat" grants the user gave the previous assistant.
            // The grants apply to a tool surface the new assistant may use very differently
            // (different prompt, different tool list), and the user authorised them under
            // the old persona's behaviour, not this one's. Persistent "Always Allow" grants
            // stay (they were granted globally) but ChatScope is reset.
            me.rerere.rikkalaw.data.ai.tools.ToolApprovalAllowList.clearChat(conversation.id)
            if (conversation.id == _conversationId) {
                chatService.saveConversation(_conversationId, updatedConversation)
                settingsStore.updateAssistant(targetAssistantId)
            } else {
                conversationRepo.updateConversation(updatedConversation)
            }
        }
    }

    fun translateMessage(message: UIMessage, targetLanguage: Locale) {
        chatService.translateMessage(_conversationId, message, targetLanguage)
    }

    fun generateTitle(conversation: Conversation, force: Boolean = false) {
        viewModelScope.launch {
            val conversationFull = conversationRepo.getConversationById(conversation.id) ?: return@launch
            chatService.generateTitle(_conversationId, conversationFull, force)
        }
    }

    fun generateSuggestion(conversation: Conversation) {
        viewModelScope.launch {
            chatService.generateSuggestion(_conversationId, conversation)
        }
    }

    fun clearTranslationField(messageId: Uuid) {
        chatService.clearTranslationField(_conversationId, messageId)
    }

    fun updateConversation(newConversation: Conversation) {
        chatService.updateConversationState(_conversationId) {
            newConversation
        }
    }

    fun toggleMessageFavorite(node: MessageNode) {
        viewModelScope.launch {
            val currentlyFavorited = favoriteRepository.isNodeFavorited(_conversationId, node.id)
            if (currentlyFavorited) {
                favoriteRepository.removeNodeFavorite(_conversationId, node.id)
            } else {
                favoriteRepository.addNodeFavorite(
                    NodeFavoriteTarget(
                        conversationId = _conversationId,
                        conversationTitle = conversation.value.title,
                        nodeId = node.id,
                        node = node
                    )
                )
            }

            chatService.updateConversationState(_conversationId) { currentConversation ->
                currentConversation.copy(
                    messageNodes = currentConversation.messageNodes.map { existingNode ->
                        if (existingNode.id == node.id) {
                            existingNode.copy(isFavorite = !currentlyFavorited)
                        } else {
                            existingNode
                        }
                    }
                )
            }
        }
    }

}
