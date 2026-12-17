package me.rerere.rikkalaw.ui.pages.chat

import android.app.Application
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import androidx.paging.PagingData
import androidx.paging.cachedIn
import androidx.paging.filter
import androidx.paging.insertSeparators
import androidx.paging.map
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.collect
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import me.rerere.rikkalaw.R
import me.rerere.rikkalaw.data.datastore.SettingsStore
import me.rerere.rikkalaw.data.model.Conversation
import me.rerere.rikkalaw.data.mission.MissionConversationFilter
import me.rerere.rikkalaw.data.mission.MissionRepository
import me.rerere.rikkalaw.data.model.Folder
import me.rerere.rikkalaw.data.repository.ConversationRepository
import me.rerere.rikkalaw.data.repository.FolderRepository
import me.rerere.rikkalaw.subagent.SubAgentArchiveRules
import me.rerere.rikkalaw.service.ChatService
import me.rerere.rikkalaw.runtime.util.toLocalString
import java.time.LocalDate
import java.time.ZoneId
import kotlin.uuid.Uuid

/** P2-23 (D7) — why a folder delete did or did not happen, so the UI can explain itself. */
enum class FolderDeleteOutcome { Deleted, Generating, Protected }

/**
 * Batch 4 — All inputs for one conversation list query. It is made into an object because `combine` is full of up to four parameters.
 * Filtering requires two additional inputs, task list and setting items.
 */
private data class DrawerQuery(
    val assistantId: Uuid,
    val folderId: Uuid?,
    val hiddenConversationIds: Set<String>,
    val showMissionConversations: Boolean,
)

