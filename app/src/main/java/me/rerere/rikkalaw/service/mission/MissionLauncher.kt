package me.rerere.rikkalaw.service.mission

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch
import me.rerere.ai.ui.MessageOrigin
import me.rerere.rikkalaw.data.agentrun.AgentRunKind
import me.rerere.rikkalaw.data.ai.tools.ConversationSystemAddendum
import me.rerere.rikkalaw.data.mission.AcceptanceCheckSpec
import me.rerere.rikkalaw.data.mission.MissionEntity
import me.rerere.rikkalaw.data.mission.MissionExecutionState
import me.rerere.rikkalaw.data.mission.MissionRepository
import me.rerere.rikkalaw.data.mission.MissionStatus
import me.rerere.rikkalaw.data.mission.MissionSnapshotStore
import me.rerere.rikkalaw.data.mission.MissionTaskState
import me.rerere.rikkalaw.data.mission.MissionTimeBudget
import me.rerere.rikkalaw.data.mission.acceptanceCriteria
import me.rerere.rikkalaw.data.mission.limits
import me.rerere.rikkalaw.data.mission.statusEnum
import me.rerere.rikkalaw.data.mission.workspaceIdOrNull
import me.rerere.rikkalaw.data.runevent.RunEventRepository
import me.rerere.rikkalaw.data.runevent.RunEventType
import me.rerere.rikkalaw.service.run.RunRequest
import me.rerere.rikkalaw.service.run.RunService
import kotlin.uuid.Uuid

/** Kickoff instruction appended to the mission directive on the Create launch (built-in first round). */
private const val CREATE_KICKOFF =
    "Now begin the task: give a brief plan and then start immediately. The output is put into the workspace."

/** Wall-clock fallback for a mission round when the mission carries no usable limit. */
private const val LAUNCH_TIMEOUT_MS: Long = 30L * 60_000L

/** Where a launch originated — the wish-style first run ("Create") or a supervisor continuation. */
sealed interface LaunchSource {

    /** Wish-style first run: When there is no execution session, it is created by RunService (then the mission is written back), and the prompt uses built-in rules + startup instructions. */
    object Create : LaunchSource

    /**
     * Automatically continue the [round] round (1-based). prompt is used by the caller (Supervisor)
     * [MissionContinueComposer.compose] is passed in through `continuePrompt` after assembly.
     */
    data class Continue(val round: Int) : LaunchSource

    /**
     * Batch B — A round of timed/triggered wake-ups. Reuse an existing execution session (create a new one if there is none), prompt is the task code +
     * Trigger instructions. The task must be ACTIVE; [label] is used for timelines and opening instructions (such as "Timed 09:00" and "Wi-Fi Connection").
     */
    data class Trigger(val label: String) : LaunchSource
}

/** Result of [MissionLauncher.launch]; `ok = false` carries a human-readable [error]. */
data class LaunchOutcome(val ok: Boolean, val runId: String? = null, val error: String? = null)

/**
 * Batch A — the single entry point that turns a mission row into an execution run.
 *
 * One [launch] does the whole dance: read + validate the mission → resolve the execution
 * conversation → compose the prompt → resolve the assistant → [RunService.submit] →
 * best-effort bookkeeping (backfill conversation, execution state, session registry,
 * launch journal entry).
 *
 * Create vs Continue:
 * - [LaunchSource.Create]: wish-style first run. With no (or an unparseable) mission
 *   conversation, submit is asked to create a fresh conversation and the handle's id is
 *   backfilled onto the mission; an existing conversation id is reused as-is.
 * - [LaunchSource.Continue]: the supervisor loop re-enters the SAME conversation. Refused
 *   (without submitting) when the mission is not ACTIVE, has no usable conversation, or
 *   the caller did not supply `continuePrompt`.
 *
 * The mission directive ([MissionContinueComposer.composeDirective]) is armed as the
 * conversation's system addendum on every launch so each round's generation sees it
 * without the transcript carrying scaffolding (awaitTerminal clears it at run end; the
 * next launch re-arms it).
 *
 * Bookkeeping is deliberately best-effort — a journal or backfill hiccup must never turn
 * a successfully started run into a launch failure. Fatal problems (mission missing, no
 * assistant) come back as [LaunchOutcome.ok] = false. [launch] never throws.
 */
