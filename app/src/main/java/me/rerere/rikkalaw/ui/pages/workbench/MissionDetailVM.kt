package me.rerere.rikkalaw.ui.pages.workbench

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import me.rerere.rikkalaw.data.mission.Artifact
import me.rerere.rikkalaw.data.mission.ArtifactsRepository
import me.rerere.rikkalaw.data.mission.MissionEntity
import me.rerere.rikkalaw.data.mission.MissionExecutionState
import me.rerere.rikkalaw.data.mission.MissionLimits
import me.rerere.rikkalaw.data.mission.MissionRepository
import me.rerere.rikkalaw.data.mission.MissionSnapshot
import me.rerere.rikkalaw.data.mission.MissionSnapshotStore
import me.rerere.rikkalaw.data.mission.MissionSettlement
import me.rerere.rikkalaw.data.mission.MissionStatus
import me.rerere.rikkalaw.data.mission.acceptanceChecked
import me.rerere.rikkalaw.data.mission.executionStateEnum
import me.rerere.rikkalaw.data.mission.isLive
import me.rerere.rikkalaw.data.runevent.RunEventEntity
import me.rerere.rikkalaw.data.datastore.SettingsStore
import me.rerere.rikkalaw.data.repository.WorkspaceRepository
import me.rerere.rikkalaw.data.runevent.RunEventType
import me.rerere.rikkalaw.service.ChatService
import me.rerere.rikkalaw.service.mission.LaunchSource
import me.rerere.rikkalaw.service.mission.MissionForkService
import me.rerere.rikkalaw.service.mission.MissionContinueComposer
import me.rerere.rikkalaw.service.mission.MissionConversationEcho
import me.rerere.rikkalaw.service.mission.MissionLauncher
import me.rerere.rikkalaw.service.mission.MissionWorkflowDocs
import me.rerere.rikkalaw.service.mission.WORKFLOW_DIR
import me.rerere.workspace.WorkspaceStorageArea
import java.io.ByteArrayOutputStream
import java.io.File
import kotlin.uuid.Uuid