class ChatDrawerVM(
    private val context: Application,
    private val settingsStore: SettingsStore,
    private val conversationRepo: ConversationRepository,
    private val folderRepo: FolderRepository,
    private val missionRepository: MissionRepository,
    private val chatService: ChatService,
    private val savedStateHandle: SavedStateHandle,
) : ViewModel() {

    private val assistantIdFlow = settingsStore.settingsFlow
        .map { it.assistantId }
        .distinctUntilChanged()

    // Filter the currently selected folder, null means "uncategorized" view
    private val _selectedFolderId = MutableStateFlow<Uuid?>(null)
    val selectedFolderId: StateFlow<Uuid?> = _selectedFolderId.asStateFlow()

    // Rename dialog's target session, shared across both entries of the drawer (menu item + top title click),
    // Ensure that both open the same dialog box and take the same submission path.
    private val _conversationToRename = MutableStateFlow<Conversation?>(null)
    val conversationToRename: StateFlow<Conversation?> = _conversationToRename.asStateFlow()

    // Current assistant’s folder list (Room Flow, automatically refreshed after additions, deletions and changes)
    val folders: StateFlow<List<Folder>> = assistantIdFlow
        .flatMapLatest { folderRepo.getFoldersOfAssistant(it) }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    /**
     * Batch 4 - The corner mark of the "Tasks" entrance of the drawer: the number of tasks that have not yet been completed (ACTIVE + BLOCKED + REVIEW).
     *
     * Both numbers are useful: `open` draws the corner mark number, `needsUser` determines whether the corner mark is dyed with the "waiting for you to deal with" accent color.
     * Read the task list instead of the session list - the IDLE gap between rounds should not cause the corner icon to flash.
     */
    val missionBadge: StateFlow<MissionBadgeCounts> = missionRepository.observeAll()
        .map { missions ->
            val statuses = missions.map { it.status }
            MissionBadgeCounts(
                open = MissionConversationFilter.openCount(statuses),
                needsUser = MissionConversationFilter.needsUserCount(statuses),
            )
        }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), MissionBadgeCounts())

    /**
     * Conversation list. The execution session of tasks starting from batch 4 does not appear by default (setting item `showMissionConversations` can turn this off
     * filter). Filtering occurs on `PagingData` rather than in SQL: the Room schema does not move this round (see
     * [MissionConversationFilter] description), the paging key is still the database key, and the page turning behavior remains unchanged.
     */
    val conversations: Flow<PagingData<ConversationListItem>> =
        combine(
            assistantIdFlow,
            _selectedFolderId,
            missionRepository.observeAll(),
            settingsStore.settingsFlow
                .map { it.showMissionConversations }
                .distinctUntilChanged(),
        ) { assistantId, folderId, missions, showMissionConversations ->
            DrawerQuery(
                assistantId = assistantId,
                folderId = folderId,
                hiddenConversationIds = MissionConversationFilter.conversationIds(
                    missions.map { it.conversationId }
                ),
                showMissionConversations = showMissionConversations,
            )
        }
            .flatMapLatest { query ->
                val paging = if (query.folderId == null) {
                    conversationRepo.getUnfiledConversationsOfAssistantPaging(query.assistantId)
                } else {
                    conversationRepo.getConversationsOfFolderPaging(query.folderId)
                }
                paging.map { pagingData ->
                    pagingData.filter { conversation ->
                        MissionConversationFilter.isVisible(
                            conversationId = conversation.id.toString(),
                            hiddenIds = query.hiddenConversationIds,
                            showMissionConversations = query.showMissionConversations,
                        )
                    }
                }
            }
            .map { pagingData ->
                pagingData
                    .map { ConversationListItem.Item(it) }
                    .insertSeparators<ConversationListItem.Item, ConversationListItem> { before, after ->
                        when {
                            before == null && after is ConversationListItem.Item -> {
                                if (after.conversation.isPinned) {
                                    ConversationListItem.PinnedHeader
                                } else {
                                    val afterDate = after.conversation.updateAt
                                        .atZone(ZoneId.systemDefault())
                                        .toLocalDate()
                                    ConversationListItem.DateHeader(
                                        date = afterDate,
                                        label = getDateLabel(afterDate)
                                    )
                                }
                            }

                            before is ConversationListItem.Item && after is ConversationListItem.Item -> {
                                if (before.conversation.isPinned && !after.conversation.isPinned) {
                                    val afterDate = after.conversation.updateAt
                                        .atZone(ZoneId.systemDefault())
                                        .toLocalDate()
                                    ConversationListItem.DateHeader(
                                        date = afterDate,
                                        label = getDateLabel(afterDate)
                                    )
                                } else if (!after.conversation.isPinned) {
                                    val beforeDate = before.conversation.updateAt
                                        .atZone(ZoneId.systemDefault())
                                        .toLocalDate()
                                    val afterDate = after.conversation.updateAt
                                        .atZone(ZoneId.systemDefault())
                                        .toLocalDate()

                                    if (beforeDate != afterDate) {
                                        ConversationListItem.DateHeader(
                                            date = afterDate,
                                            label = getDateLabel(afterDate)
                                        )
                                    } else {
                                        null
                                    }
                                } else {
                                    null
                                }
                            }

                            else -> null
                        }
                    }
            }
            .cachedIn(viewModelScope)

    val scrollIndex: Int get() = savedStateHandle["scrollIndex"] ?: 0
    val scrollOffset: Int get() = savedStateHandle["scrollOffset"] ?: 0

    init {
        // Reset folder filtering when switching assistants and return to "Chat" view.
        // Avoid continuing to display conversations in the previous assistant folder (folders are grouped within the assistant)
        viewModelScope.launch {
            assistantIdFlow.collect {
                _selectedFolderId.value = null
            }
        }
    }

    fun saveScrollPosition(index: Int, offset: Int) {
        savedStateHandle["scrollIndex"] = index
        savedStateHandle["scrollOffset"] = offset
    }

    fun selectFolder(folderId: Uuid?) {
        _selectedFolderId.value = folderId
    }

    /**
     * P2-23 (D7) — create a folder, optionally marking it as this assistant's sub-agent archive.
     * Marking writes the same single slot the assistant settings screen writes.
     */
    fun createFolder(name: String, archive: Boolean = false) {
        val trimmed = name.trim()
        if (trimmed.isEmpty()) return
        viewModelScope.launch {
            val assistantId = assistantIdFlow.first()
            val folder = folderRepo.createFolder(assistantId, trimmed)
            if (archive) setArchiveFolder(assistantId, folder.id)
        }
    }

    fun renameFolder(folderId: Uuid, name: String, archive: Boolean = false) {
        val trimmed = name.trim()
        if (trimmed.isEmpty()) return
        viewModelScope.launch {
            folderRepo.renameFolder(folderId, trimmed)
            val assistantId = assistantIdFlow.first()
            val current = settingsStore.settingsFlow.value.subAgentArchiveFolders[assistantId.toString()]
            // Only touch the archive slot when this choice concerns it: turning it on sets the
            // slot; turning it off clears it ONLY if this folder owned it, so toggling an
            // unrelated folder's switch cannot silently unset the real one.
            when {
                archive -> setArchiveFolder(assistantId, folderId)
                current == folderId.toString() -> setArchiveFolder(assistantId, null)
            }
        }
    }

    /** Write (or clear, with a null [folderId]) the assistant's archive-folder slot. */
    private suspend fun setArchiveFolder(assistantId: Uuid, folderId: Uuid?) {
        settingsStore.update { s ->
            val key = assistantId.toString()
            val next = s.subAgentArchiveFolders.toMutableMap()
            if (folderId == null) next.remove(key) else next[key] = folderId.toString()
            s.copy(subAgentArchiveFolders = next)
        }
    }

    /** The assistant's archive folder, or null. Pre-fills the create/rename dialogs. */
    val archiveFolderId: StateFlow<Uuid?> =
        combine(settingsStore.settingsFlow, assistantIdFlow) { s, a ->
            SubAgentArchiveRules.targetFolderId(s.subAgentArchiveFolders, a.toString())
                ?.let { Uuid.parse(it) }
        }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), null)

    /**
     * The archive folder once it holds a conversation — the one folder the UI must not let the
     * user delete. Null when nothing is marked, or the marked one is empty (an empty mistake is
     * still removable).
     */
    val protectedFolderId: StateFlow<Uuid?> = archiveFolderId
        .flatMapLatest { id ->
            if (id == null) flowOf(null)
            else conversationRepo.countInFolderFlow(id).map { count -> if (count > 0) id else null }
        }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), null)

    /**
     
     *
     * P2-23 (D7): If the folder is the current assistant's "Sub-Agent Archive" target** and there is a conversation in it**, refuse to delete it
     * ([FolderDeleteOutcome.Protected]) - Empty folders are not protected, and those created by mistake can still be deleted. There are files being generated in the folder
     * Sessions are also rejected ([FolderDeleteOutcome.Generating]). Both return a reason and the UI prompts accordingly.
     */
    suspend fun deleteFolder(folderId: Uuid): FolderDeleteOutcome {
        if (chatService.hasGeneratingConversationInFolder(folderId)) {
            return FolderDeleteOutcome.Generating
        }
        val assistantId = assistantIdFlow.first()
        val isTarget =
            settingsStore.settingsFlow.value.subAgentArchiveFolders[assistantId.toString()] == folderId.toString()
        if (SubAgentArchiveRules.isProtected(isTarget, folderRepo.countConversations(folderId))) {
            return FolderDeleteOutcome.Protected
        }
        // When the archive target is deleted (empty folders can be deleted), clear the target in the settings to avoid writing the dangling folder_id next time.
        if (isTarget) setArchiveFolder(assistantId, null)
        // Deleted by ChatService: the folderId of the active session memory will be cleared synchronously to avoid saving the entire object and writing it back to the deleted folder.
        chatService.deleteFolder(folderId)
        if (_selectedFolderId.value == folderId) {
            _selectedFolderId.value = null
        }
        return FolderDeleteOutcome.Deleted
    }

    fun moveConversationToFolder(conversationId: Uuid, folderId: Uuid?) {
        viewModelScope.launch {
            // Moved via ChatService: Active sessions will synchronize the memory state first to avoid subsequent overwriting of folder_id when the entire object is saved.
            chatService.moveConversationToFolder(conversationId, folderId)
        }
    }

    fun moveConversationsToFolder(conversationIds: Collection<Uuid>, folderId: Uuid?) {
        if (conversationIds.isEmpty()) return
        viewModelScope.launch {
            chatService.moveConversationsToFolder(conversationIds, folderId)
        }
    }

    /** Move batches to other assistants. Returns the Job so that the UI can refresh the list after completion. */
    fun moveConversationsToAssistant(
        conversationIds: Collection<Uuid>,
        targetAssistantId: Uuid,
    ): kotlinx.coroutines.Job {
        val ids = conversationIds.distinct()
        return viewModelScope.launch {
            if (ids.isEmpty()) return@launch
            chatService.moveConversationsToAssistant(ids, targetAssistantId)
        }
    }

    /** After the current session is moved, switch the current assistant in the settings to have the same behavior as single move. */
    fun switchAssistant(assistantId: Uuid) {
        viewModelScope.launch {
            settingsStore.updateAssistant(assistantId)
        }
    }

    /** Delete in bulk. Returns the Job so that the confirmation box exits the multi-select and refreshes the list when completed. */
    fun deleteConversations(conversationIds: Collection<Uuid>): kotlinx.coroutines.Job {
        val ids = conversationIds.distinct()
        return viewModelScope.launch {
            if (ids.isEmpty()) return@launch
            chatService.deleteConversations(ids)
        }
    }

    /**
     * Whether drawer multi-selection is in progress. The return key of ChatPage is registered later than the drawer content. This flag must be read.
     * Otherwise, returning will directly close the drawer instead of exiting the multi-select.
     */
    private val _multiSelectActive = MutableStateFlow(false)
    val multiSelectActive: StateFlow<Boolean> = _multiSelectActive.asStateFlow()

    private val _exitMultiSelectTick = MutableStateFlow(0)
    val exitMultiSelectTick: StateFlow<Int> = _exitMultiSelectTick.asStateFlow()

    fun setMultiSelectActive(active: Boolean) {
        _multiSelectActive.value = active
    }

    /** Called by the outer return key; the drawer clears the local selection state after collecting [exitMultiSelectTick]. */
    fun requestExitMultiSelect() {
        _exitMultiSelectTick.value = _exitMultiSelectTick.value + 1
    }

    /**
     * Create a new folder and move the selected session into it, and then switch to the folder to easily confirm the archiving result.
     * Return [kotlinx.coroutines.Job] to facilitate UI refresh/exit multi-selection after completion.
     */
    fun createFolderAndMoveConversations(
        name: String,
        conversationIds: Collection<Uuid>,
        archive: Boolean = false,
    ): kotlinx.coroutines.Job {
        val trimmed = name.trim()
        val ids = conversationIds.distinct()
        return viewModelScope.launch {
            if (trimmed.isEmpty() || ids.isEmpty()) return@launch
            val assistantId = assistantIdFlow.first()
            val folder = folderRepo.createFolder(assistantId, trimmed)
            if (archive) setArchiveFolder(assistantId, folder.id)
            chatService.moveConversationsToFolder(ids, folder.id)
            selectFolder(folder.id)
        }
    }

    fun requestRenameConversation(conversation: Conversation) {
        _conversationToRename.value = conversation
    }

    fun dismissRenameConversation() {
        _conversationToRename.value = null
    }

    fun renameConversation(conversationId: Uuid, title: String) {
        val trimmed = title.trim()
        _conversationToRename.value = null
        if (trimmed.isEmpty()) return
        viewModelScope.launch {
            // Renamed by ChatService: Active sessions will synchronize the memory state first to avoid subsequent overwriting of the title when the entire object is saved.
            chatService.renameConversation(conversationId, trimmed)
        }
    }

    private fun getDateLabel(date: LocalDate): String {
        val today = LocalDate.now()
        val yesterday = today.minusDays(1)
        return when (date) {
            today -> context.getString(R.string.chat_page_today)
            yesterday -> context.getString(R.string.chat_page_yesterday)
            else -> date.toLocalString(date.year != today.year)
        }
    }
}

/**
 * Two numbers in the corner of the drawer "Task".
 *
 * [open] is the total number of tasks drawn in the corners (unfinished tasks), and [needsUser] is the ones that are actually waiting for someone to take action.
 * (BLOCKED + REVIEW). The corner mark is only big enough for one number, so the total remains the same, and [needsUser] is used to change the color.
 */
data class MissionBadgeCounts(
    val open: Int = 0,
    val needsUser: Int = 0,
)
