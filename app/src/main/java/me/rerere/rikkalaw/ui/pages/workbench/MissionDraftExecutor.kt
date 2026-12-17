package me.rerere.rikkalaw.ui.pages.workbench

import kotlin.uuid.Uuid
import kotlinx.serialization.encodeToString
import me.rerere.ai.core.MessageRole
import me.rerere.ai.ui.UIMessage
import me.rerere.ai.ui.UIMessagePart
import me.rerere.ai.ui.speaker
import me.rerere.rikkalaw.data.mission.ConversationBrief
import me.rerere.rikkalaw.data.mission.MissionLimits
import me.rerere.rikkalaw.data.mission.MissionRepository
import me.rerere.rikkalaw.data.repository.ConversationRepository
import me.rerere.rikkalaw.runtime.util.JsonInstant
import me.rerere.rikkalaw.service.mission.LaunchSource
import me.rerere.rikkalaw.service.mission.MissionConversationEcho
import me.rerere.rikkalaw.service.mission.MissionCreationService
import me.rerere.rikkalaw.service.mission.MissionLauncher
import me.rerere.rikkalaw.workflow.model.TriggerSpec

/**
 * Turn a copy of the creation table [MissionDraft] into a task: CCB -> Allocation workspace / Approval / Budget / Trigger -> First round start
 * ->Reply a sentence to the source conversation.
 *
 * Extracted because **Start the task from the dialogue** and **Start the task from the workbench** must be the same path: copy a copy of the task creation from both sides
 * Logic, sooner or later there will be ghost stories like "tasks created from dialogue have no workspace" and "tasks created from workbench have different budgets".
 * The difference is only one parameter: `sourceConversationId` of [execute].
 *
 * When [sourceConversationId] is not empty, do two things, and do them only once:
 * - Before the first round of briefing, spell the source conversation summary ([ConversationBrief], only use the Create round);
 * - Write the source into `limits_json`, and then [MissionConversationEcho] will push back the message when the task is finalized.
 */
class MissionDraftExecutor(
    private val missionRepository: MissionRepository,
    private val missionCreation: MissionCreationService,
    private val missionLauncher: MissionLauncher,
    private val conversationRepository: ConversationRepository,
    private val echo: MissionConversationEcho,
) {

    /** `missionId` is never empty (the row has been created); [launchError] is non-empty and means that the task is there but has not been run in the first round. */
    data class Result(
        val missionId: String,
        val launchError: String? = null,
    )

    suspend fun execute(draft: MissionDraft, sourceConversationId: String? = null): Result {
        val sourceId = sourceConversationId
            ?.trim()
            ?.takeIf { it.isNotEmpty() }
            ?.takeIf { raw -> runCatching { Uuid.parse(raw) }.isSuccess }

        // Batch B — trigger start mode: serialize the spec; null = the immediate wish-style path.
        val triggerJson = draft.trigger?.let { spec ->
            runCatching { JsonInstant.encodeToString<TriggerSpec>(spec) }.getOrNull()
        }
        // Default workspace + workflow seeding: a mission created without an explicit workspace
        // used to have no `workflows/` folder at all, so the picker and the model's chooser were
        // always empty. The creation service owns that guarantee.
        val workspaceId = draft.workspaceId ?: runCatching {
            missionCreation.defaultWorkspace().id
        }.getOrNull()
        if (workspaceId != null) {
            runCatching { missionCreation.seedWorkflows(workspaceId) }
        }

        val mission = missionRepository.create(
            title = draft.title,
            description = draft.description,
            acceptance = draft.goals,
            conversationId = null,
            triggerJson = triggerJson,
            cooldownSeconds = if (triggerJson != null) draft.cooldownSeconds else 0,
            maxRunsPerDay = if (triggerJson != null) draft.maxRunsPerDay else null,
            workflowPath = draft.workflowPath,
        )
        missionRepository.updateWorkspaceAndAssistant(mission.id, workspaceId, draft.assistantId)
        draft.approvalMode?.let { missionRepository.updateApprovalMode(mission.id, it) }

        // Batch 4 - Budget level: All unfilled fields in the draft will take the default value of MissionLimits (standard level).
        // No longer copy the magic number 5 / 2 / 500_000 here (changing the default value in this way is equivalent to changing two places, which will be out of sync sooner or later).
        // The source dialogue is also the reason why "limits must be written": it lives in limits_json (see the description of MissionLimits).
        val hasBudgetOverride = draft.maxResumeRounds != null || draft.stallRounds != null ||
            draft.tokenBudget != null || draft.roundTimeoutMinutes != null ||
            draft.wrapUpMinutes != null || draft.requireConfirmation
        if (hasBudgetOverride || sourceId != null) {
            val defaults = MissionLimits()
            missionRepository.updateLimits(
                mission.id,
                defaults.copy(
                    maxResumeRounds = draft.maxResumeRounds ?: defaults.maxResumeRounds,
                    stallRounds = draft.stallRounds ?: defaults.stallRounds,
                    tokenBudget = draft.tokenBudget ?: defaults.tokenBudget,
                    requireConfirmation = draft.requireConfirmation,
                    roundTimeoutMinutes = draft.roundTimeoutMinutes ?: defaults.roundTimeoutMinutes,
                    wrapUpMinutes = draft.wrapUpMinutes ?: defaults.wrapUpMinutes,
                    sourceConversationId = sourceId,
                ),
            )
        }

        if (triggerJson != null) {
            // Trigger-driven: MissionScheduler picks the mission up; do not launch now.
            runCatching {
                missionRepository.logEvent(
                    mission.id,
                    me.rerere.rikkalaw.data.runevent.RunEventType.NOTE,
                    title = "trigger_armed",
                    detail = draft.trigger?.let { it::class.simpleName },
                )
            }
            return Result(mission.id)
        }

        val brief = sourceId?.let { briefFor(it) }
        val outcome = missionLauncher.launch(
            missionId = mission.id,
            source = LaunchSource.Create,
            firstRoundBrief = brief,
        )
        if (!outcome.ok) {
            return Result(mission.id, launchError = outcome.error)
        }

        // Echo: Read the latest line once and get the limits just written in (the source conversation id is in it).
        val fresh = runCatching { missionRepository.getById(mission.id) }.getOrNull() ?: mission
        echo.onStarted(fresh)
        return Result(mission.id)
    }

    /**
     * A summary of the source conversation. If it cannot be retrieved (session has been deleted, library is busy), null will be returned - the task will run as usual, but without background.
     */
    suspend fun briefFor(conversationId: String): String? {
        val uuid = runCatching { Uuid.parse(conversationId) }.getOrNull() ?: return null
        val conversation = runCatching { conversationRepository.getConversationById(uuid) }
            .getOrNull() ?: return null
        return ConversationBrief.compose(conversation.currentMessages.mapNotNull { it.toBriefLine() })
    }
}

/**
 * A message -> a line in the summary.
 *
 * Role caliber: What the App writes into the session (task briefing/report/system notification) counts as "system", and what the user says counts as "user".
 
 */
internal fun UIMessage.toBriefLine(): ConversationBrief.Line? {
    val text = parts.filterIsInstance<UIMessagePart.Text>()
        .joinToString("\n") { it.text }
    if (text.isBlank()) return null
    val briefRole = when {
        speaker.isApp -> ConversationBrief.Role.SYSTEM
        role == MessageRole.USER -> ConversationBrief.Role.USER
        else -> ConversationBrief.Role.MODEL
    }
    return ConversationBrief.Line(briefRole, text)
}