class MissionDetailVM(
    private val missionId: String,
    private val missionRepository: MissionRepository,
    private val artifactsRepository: ArtifactsRepository,
    private val workspaceRepository: WorkspaceRepository,
    private val settingsStore: SettingsStore,
    private val chatService: ChatService,
    private val missionLauncher: MissionLauncher,
    /** Batch F — round snapshot (for rollback). */
    private val snapshotStore: MissionSnapshotStore,
    /** Batch I - task forking. */
    private val forkService: MissionForkService,
    /** Batch 4 - When the user passes the acceptance here, he also replies "Completed" to the source dialog. */
    private val missionEcho: MissionConversationEcho,
) : ViewModel() {

    val mission: StateFlow<MissionEntity?> = missionRepository.observeMission(missionId)
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), null)

    val events: StateFlow<List<RunEventEntity>> = missionRepository.observeEvents(missionId)
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    /** Settlement card data — null until the mission row is first read. */
    val settlement: StateFlow<MissionSettlement?> = artifactsRepository.observeSettlement(missionId)
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), null)

    /** Artifacts produced by the mission, oldest first. */
    val artifacts: StateFlow<List<Artifact>> = artifactsRepository.observeArtifacts(missionId)
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    fun toggleAcceptance(index: Int) {
        viewModelScope.launch {
            val current = mission.value ?: return@launch
            val checked = current.acceptanceChecked.toMutableList()
            if (index in checked) {
                checked.remove(index)
            } else {
                checked.add(index)
            }
            missionRepository.setAcceptanceChecked(missionId, checked.sorted())
        }
    }

    fun transition(to: MissionStatus) {
        viewModelScope.launch {
            val m = runCatching { missionRepository.getById(missionId) }.getOrNull()
            // A transition out of ACTIVE ends the mission, not just its label. Stop the round
            // that may still be generating and park the runtime, so a later restart cannot
            // resume it as an unfinished mission.
            if (m != null && to != MissionStatus.ACTIVE && m.executionStateEnum.isLive) {
                missionRepository.logEvent(
                    missionId = missionId,
                    type = RunEventType.NOTE,
                    title = "user_stop",
                    detail = "mission -> $to",
                    runId = m.lastRunId,
                )
                // Park the posture before cancelling: the generation's terminal callback may
                // fire inside stopGeneration, and the supervisor must already see IDLE.
                missionRepository.updateExecutionState(missionId, MissionExecutionState.IDLE)
                m.conversationId
                    ?.let { raw -> runCatching { Uuid.parse(raw) }.getOrNull() }
                    ?.let { conv -> runCatching { chatService.stopGeneration(conv) } }
            }
            missionRepository.transition(missionId, to)
            // Batch 4 - Users who click "Acceptance Passed" on the details page will also receive a response: The way to complete the task is not only the supervision of automatic closing.
            // The user in the source conversation only cares about "whether the task is completed or not" and does not care who dropped DONE.
            // Idempotence is guaranteed internally by echo (the same task and the same status are only pushed once), so it's okay to run into the supervisor's path.
            if (to == MissionStatus.DONE) {
                runCatching {
                    val fresh = missionRepository.getById(missionId) ?: return@runCatching
                    missionEcho.onSettled(fresh, MissionStatus.DONE, "You confirmed the delivery in the task details")
                }
            }
        }
    }

    /** Batch B — arm / pause the mission's start trigger. */
    fun setTriggerEnabled(id: String, enabled: Boolean) {
        viewModelScope.launch {
            missionRepository.setTriggerEnabled(id, enabled)
        }
    }

    // ------------------------------------------------------------------
    // Batch D — workflow documents (pick / create / follow-up on review)
    // ------------------------------------------------------------------

    /**
     * Lists the workspace's .md` under `workflows/ as relative paths (`workflows/x.md`),
     * sorted. Empty when the mission has no resolvable workspace or the directory is
     * missing — the dialog then shows only the "model chooses" option.
     */
    suspend fun listWorkflowDocs(): List<String> = runCatching {
        val workspaceId = resolveWorkspaceId() ?: return@runCatching emptyList()
        workspaceRepository.listFiles(
            id = workspaceId,
            area = WorkspaceStorageArea.FILES,
            path = WORKFLOW_DIR,
        )
            .filter { !it.isDirectory && it.name.endsWith(".md", ignoreCase = true) }
            .map { MissionWorkflowDocs.pathOf(it.name) }
            .filter { MissionWorkflowDocs.isWorkflowDoc(it) }
            .sorted()
    }.getOrDefault(emptyList())

    /** Pin the mission to [path] (`workflows/x.md`) or back to model-chooses (`null`). */
    fun setWorkflowPath(path: String?) {
        viewModelScope.launch {
            missionRepository.updateWorkflowPath(missionId, path)
            missionRepository.logEvent(
                missionId = missionId,
                type = RunEventType.NOTE,
                title = "workflow_set",
                detail = path ?: "model chooses",
            )
        }
    }

    /**
     * Creates `workflows/<sanitized-name>.md` from the built-in template and pins the
     * mission to it. Returns the new relative path, or null when the input is unusable,
     * the mission has no workspace, or a document with that name already exists (the
     * dialog keeps the user's text so they can pick another name).
     */
    suspend fun createWorkflowDoc(rawName: String): String? = runCatching {
        val workspaceId = resolveWorkspaceId() ?: return@runCatching null
        val path = MissionWorkflowDocs.sanitizeDocName(rawName) ?: return@runCatching null
        if (path in listWorkflowDocs()) return@runCatching null
        val title = rawName.trim().removeSuffix(".md").ifBlank { "Workflow" }
        workspaceRepository.writeText(
            id = workspaceId,
            path = path,
            text = MissionWorkflowDocs.template(
                title = title,
                goal = mission.value?.description.orEmpty(),
            ),
            overwrite = false,
        )
        missionRepository.updateWorkflowPath(missionId, path)
        missionRepository.logEvent(
            missionId = missionId,
            type = RunEventType.NOTE,
            title = "workflow_created",
            detail = path,
        )
        path
    }.getOrNull()

    /**
     * Batch D — a review rejection: record the user's change request, return the mission to
     * ACTIVE and start a fresh round in the same conversation carrying the feedback.
     *
     * The resume counter is reset first: the rejection is a deliberate user action, so the
     * auto-continue breaker should give the rework its full budget rather than inheriting
     * an exhausted one. If the launch fails (no conversation yet, no assistant), the
     * mission stays ACTIVE so the user can start it manually; the toast carries the reason.
     */
    fun requestChanges(feedback: String) {
        viewModelScope.launch {
            val m = runCatching { missionRepository.getById(missionId) }.getOrNull() ?: return@launch
            val trimmed = feedback.trim()
            missionRepository.logEvent(
                missionId = missionId,
                type = RunEventType.NOTE,
                title = "review_rework",
                detail = trimmed.ifBlank { null },
                runId = m.lastRunId,
            )
            missionRepository.transition(missionId, MissionStatus.ACTIVE, note = "review rework")
            missionRepository.resetResumeCount(missionId)
            val prompt = MissionContinueComposer.composeRework(trimmed)
            val outcome = missionLauncher.launch(
                missionId = missionId,
                source = LaunchSource.Continue(round = 1),
                continuePrompt = prompt,
            )
            if (!outcome.ok) launchError.value = outcome.error
        }
    }

    /**
     * Batch B.5 — edit the circuit-breaker limits after creation. Previously they could only
     * be set in the create sheet; a mission that keeps parking itself needs to be tuned
     * from the detail page without being recreated.
     */
    fun updateLimits(limits: MissionLimits) {
        viewModelScope.launch {
            missionRepository.updateLimits(missionId, limits)
        }
    }

    fun addNote(text: String) {
        viewModelScope.launch {
            missionRepository.logEvent(
                missionId = missionId,
                type = RunEventType.NOTE,
                title = text,
            )
        }
    }

    fun delete(onDeleted: () -> Unit) {
        viewModelScope.launch {
            // Delete the running task: stop the generation first, otherwise it will continue to burn tokens after the row is deleted, and there will be no
            // There is no place to stop (the mission no longer exists).
            runCatching {
                val mission = missionRepository.getById(missionId)
                if (mission != null && mission.executionStateEnum.isLive) {
                    mission.conversationId
                        ?.let { raw -> runCatching { kotlin.uuid.Uuid.parse(raw) }.getOrNull() }
                        ?.let { conversationId -> runCatching { chatService.stopGeneration(conversationId) } }
                }
            }
            runCatching { snapshotStore.purge(missionId) }
            missionRepository.delete(missionId)
            onDeleted()
        }
    }

    // ------------------------------------------------------------------
    // Batch F — round snapshot/rollback
    // ------------------------------------------------------------------

    private val _snapshots = MutableStateFlow<List<MissionSnapshot>>(emptyList())

    /** A round snapshot of the task, latest first. */
    val snapshots: StateFlow<List<MissionSnapshot>> = _snapshots

    /** Rollback result prompt (one-time); [clearRollbackMessage] after the page is consumed with toast. */
    private val _rollbackMessage = MutableStateFlow<String?>(null)
    val rollbackMessage: StateFlow<String?> = _rollbackMessage

    fun clearRollbackMessage() {
        _rollbackMessage.value = null
    }

    /** Read the snapshot index again (called when opening the dialog box). */
    fun refreshSnapshots() {
        viewModelScope.launch {
            _snapshots.value = runCatching { snapshotStore.list(missionId) }.getOrDefault(emptyList())
        }
    }

    /**
     * Return the workspace to the state taken by [snapshot].
     *
     * Dangerous operation, so only call it from the "secondary confirmation" UI entrance. The current state before restoration will be automatically saved as a `pre_restore`
     * Snapshots (see [MissionSnapshotStore.restore]), so the rollback itself can be undone.
     */
    fun rollbackTo(snapshot: MissionSnapshot) {
        viewModelScope.launch {
            val mission = runCatching { missionRepository.getById(missionId) }.getOrNull()
            // Changing files while a round is running is equivalent to stealing the floor from under its feet: let the user stop the round first.
            if (mission != null && mission.executionStateEnum.isLive) {
                _rollbackMessage.value = "The task is being executed. Stop the current round first and then roll back."
                return@launch
            }
            val workspaceId = resolveWorkspaceId()
            if (workspaceId == null) {
                _rollbackMessage.value = "The task is not bound to the workspace and cannot be rolled back"
                return@launch
            }
            val dir = runCatching { workspaceRepository.filesDir(workspaceId) }.getOrNull()
            if (dir == null) {
                _rollbackMessage.value = "The workspace directory does not exist and cannot be rolled back"
                return@launch
            }
            when (val result = snapshotStore.restore(dir, snapshot)) {
                is MissionSnapshotStore.RestoreResult.Restored -> {
                    val safety = result.safetySnapshotId?.let { "(The state before rollback has been saved as $it)" }.orEmpty()
                    missionRepository.logEvent(
                        missionId = missionId,
                        type = RunEventType.NOTE,
                        title = "rollback",
                        detail = "Go back to before the start of round ${snapshot.round} · ${result.fileCount} files $safety",
                    )
                    _rollbackMessage.value = "Has returned to $safety before the start of round ${snapshot.round}"
                    refreshSnapshots()
                }

                is MissionSnapshotStore.RestoreResult.Failed -> {
                    _rollbackMessage.value = result.reason
                }
            }
        }
    }

    // ------------------------------------------------------------------
    // Batch A — run controls (launch / stop / relaunch)
    // ------------------------------------------------------------------

    /** One-shot launch failure message; consumed by the page via a toast, then cleared. */
    val launchError = MutableStateFlow<String?>(null)

    fun clearLaunchError() {
        launchError.value = null
    }

    /** User-initiated stop: halt generation on the bound conversation and park the runtime. */
    fun stopRun() {
        viewModelScope.launch {
            val m = mission.value ?: return@launch
            val convId = m.conversationId?.let { runCatching { Uuid.parse(it) }.getOrNull() }
                ?: return@launch
            // Journal the stop BEFORE cancelling the generation: the round then ends as a
            // normal COMPLETED run, and the supervisor must be able to see this NOTE on the
            // run's own journal (hence the runId) or it will happily "continue" the stop.
            missionRepository.logEvent(
                missionId = missionId,
                type = RunEventType.NOTE,
                title = "user_stop",
                runId = m.lastRunId,
            )
            // Park the posture before cancelling: the generation's terminal callback may fire
            // inside stopGeneration, and the supervisor must already see IDLE.
            missionRepository.updateExecutionState(missionId, MissionExecutionState.IDLE)
            runCatching { chatService.stopGeneration(convId) }
        }
    }

    /**
     * Batch I - Fork: Copy the current product to a new workspace, start a new task and go another way.
     *
     * The result is exposed to the page (message + new task id) using [forkOutcome], and the page is responsible for prompting; there is no navigation here,
     * Prevent the VM from relying on the navigation stack.
     */
    val forkOutcome = MutableStateFlow<ForkOutcome?>(null)

    data class ForkOutcome(val missionId: String, val message: String)

    fun fork(instruction: String) {
        viewModelScope.launch {
            val outcome = runCatching { forkService.fork(missionId, instruction) }
                .getOrElse { error ->
                    forkOutcome.value = ForkOutcome(
                        missionId = "",
                        message = "Fork failed: ${error.message ?: "unknown reason"}",
                    )
                    return@launch
                }
            forkOutcome.value = ForkOutcome(
                missionId = outcome.missionId,
                message = if (outcome.started) {
                    "Forked, new task started (${outcome.fileCount} files)"
                } else {
                    "It has been forked into a new task, but the first round did not start: ${outcome.launchError ?: "start manually"}"
                },
            )
        }
    }

    fun clearForkOutcome() {
        forkOutcome.value = null
    }

    /** First / manual launch of the mission (wish-style Create source). */
    fun launchMission() {
        viewModelScope.launch {
            val o = missionLauncher.launch(missionId, LaunchSource.Create)
            if (!o.ok) launchError.value = o.error
        }
    }

    /** Restart a blocked mission: reset the auto-continue budget, re-activate, launch fresh. */
    fun relaunch() {
        viewModelScope.launch {
            missionRepository.resetResumeCount(missionId)
            missionRepository.transition(missionId, MissionStatus.ACTIVE)
            val o = missionLauncher.launch(missionId, LaunchSource.Create)
            if (!o.ok) launchError.value = o.error
        }
    }

    // ------------------------------------------------------------------
    // Batch 1 — artifact open / share (delivery loop)
    // ------------------------------------------------------------------

    /**
     * Load an artifact file's text through the mission's bound workspace, for the
     * in-app preview dialog. Best-effort: null when the assistant / workspace / file
     * cannot be resolved (deleted workspace, oversized file, unreadable content).
     */
    suspend fun loadArtifactText(path: String): String? = try {
        readArtifactBytes(path)?.toString(Charsets.UTF_8)
    } catch (e: Exception) {
        null
    }

    /**
     * Export an artifact into [cacheDir] so the page can hand the file to a
     * FileProvider share intent. Best-effort; null when the file cannot be read.
     */
    suspend fun exportArtifactToCache(path: String, cacheDir: File): File? = try {
        val bytes = readArtifactBytes(path) ?: return null
        val dir = File(cacheDir, "artifact_share").apply { mkdirs() }
        val file = File(dir, path.substringAfterLast('/').ifBlank { "artifact" })
        file.writeBytes(bytes)
        file
    } catch (e: Exception) {
        null
    }

    /**
     * Get the product bytes in the order of "workspace Rootfs first, then host file".
     *
     * There are two types of paths in the product list: the workspace tool writes the absolute path in Rootfs, and `write_text_file`
     * Written is the host path (`~/…` or `/sdcard/…`). In the past, only `rootfsFileSize` / was used here.
     * `exportRootfsFile`, so the latter always returns null when you click preview or share on the details page.
     */
    private suspend fun readArtifactBytes(path: String): ByteArray? {
        val workspaceId = resolveWorkspaceId()
        if (workspaceId != null && path.startsWith("/")) {
            val fromRootfs = runCatching {
                val size = workspaceRepository.rootfsFileSize(workspaceId, path)
                if (size < 0L || size > MAX_ARTIFACT_READ_BYTES) return@runCatching null
                ByteArrayOutputStream().use { out ->
                    workspaceRepository.exportRootfsFile(workspaceId, path, out)
                    out.toByteArray()
                }
            }.getOrNull()
            if (fromRootfs != null) return fromRootfs
        }
        val host = runCatching {
            File(me.rerere.rikkalaw.data.ai.tools.local.AgentWorkspace.expand(path))
        }.getOrNull() ?: return null
        if (!host.isFile || host.length() > MAX_ARTIFACT_READ_BYTES) return null
        return host.readBytes()
    }

    /** Resolve the workspace bound to the mission, if any. */
    private suspend fun resolveWorkspaceId(): String? {
        // The mission's own binding wins; fall back to its assistant's workspace.
        mission.value?.workspaceId?.takeIf { it.isNotBlank() }?.let { return it }
        val assistantId = mission.value?.assistantId ?: return null
        val settings = settingsStore.settingsFlow.value
        val assistant = settings.assistants.firstOrNull { it.id.toString() == assistantId } ?: return null
        return assistant.workspaceId?.toString()
    }

    companion object {
        /** Preview / share cap — 2 MB, matching the workspace preview bound. */
        private const val MAX_ARTIFACT_READ_BYTES = 2L * 1024 * 1024
    }
}
