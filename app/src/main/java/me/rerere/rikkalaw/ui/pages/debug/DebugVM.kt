package me.rerere.rikkalaw.ui.pages.debug

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import me.rerere.ai.core.MessageRole
import me.rerere.ai.ui.UIMessage
import me.rerere.ai.ui.UIMessagePart
import me.rerere.rikkalaw.data.datastore.DEFAULT_ASSISTANT_ID
import me.rerere.rikkalaw.data.datastore.Settings
import me.rerere.rikkalaw.data.datastore.SettingsStore
import me.rerere.rikkalaw.data.model.Assistant
import me.rerere.rikkalaw.data.model.Conversation
import me.rerere.rikkalaw.data.model.MessageNode
import me.rerere.rikkalaw.data.repository.ConversationRepository
import kotlinx.datetime.TimeZone
import kotlinx.datetime.toLocalDateTime
import kotlin.time.Clock
import kotlin.random.Random
import kotlin.uuid.Uuid

class DebugVM(
    private val settingsStore: SettingsStore,
    private val conversationRepository: ConversationRepository,
) : ViewModel() {
    val settings: StateFlow<Settings> = settingsStore.settingsFlow
        .stateIn(viewModelScope, SharingStarted.Lazily, Settings.dummy())

    private val _conversationCount = MutableStateFlow<Int?>(null)
    val conversationCount: StateFlow<Int?> = _conversationCount.asStateFlow()

    // Assistant ID referenced in chat history -> number of conversations
    private val _conversationAssistants = MutableStateFlow<Map<Uuid, Int>?>(null)
    val conversationAssistants: StateFlow<Map<Uuid, Int>?> = _conversationAssistants.asStateFlow()

    init {
        refreshConversationCount()
        scanConversationAssistants()
    }

    fun refreshConversationCount() {
        viewModelScope.launch {
            _conversationCount.value = conversationRepository.countConversations()
        }
    }

    fun scanConversationAssistants() {
        viewModelScope.launch {
            _conversationAssistants.value = conversationRepository.countConversationsByAssistant()
        }
    }

    /**
     * Create placeholder assistants for assistant IDs referenced in chat records that no longer exist in settings, making these chat records visible again
     * @return The number of restored assistants, returns null when settings are not loaded
     */
    suspend fun recoverAssistantsFromConversations(): Int? {
        val settings = settingsStore.settingsFlow.value
        if (settings.init) return null
        val conversationAssistants = conversationRepository.countConversationsByAssistant()
        _conversationAssistants.value = conversationAssistants
        val existingIds = settings.assistants.map { it.id }.toSet()
        val missing = conversationAssistants
            .filterKeys { it !in existingIds }
            .entries
            .sortedByDescending { it.value }
        if (missing.isEmpty()) return 0
        val recovered = missing.mapIndexed { index, (id, _) ->
            Assistant(id = id, name = "Recovery Assistant ${index + 1}")
        }
        settingsStore.update(settings.copy(assistants = settings.assistants + recovered))
        return recovered.size
    }

    fun updateSettings(settings: Settings) {
        viewModelScope.launch {
            settingsStore.update(settings)
        }
    }

    /**
     * Create a very large dialog to test CursorWindow limitations
     * @param sizeMB target size (MB)
     */
    fun createOversizedConversation(sizeMB: Int = 3) {
        viewModelScope.launch {
            val targetSize = sizeMB * 1024 * 1024
            val messageNodes = mutableListOf<MessageNode>()
            var currentSize = 0

            // Generate a large number of messages until target size is reached
            var index = 0
            while (currentSize < targetSize) {
                // Generate a message containing a large amount of text (~100KB each)
                val largeText = buildString {
                    repeat(100) {
                        append("This is a long piece of test text used to test the size limits of a CursorWindow.")
                        append("Row too big to fit into CursorWindow error usually occurs when a single row of data exceeds 2MB.")
                        append("Lorem ipsum dolor sit amet, consectetur adipiscing elit. ")
                        append("Index: $index, Block: $it. ")
                    }
                }

                val userMessage = UIMessage(
                    id = Uuid.random(),
                    role = MessageRole.USER,
                    parts = listOf(UIMessagePart.Text(largeText)),
                    createdAt = Clock.System.now().toLocalDateTime(TimeZone.currentSystemDefault()),
                )
                val assistantMessage = UIMessage(
                    id = Uuid.random(),
                    role = MessageRole.ASSISTANT,
                    parts = listOf(UIMessagePart.Text("Reply: $largeText")),
                    createdAt = Clock.System.now().toLocalDateTime(TimeZone.currentSystemDefault()),
                )

                messageNodes.add(MessageNode.of(userMessage))
                messageNodes.add(MessageNode.of(assistantMessage))

                currentSize += largeText.length * 2 * 2 // Approximate estimate
                index++
            }

            val conversation = Conversation(
                id = Uuid.random(),
                assistantId = DEFAULT_ASSISTANT_ID,
                title = "Extra large dialogue test (${sizeMB}MB)",
                messageNodes = messageNodes,
            )

            conversationRepository.insertConversation(conversation)
        }
    }

    fun createConversationWithMessages(messageCount: Int = 1024) {
        viewModelScope.launch {
            val messageNodes = ArrayList<MessageNode>(messageCount)
            val timeZone = TimeZone.currentSystemDefault()
            repeat(messageCount) { index ->
                val role = if (index % 2 == 0) MessageRole.USER else MessageRole.ASSISTANT
                val message = UIMessage(
                    id = Uuid.random(),
                    role = role,
                    parts = listOf(UIMessagePart.Text(randomMessageText(index, role))),
                    createdAt = Clock.System.now().toLocalDateTime(timeZone),
                )
                messageNodes.add(MessageNode.of(message))
            }

            val conversation = Conversation(
                id = Uuid.random(),
                assistantId = DEFAULT_ASSISTANT_ID,
                title = "${messageCount} message test",
                messageNodes = messageNodes,
            )

            conversationRepository.insertConversation(conversation)
        }
    }

    private fun randomMessageText(index: Int, role: MessageRole): String {
        val fragments = listOf(
            "fast", "random", "information", "Sample", "used for", "test", "list", "rendering", "scroll", "performance",
            "chat", "dialogue", "content", "structure", "verify", "Pagination", "order", "Stablize", "system",
        )
        val wordCount = Random.nextInt(6, 14)
        val prefix = if (role == MessageRole.USER) "user" else "assistant"
        val body = List(wordCount) { fragments.random() }.joinToString(" ")
        return "$prefix#${index + 1}: $body"
    }
}