class MissionLauncher(
    private val missionRepository: MissionRepository,
    private val runService: RunService,
    private val runEventRepository: RunEventRepository,
    /** mission.assistantId (nullable) → the assistant Uuid to run with; fallback logic lives in DI. */
    private val assistantResolver: suspend (String?) -> Uuid?,
    /**
     * Batch C - the read exit of the workflow document (DI connected to WorkspaceRepository); null = do not inject the process.
     * The behavior when testing and old construction points are not passed is exactly the same as batch B.
     */
    private val workflowSource: MissionWorkflowSource? = null,
    /**
     * Batch E - application-level scope, used to drive the termination of this round of run in the background.
     *
     * `RunService.submit` just clicks on the generation task; ledger settlement, headless mark release and
     * `RUN_FINISHED` events all occur in `awaitTerminal`, and `RUN_FINISHED` is MissionSupervisor
     * The only main event source. No one has called it since batch A, so even after the task round is completed, "Complete/Continue/Fuse" will not be triggered.
     * Determination (only the onBoot scan during restart can detect it). Here, background await is added to the headless round; null (test and old construction point)
     * Keep the original behavior.
     */
    private val appScope: CoroutineScope? = null,
    /**
     * Batch F - The reading outlet of the task state file (`task-state.md`), DI connected to WorkspaceRepository; null = not injected
     * State block (test to maintain batch E behavior with old construction points).
     */
    private val stateSource: MissionStateSource? = null,
    /** Batch F — round snapshot. null = no snapshot. */
    private val snapshotStore: MissionSnapshotStore? = null,
    /** Batch F - Resolve workspace id into FILES area directory (source of snapshot copy); null = no snapshot. */
    private val workspaceFiles: MissionWorkspaceFiles? = null,
    /**
     * Batch H — clock injection. The deadline, closing window, and single round timeout all need to be "what time is it now"; the test pins the time point,
     * System clock for production.
     */
    private val now: () -> Long = { System.currentTimeMillis() },
    /**
     * Batch H - Light the mission foreground service at the beginning of the round (DI connected to [MissionForegroundService.start]).
     *
     * Use callbacks instead of directly relying on Service: launcher is a pure logic layer, and JVM testing has no Context.
     * The front desk service cannot be started either. The default empty implementation leaves all old construction point behavior unchanged.
     */
    private val onRoundStarted: (missionId: String, label: String) -> Unit = { _, _ -> },
) {

    /** Launch (or continue) mission [missionId]; see the class KDoc for the full dance. */
    suspend fun launch(
        missionId: String,
        source: LaunchSource,
        continuePrompt: String? = null,
        /**
         * The identity of this round of prompts (App bubble). When null, press [source] Derivation: Create → APP_BRIEF,
         * Trigger → APP_NOTICE, Continue → APP_HANDOFF; the rework round is explicitly passed to APP_REWORK by the supervisor.
         */
        promptOrigin: MessageOrigin? = null,
        /**
         * Batch 4 — Source conversation summary (output of [me.rerere.rikkalaw.data.mission.ConversationBrief]).
         *
         * **Create round only**: That's the only time the mission is "newly born and doesn't know where it comes from". subsequent rounds
         * It is enough to rely on `task-state.md` and execute the session's own transcript. Repeated injection is equivalent to paying one more token per round.
         * It also makes the model think that something new happened in the conversation.
         */
        firstRoundBrief: String? = null,
    ): LaunchOutcome {
        return try {
            val mission = missionRepository.getById(missionId)
                ?: return LaunchOutcome(ok = false, error = "Mission not found: $missionId")

            if (source !is LaunchSource.Create && mission.statusEnum != MissionStatus.ACTIVE) {
                return LaunchOutcome(
                    ok = false,
                    error = "Mission is ${mission.status}, not ACTIVE — launch refused",
                )
            }

            // Resolve the conversation this run targets. An id that fails to parse counts as
            // "no conversation" (Create: fresh one; Continue: refusal — handled below).
            val missionConversation = mission.conversationId
                ?.takeIf { it.isNotBlank() }
                ?.let { raw -> runCatching { Uuid.parse(raw) }.getOrNull() }
            val conversationUuid: Uuid? = when (source) {
                LaunchSource.Create, is LaunchSource.Trigger -> missionConversation
                is LaunchSource.Continue -> missionConversation
                    ?: return LaunchOutcome(
                        ok = false,
                        error = "Mission $missionId has no usable execution conversation; continue refused",
                    )
            }
            val directive = MissionContinueComposer.composeDirective(
                mission.title,
                mission.description,
                mission.acceptanceCriteria,
            )
            // Batch H - time budget: do not start at the end, enter the final round when it is close to the end. The judgment is placed on the launcher rather than the supervisor.
            // Because Trigger (timing/event wake-up) may also bypass the supervision and activate the wheel directly.
            val limits = mission.limits
            val timePlan = MissionTimeBudget.plan(
                limits = limits,
                now = now(),
                defaultTimeoutMs = LAUNCH_TIMEOUT_MS,
            )
            if (timePlan.expired) {
                runCatching {
                    runEventRepository.emit(
                        type = RunEventType.NOTE,
                        title = DEADLINE_TITLE,
                        detail = MissionTimeBudget.expiredReason(limits),
                        missionId = missionId,
                    )
                }
                return LaunchOutcome(
                    ok = false,
                    error = "${MissionTimeBudget.expiredReason(limits)}, new round not started",
                )
            }
            val acceptanceBlock = AcceptanceCheckSpec.composePromptBlock(limits.acceptanceChecks)
            val wrapUpBlock = if (timePlan.wrapUp && timePlan.remainingMs != null) {
                MissionTimeBudget.wrapUpDirective(timePlan.remainingMs)
            } else {
                ""
            }
            // Batch F — Cross-round status: Injected every round. If it cannot be read, it will degenerate into a "build file first" command. Never let a round of tasks be lost because of
            // Failed due to missing status file.
            val stateText = mission.workspaceIdOrNull?.let { workspaceId ->
                runCatching { stateSource?.read(workspaceId) }.getOrNull()
            }
            val stateBlock = stateSource?.let { MissionTaskState.composeBlock(stateText) }.orEmpty()
            val prompt = when (source) {
                LaunchSource.Create -> joinBlocks(
                    directive,
                    acceptanceBlock,
                    missionWorkflowBlock(mission),
                    stateBlock,
                    wrapUpBlock,
                    CREATE_KICKOFF,
                )
                is LaunchSource.Trigger ->
                    joinBlocks(
                        directive,
                        acceptanceBlock,
                        missionWorkflowBlock(mission),
                        stateBlock,
                        wrapUpBlock,
                        "[System] The start mode of this task is triggered (${source.label})." +
                            "Now start executing this round of tasks: give a brief plan first, and then start immediately; call mission_report(done) when completed.",
                    )
                is LaunchSource.Continue -> {
                    val continueText = continuePrompt
                        ?: return LaunchOutcome(
                            ok = false,
                            error = "Continue refused: continuePrompt is required",
                        )
                    joinBlocks(
                        missionWorkflowContinueHint(mission),
                        acceptanceBlock,
                        continueText,
                        stateBlock,
                        wrapUpBlock,
                    )
                }
            }

            val assistantId = assistantResolver(mission.assistantId)
                ?: return LaunchOutcome(
                    ok = false,
                    error = "No assistant available for mission $missionId",
                )

            // Approval posture → headless flag: SEMI / MANUAL keep the human in the loop;
            // AUTO, unset and anything unrecognised run headless (inherit-friendly default).
            val headless = when (mission.approvalMode?.trim()?.uppercase()) {
                "SEMI", "MANUAL" -> false
                else -> true
            }

            // Batch F - The round snapshot must be taken before submit: this round will change the workspace, and the baseline can only be taken before starting.
            // Snapshot failure/skipping will never block the task (recording a journal is enough).
            captureRoundSnapshot(mission)

            // Arm the mission directive and bind the mission↔conversation mapping before submit
            // when the conversation is known, so the generation that submit kicks off is
            // guaranteed to see both. For a fresh conversation the id only exists inside
            // RunService.submit; that path registers the binding itself before dispatching.
            conversationUuid?.let { conv ->
                runCatching { ConversationSystemAddendum.set(conv, directive) }
                runCatching { MissionSessions.register(conv.toString(), missionId) }
            }

            val handle = runService.submit(
                RunRequest(
                    assistantId = assistantId,
                    prompt = prompt,
                    title = "Task: ${mission.title}",
                    kind = AgentRunKind.Mission,
                    missionId = missionId,
                    conversationId = conversationUuid,
                    headless = headless,
                    timeoutMs = timePlan.timeoutMs,
                    // Special prefix for the first round: the abstract is spelled in front of the briefing (RunService is connected with "\n\n"),
                    // There will be no repeated injections in subsequent rounds and continuation runs.
                    promptPrefix = firstRoundBrief
                        ?.takeIf { it.isNotBlank() && source is LaunchSource.Create },
                    promptOrigin = promptOrigin ?: when (source) {
                        LaunchSource.Create -> MessageOrigin.APP_BRIEF
                        is LaunchSource.Trigger -> MessageOrigin.APP_NOTICE
                        is LaunchSource.Continue -> MessageOrigin.APP_HANDOFF
                    },
                )
            )

            // ---- post-submit bookkeeping — best-effort, never fails the launch --------------
            // A fresh conversation only materialises inside submit; arm its directive too
            // (idempotent for the reused-conversation case).
            runCatching { ConversationSystemAddendum.set(handle.conversationId, directive) }
            // Backfill whenever submit did not hand back the conversation we asked for: a
            // mission with no conversation yet, or a stale id that no longer resolves (submit
            // then creates a fresh conversation). Without the second case the mission keeps
            // pointing at the dead conversation, so every later round reports into nothing.
            if (handle.conversationId != conversationUuid) {
                runCatching {
                    missionRepository.updateConversation(missionId, handle.conversationId.toString())
                }
            }
            runCatching {
                missionRepository.updateExecutionState(
                    missionId,
                    MissionExecutionState.RUNNING,
                    lastRunId = handle.id,
                )
            }
            runCatching { MissionSessions.register(handle.conversationId.toString(), missionId) }
            runCatching {
                runEventRepository.emit(
                    type = RunEventType.NOTE,
                    title = "launch",
                    detail = when (source) {
                        LaunchSource.Create -> "create"
                        is LaunchSource.Continue -> "continue round ${source.round}"
                        is LaunchSource.Trigger -> "trigger: ${source.label}"
                    },
                    missionId = missionId,
                    conversationId = handle.conversationId.toString(),
                    runId = handle.id,
                )
            }
            // Batch H - Traces of the final round: It can be seen on the timeline that "this round was forced by the deadline", not the model itself
            // Decided to call it a day. The detail contains the remaining time, so you can figure out whether the ending is too early or too late during review.
            if (timePlan.wrapUp && timePlan.remainingMs != null) {
                runCatching {
                    runEventRepository.emit(
                        type = RunEventType.NOTE,
                        title = WRAP_UP_TITLE,
                        detail = "Finishing wheel · Remaining ${MissionTimeBudget.formatRemaining(timePlan.remainingMs)}",
                        missionId = missionId,
                        conversationId = handle.conversationId.toString(),
                        runId = handle.id,
                    )
                }
            }
            // Batch H - Light up the task foreground service: from here to the end of the task, the process should not be recycled by the manufacturer's power saving policy.
            runCatching {
                val roundLabel = when (source) {
                    LaunchSource.Create -> "start up"
                    is LaunchSource.Continue -> "Round ${source.round}"
                    is LaunchSource.Trigger -> source.label
                }
                onRoundStarted(missionId, "${mission.title} · $roundLabel")
            }
            // Batch F - Record the status fingerprint when this round starts, and the supervisor will use it to determine whether task-state.md has been updated in this round.
            runCatching {
                runEventRepository.emit(
                    type = RunEventType.NOTE,
                    title = STATE_HASH_TITLE,
                    detail = MissionTaskState.fingerprint(stateText),
                    missionId = missionId,
                    conversationId = handle.conversationId.toString(),
                    runId = handle.id,
                )
            }

            // Batch E — A headless round that only settles the ledger, releases the headless tag, and writes when someone awaitTerminal
            // RUN_FINISHED (supervision's only main event source). Interactive (SEMI/MANUAL) rounds may stop at tool approval:
            // The generation task will end at the approval point, but the work has not yet ended - so it is waiting for the "second closing after the approval is completed",
            // instead of the first idle (see ChatServiceRunService.awaitInteractiveTerminal).
            // The previous one had no watcher at all: the ledger was not settled, RUN_FINISHED was not written, and the supervisor never received the end of the round.
            // Task stuck at RUNNING.
            appScope?.launch {
                runCatching {
                    if (headless) {
                        runService.awaitTerminal(handle)
                    } else {
                        runService.awaitInteractiveTerminal(handle)
                    }
                }
            }

            LaunchOutcome(ok = true, runId = handle.id)
        } catch (t: Throwable) {
            LaunchOutcome(
                ok = false,
                error = "launch failed: ${t.message ?: t::class.simpleName ?: "unknown error"}",
            )
        }
    }

    /**
     * Batch C — the workflow section of a fresh round's prompt.
     *
     * - pinned (`missions.workflow_path` set): read the document and inject its body. A
     *   missing/unreadable file degrades to a warning line instead of failing the launch —
     *   a deleted playbook must not block the mission.
     * - chooser (no path): list .md` under `workflows/ and tell the model to pick one.
     * - no source, no workspace, or no documents: inject nothing.
     */
    private suspend fun missionWorkflowBlock(mission: MissionEntity): String {
        val source = workflowSource ?: return ""
        val workspaceId = mission.workspaceId?.takeIf { it.isNotBlank() } ?: return ""

        val pinned = mission.workflowPath?.takeIf { it.isNotBlank() }
        if (pinned != null) {
            val content = runCatching { source.read(workspaceId, pinned) }.getOrNull()
            return if (content.isNullOrBlank()) {
                "[Workflow] The process document $pinned specified by the task cannot be read (may have been deleted); please proceed by yourself according to the task goal."
            } else {
                MissionWorkflowDocs.composePinned(pinned, content)
            }
        }

        val names = runCatching { source.list(workspaceId) }.getOrNull().orEmpty()
            .filter { MissionWorkflowDocs.isWorkflowDoc(MissionWorkflowDocs.pathOf(it)) }
        return MissionWorkflowDocs.composeChooser(names)
    }

    /**
     * Batch C — continuation rounds only carry a one-line reminder: the playbook body is
     * already in the transcript (injected on the first/trigger round), so re-injecting it
     * every round would just burn tokens.
     */
    private fun missionWorkflowContinueHint(mission: MissionEntity): String =
        mission.workflowPath?.takeIf { it.isNotBlank() }
            ?.let { MissionWorkflowDocs.composeContinueHint(it) }
            ?: ""

    /** Joins prompt sections, dropping blanks so no stray double-newlines end up in a prompt. */
    private fun joinBlocks(vararg blocks: String): String =
        blocks.filter { it.isNotBlank() }.joinToString("\n\n")

    /**
     * Batch F — Take a snapshot of the workspace before the start of this round and leave a trace in the journal.
     *
     * Best-effort in the whole process: no workspace, no snapshot storage configured, copy failure - only remember one NOTE,
     * The mission starts as usual. Snapshots are "regret medicine", not a prerequisite.
     */
    private suspend fun captureRoundSnapshot(mission: MissionEntity) {
        val store = snapshotStore ?: return
        val files = workspaceFiles ?: return
        val workspaceId = mission.workspaceIdOrNull ?: return
        val dir = runCatching { files.filesDir(workspaceId) }.getOrNull() ?: return
        when (val result = runCatching { store.capture(dir, mission.id) }.getOrNull()) {
            is MissionSnapshotStore.CaptureResult.Saved -> runCatching {
                runEventRepository.emit(
                    type = RunEventType.NOTE,
                    title = SNAPSHOT_TITLE,
                    detail = "Before the start of round ${result.snapshot.round} · " +
                        "${result.snapshot.fileCount} files · ${result.snapshot.totalBytes / 1024}KB",
                    missionId = mission.id,
                )
            }

            is MissionSnapshotStore.CaptureResult.Skipped -> runCatching {
                runEventRepository.emit(
                    type = RunEventType.NOTE,
                    title = SNAPSHOT_SKIPPED_TITLE,
                    detail = result.reason,
                    missionId = mission.id,
                )
            }

            else -> Unit // Empty: The workspace is still empty and there is nothing to save.
        }
    }

    companion object {
        /** The journal title of the round snapshot (displayed as a record in the timeline of the details page). */
        const val SNAPSHOT_TITLE: String = "snapshot"

        /** The journal title if the snapshot was skipped. */
        const val SNAPSHOT_SKIPPED_TITLE: String = "snapshot_skipped"

        /** The fingerprint of task-state.md at the beginning of this round; the supervisor uses it to compare the status at the end of the round. */
        const val STATE_HASH_TITLE: String = "state_hash"

        /** Batch H — The journal title at the time the deadline was reached and the start was refused. */
        const val DEADLINE_TITLE: String = "deadline"

        /** Batch H — The journal title for the closing round. */
        const val WRAP_UP_TITLE: String = "wrap_up"
    }
}
