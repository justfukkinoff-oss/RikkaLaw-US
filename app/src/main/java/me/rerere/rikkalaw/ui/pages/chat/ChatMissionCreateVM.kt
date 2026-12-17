package me.rerere.rikkalaw.ui.pages.chat

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import kotlin.uuid.Uuid
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import me.rerere.rikkalaw.data.db.entity.WorkspaceEntity
import me.rerere.rikkalaw.data.repository.WorkspaceRepository
import me.rerere.rikkalaw.service.mission.MissionCreationService
import me.rerere.rikkalaw.ui.pages.workbench.MissionDraft
import me.rerere.rikkalaw.ui.pages.workbench.MissionDraftExecutor

/**
 * Batch 4 (M102 Feedback ④) - The point where the task is created in the **current conversation**.
 *
 * Deliberately not jumping to the workbench: The user is chatting about something, and making the "Start Task" a page jump is equivalent to letting him lose the context.
 * Fill out the form again in another interface. So the form pops up on the spot, the target is pre-filled, and after submission, you return to the dialogue below - after the task starts
 * A message will be posted here by MissionConversationEcho.
 *
 * The real task creation logic is in [MissionDraftExecutor] (shared with the workbench). Here we only care about "whether the table is open or not / what to prefill /
 * What's the error?"
 */
class ChatMissionCreateVM(
    private val executor: MissionDraftExecutor,
    private val missionCreation: MissionCreationService,
    private val workspaceRepository: WorkspaceRepository,
) : ViewModel() {

    /** The input parameters of a "start task" are: source conversation + pre-filled target (draft or the text of a message). */
    data class Seed(
        val sourceConversationId: String,
        val goal: String,
    )

    private val _seed = MutableStateFlow<Seed?>(null)

    /** Not empty = Create table is open. */
    val seed: StateFlow<Seed?> = _seed.asStateFlow()

    private val _launchError = MutableStateFlow<String?>(null)

    /** The task was created but did not run in the first round (there was no assistant, the session could not be written...). */
    val launchError: StateFlow<String?> = _launchError.asStateFlow()

    val workspaces: StateFlow<List<WorkspaceEntity>> = workspaceRepository.listFlow()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    /**
     * Open the create table. When [goal] is empty (the input box has no content), the form will only be opened without prefilling.
     */
    fun open(sourceConversationId: Uuid, goal: String) {
        _seed.value = Seed(
            sourceConversationId = sourceConversationId.toString(),
            goal = goal.trim(),
        )
    }

    fun dismiss() {
        _seed.value = null
    }

    fun clearLaunchError() {
        _launchError.value = null
    }

    /** Before creation, pave `workflows/` of the default workspace, otherwise the playbook selector in the table will be empty. */
    fun prepareWorkflowLibrary() {
        viewModelScope.launch {
            runCatching {
                val workspace = missionCreation.defaultWorkspace()
                missionCreation.seedWorkflows(workspace.id)
            }
        }
    }

    suspend fun listWorkflowDocs(workspaceId: String): List<String> = runCatching {
        workspaceRepository.listFiles(
            id = workspaceId,
            area = me.rerere.workspace.WorkspaceStorageArea.FILES,
            path = me.rerere.rikkalaw.service.mission.WORKFLOW_DIR,
        )
            .filter { !it.isDirectory && it.name.endsWith(".md", ignoreCase = true) }
            .map { it.name }
            .sorted()
    }.getOrDefault(emptyList())

    fun create(draft: MissionDraft) {
        val source = _seed.value?.sourceConversationId
        viewModelScope.launch {
            val result = runCatching { executor.execute(draft, sourceConversationId = source) }
                .getOrElse { error ->
                    _launchError.value = error.message ?: error::class.simpleName
                    return@launch
                }
            result.launchError?.let { _launchError.value = it }
        }
    }
}
