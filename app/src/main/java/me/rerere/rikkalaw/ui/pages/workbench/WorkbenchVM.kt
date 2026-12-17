package me.rerere.rikkalaw.ui.pages.workbench

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import me.rerere.rikkalaw.data.mission.MissionEntity
import me.rerere.rikkalaw.data.mission.MissionRepository
import me.rerere.rikkalaw.data.mission.MissionStatus
import me.rerere.rikkalaw.data.mission.executionStateEnum
import me.rerere.rikkalaw.data.mission.isLive
import me.rerere.rikkalaw.data.mission.statusEnum
import me.rerere.rikkalaw.subagent.SubAgentRegistry
import me.rerere.rikkalaw.subagent.SubAgentRun
import me.rerere.rikkalaw.subagent.SubAgentStatus
import java.util.Calendar

class WorkbenchVM(
    private val missionRepository: MissionRepository,
    private val workspaceRepository: me.rerere.rikkalaw.data.repository.WorkspaceRepository,
    private val missionCreation: me.rerere.rikkalaw.service.mission.MissionCreationService,
    /** Batch 4 - Create a shared path for tasks (the entrance within the session takes the same path). */
    private val missionDraftExecutor: MissionDraftExecutor,
    /** Deleted tasks drop their round snapshots with them — see [delete]. */
    private val snapshotStore: me.rerere.rikkalaw.data.mission.MissionSnapshotStore,
    /** When pausing/finishing/deleting directly from the list, the running round must be stopped together. */
    private val chatService: me.rerere.rikkalaw.service.ChatService,
    subAgentRegistry: SubAgentRegistry,
) : ViewModel() {

    val missions: StateFlow<List<MissionEntity>> = missionRepository.observeAll()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val activeSubAgents: StateFlow<List<SubAgentRun>> = subAgentRegistry.runs
        .map { runs ->
            runs.values
                .filter { it.status == SubAgentStatus.PENDING || it.status == SubAgentStatus.RUNNING }
                .sortedBy { it.startedAtMs }
        }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val activeMissions: StateFlow<List<MissionEntity>> = missions
        .map { list ->
            list.filter {
                it.statusEnum == MissionStatus.ACTIVE || it.statusEnum == MissionStatus.BLOCKED
            }.sortedByDescending { it.updatedAt }
        }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val reviewMissions: StateFlow<List<MissionEntity>> = missions
        .map { list ->
            list.filter { it.statusEnum == MissionStatus.REVIEW }
                .sortedByDescending { it.updatedAt }
        }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val recentDoneMissions: StateFlow<List<MissionEntity>> = missions
        .map { list ->
            list.filter { it.statusEnum == MissionStatus.DONE }
                .sortedByDescending { it.completedAt ?: it.updatedAt }
                .take(3)
        }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val doneToday: StateFlow<Int> = missions
        .map { list ->
            list.count { mission ->
                mission.statusEnum == MissionStatus.DONE &&
                    mission.completedAt?.let { ts -> isToday(ts) } == true
            }
        }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), 0)

    val launchError = MutableStateFlow<String?>(null)

    fun clearLaunchError() {
        launchError.value = null
    }

    /**
     * Creates and seeds the default mission workspace before the create sheet opens, so the
     * workflow picker has something to show on a brand-new install instead of only offering
     * "let the model choose".
     */
    fun prepareWorkflowLibrary() {
        viewModelScope.launch {
            runCatching {
                val workspace = missionCreation.defaultWorkspace()
                missionCreation.seedWorkflows(workspace.id)
            }
        }
    }

    /**
     * Batch C — .md` under `workflows/ of a workspace, for the create sheet's playbook picker.
     * Best-effort: an unreadable workspace yields an empty list (the sheet then shows
     * "Selected by the model" only).
     */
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

    /**
     * Batch 4 — Build tasks.
     *
     * Logic moved into [MissionDraftExecutor]: "Start Task" in the session and here must be the same path, otherwise
     * Sooner or later the two paths of budget/workspace/sources diverge. [sourceConversationId] non-empty indicates that this task is a user
     * Initiated in a conversation (the workbench will also be brought with it when it is opened from the conversation), the task will start running with a summary, and push back the message after it is settled.
     */
    fun createMission(draft: MissionDraft, sourceConversationId: String? = null) {
        viewModelScope.launch {
            val result = runCatching {
                missionDraftExecutor.execute(draft, sourceConversationId = sourceConversationId)
            }.getOrElse { error ->
                launchError.value = error.message ?: error::class.simpleName
                return@launch
            }
            result.launchError?.let { launchError.value = it }
        }
    }

    /** Stop this round of generation and return the posture to IDLE; the task is a no-op when it is not running. */
    private suspend fun stopLiveRound(id: String) {
        val mission = runCatching { missionRepository.getById(id) }.getOrNull() ?: return
        if (!mission.executionStateEnum.isLive) return
        mission.conversationId
            ?.let { raw -> runCatching { kotlin.uuid.Uuid.parse(raw) }.getOrNull() }
            ?.let { conversationId -> runCatching { chatService.stopGeneration(conversationId) } }
        missionRepository.updateExecutionState(
            id,
            me.rerere.rikkalaw.data.mission.MissionExecutionState.IDLE,
        )
    }

    fun transition(id: String, to: MissionStatus) {
        viewModelScope.launch {
            // Pause/Complete/Archive on the list used to only change the task status line: the running round will not receive any notification.
            // The execution_state remains in RUNNING, the foreground service is resident, and the scheduled trigger is always SKIPPED_BUSY.
            if (to != MissionStatus.ACTIVE) runCatching { stopLiveRound(id) }
            missionRepository.transition(id, to)
        }
    }

    fun delete(id: String) {
        viewModelScope.launch {
            runCatching { stopLiveRound(id) }
            // The detail page already purges before deleting; this list path did not, so every
            // task deleted from the workbench left up to 12 × 128 MB of round snapshots on disk
            // forever. Deleting the row must not be the only thing that happens.
            runCatching { snapshotStore.purge(id) }
            missionRepository.delete(id)
        }
    }
}

private fun isToday(timestamp: Long): Boolean {
    val now = Calendar.getInstance()
    val then = Calendar.getInstance().apply { timeInMillis = timestamp }
    return now.get(Calendar.YEAR) == then.get(Calendar.YEAR) &&
        now.get(Calendar.DAY_OF_YEAR) == then.get(Calendar.DAY_OF_YEAR)
}
