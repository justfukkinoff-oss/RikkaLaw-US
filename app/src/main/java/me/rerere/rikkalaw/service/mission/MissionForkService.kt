package me.rerere.rikkalaw.service.mission

import me.rerere.rikkalaw.data.mission.MissionRepository
import me.rerere.rikkalaw.data.mission.acceptanceCriteria
import me.rerere.rikkalaw.data.mission.limits
import me.rerere.rikkalaw.data.mission.workspaceIdOrNull
import me.rerere.rikkalaw.data.repository.WorkspaceRepository
import me.rerere.rikkalaw.data.runevent.RunEventRepository
import me.rerere.rikkalaw.data.runevent.RunEventType

private const val FORK_TITLE_SUFFIX = " · Branch"

/**
 * Batch I - task fork.
 *
 * Purpose: When a task reaches a certain stage, the user wants to "try another way" - not to rework, but to retain all the current products.
 * Start another task to try another solution. This and "continuation" are two different things: continuation is the continuation of the same goal, and bifurcation is the pursuit of the same status quo.
 *different directions**. Compared to Codex's `/fork` (worktree branch), RikkaLaw's equivalent is "new workspace + independent task".
 *
 * Delivery content:
 * 1. Create a new workspace and **copy the current FILES area** ([MissionForkCopy]);
 * 2. Use [MissionCreationService] to create a task and start the first round directly - such forked tasks and manually created tasks
 * Share the same creation path (workflow documents, default workspace, and model-initiated tasks are no exception);
 * 3. Inherit the runtime restrictions, approval status, structured acceptance and hooks of the original task, but **clear the deadline**:
 * Forking is a new task and should not inherit the time constraints of the original task such as "due in ten minutes";
 * 4. Leave a journal (`fork`) on each side so that the blood relationship can be seen on the timeline.
 *
 * No copying: session recording (new tasks start conversations from scratch, otherwise the model will think that it did the previous work),
 * rootfs (common to the tool chain, see the comments of [MissionForkCopy]), round snapshot (the snapshot belongs to the rollback chain of the original task).
 */
class MissionForkService(
    private val missionRepository: MissionRepository,
    private val workspaceRepository: WorkspaceRepository,
    private val creationService: MissionCreationService,
    private val runEventRepository: RunEventRepository,
) {

    data class Result(
        val missionId: String,
        val workspaceId: String,
        val fileCount: Int,
        val started: Boolean,
        /** Non-empty means that the fork itself is successful, but the first round is not started (the task is retained and the user can start it manually). */
        val launchError: String? = null,
    )

    /**
     * Fork [missionId] to a new task; [instruction] is the specific requirement of "another path" and will be written into the goal of the new task.
     * Thus being injected every round (not relying on one-time prompts).
     */
    suspend fun fork(missionId: String, instruction: String = ""): Result {
        val source = missionRepository.getById(missionId)
            ?: error("Task does not exist: $missionId")
        val sourceWorkspace = source.workspaceIdOrNull
            ?: error("The task has no workspace and cannot be forked (generate some products in the task first and try again)")

        val sourceDir = workspaceRepository.filesDir(sourceWorkspace)
            ?: error("Unable to read source workspace directory")
        val workspace = createWorkspace(source.title)
        val targetDir = workspaceRepository.filesDir(workspace.id)
            ?: error("Unable to read new workspace directory")
        val stats = MissionForkCopy.copyTree(sourceDir, targetDir)

        val goal = buildString {
            appendLine(source.description)
            appendLine()
            appendLine("[Branch] This mission is forked from the mission \"${source.title}\".")
            appendLine("The workspace is a copy of the product at the moment of the fork, and you can continue directly on this basis.")
            if (instruction.isNotBlank()) {
                appendLine("Going the other way requires:")
                appendLine(instruction.trim())
            }
        }.trim()

        val creation = creationService.createAndStart(
            MissionCreationService.Request(
                title = "${source.title}$FORK_TITLE_SUFFIX",
                goal = goal,
                // The fork must inherit the acceptance criteria and workflow of the parent task, otherwise the information of "continue as the parent task does"
                // It is simply lost in the subtask, and the user has to check the acceptance item again.
                acceptance = runCatching { source.acceptanceCriteria }.getOrDefault(emptyList()),
                workflow = source.workflowPath,
                workspaceId = workspace.id,
                assistantId = source.assistantId,
                startNow = true,
                // Must land before starting, otherwise round 1 will run with default limits / AUTO approval.
                configure = { missionId ->
                    missionRepository.updateLimits(missionId, source.limits.copy(deadlineAt = null))
                    missionRepository.updateApprovalMode(missionId, source.approvalMode)
                },
            )
        )

        runCatching {
            runEventRepository.emit(
                type = RunEventType.NOTE,
                title = FORK_TITLE,
                detail = "Fork → ${creation.mission.id} (${stats.files} files)" +
                    if (instruction.isBlank()) "" else ": ${instruction.take(120)}",
                missionId = source.id,
            )
            runEventRepository.emit(
                type = RunEventType.NOTE,
                title = FORK_TITLE,
                detail = "Forked from ${source.id} (${stats.files} files)",
                missionId = creation.mission.id,
            )
        }

        return Result(
            missionId = creation.mission.id,
            workspaceId = workspace.id,
            fileCount = stats.files,
            started = creation.started,
            launchError = creation.launchError,
        )
    }

    /** The workspace name must be unique; if there is a duplicate name, add (2), (3)... instead of asking the user to change the name first. */
    private suspend fun createWorkspace(title: String) = workspaceRepository.let { repo ->
        val base = "${title.trim().ifBlank { "Task" }}$FORK_TITLE_SUFFIX"
        val taken = runCatching { repo.getAll().map { it.name }.toSet() }.getOrDefault(emptySet())
        if (base !in taken) return@let repo.create(base)
        var index = 2
        while (index < 100) {
            val candidate = "$base ($index)"
            if (candidate !in taken) return@let repo.create(candidate)
            index++
        }
        repo.create("$base ${System.currentTimeMillis()}")
    }

    companion object {
        /** Forked journal title (one on each side). */
        const val FORK_TITLE: String = "fork"
    }
}
