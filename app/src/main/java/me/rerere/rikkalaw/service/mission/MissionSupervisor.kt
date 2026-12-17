package me.rerere.rikkalaw.service.mission

import java.util.concurrent.ConcurrentHashMap
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import me.rerere.rikkalaw.data.agentrun.AgentRunKind
import me.rerere.ai.ui.MessageOrigin
import me.rerere.rikkalaw.data.mission.MissionEntity
import me.rerere.rikkalaw.data.mission.MissionExecutionState
import me.rerere.rikkalaw.data.mission.MissionHookSpec
import me.rerere.rikkalaw.data.mission.MissionHookWhen
import me.rerere.rikkalaw.data.mission.MissionRepository
import me.rerere.rikkalaw.data.mission.MissionStatus
import me.rerere.rikkalaw.data.mission.MissionTaskState
import me.rerere.rikkalaw.data.mission.MissionTimeBudget
import me.rerere.rikkalaw.data.mission.AcceptanceOutcome
import me.rerere.rikkalaw.data.mission.executionStateEnum
import me.rerere.rikkalaw.data.mission.isLive
import me.rerere.rikkalaw.data.mission.acceptanceCriteria
import me.rerere.rikkalaw.data.mission.isRecurring
import me.rerere.rikkalaw.data.mission.limits
import me.rerere.rikkalaw.data.mission.statusEnum
import me.rerere.rikkalaw.data.mission.toArtifact
import me.rerere.rikkalaw.data.mission.workspaceIdOrNull
import me.rerere.rikkalaw.data.runevent.RunEventEntity
import me.rerere.rikkalaw.data.runevent.RunEventRepository
import me.rerere.rikkalaw.data.runevent.RunEventType
import me.rerere.rikkalaw.runtime.util.JsonInstant

/** Exact NOTE title the mission_report persistence writes for `done` (see MissionReportTools). */
private const val SIGNAL_DONE_TITLE: String = "mission_report: done"

/** Exact NOTE title the mission_report persistence writes for `blocked` (see MissionReportTools). */
private const val SIGNAL_BLOCKED_TITLE: String = "mission_report: blocked"

/**
 * NOTE title the mission detail page journals when the user presses "stop" (see
 * MissionDetailVM.stopRun). The round still ends as a normal COMPLETED run — without
 * this check the supervisor would happily "continue" what the user just halted.
 */
private const val USER_STOP_TITLE: String = "user_stop"

// ---- Batch F - Check the journal title of the command/status file ----------------------------------------------
/** Check failed before completion (used to count rework times). */
private const val CHECK_FAILED_TITLE: String = "check_failed"

/** The inspection failed due to environmental reasons (not that the work was not up to standard). */
private const val CHECK_SKIPPED_TITLE: String = "check_skipped"

/** Check journal titles that passed before completion (used to truncate "consecutive failures"). */
private const val CHECK_PASSED_TITLE: String = "check_passed"

/** The journal title that failed the end-of-round check. */
private const val ROUND_CHECK_FAILED_TITLE: String = "round_check_failed"

/** Check the failed journal title after failure. */
private const val FAILURE_CHECK_FAILED_TITLE: String = "failure_check_failed"

/** At the end of this round, task-state.md has no changed markers. */
private const val STATE_UNCHANGED_TITLE: String = "state_unchanged"

/** Batch H — Journal title for structured acceptance itemized results. */
private const val ACCEPTANCE_TITLE: String = "acceptance"

/** Batch H — The journal title of the task parked to the user at the deadline. */
private const val DEADLINE_TITLE: String = "deadline"

/** How many recent journal entries [MissionSupervisor.start] subscribes to. */
private const val OBSERVE_RECENT_LIMIT: Int = 200

// AgentRunStatus names — the runStatusProbe returns `status.name`.
private const val RUN_STATUS_QUEUED: String = "queued"
private const val RUN_STATUS_AWAITING_APPROVAL: String = "awaiting_approval"
private const val RUN_STATUS_RUNNING: String = "running"
private const val RUN_STATUS_CANCELLED: String = "cancelled"
private const val RUN_STATUS_SUCCEEDED: String = "succeeded"
private const val RUN_STATUS_FAILED: String = "failed"
private const val RUN_STATUS_PROCESS_LOST: String = "process_lost"

/**
 * Batch A · Mission Runtime (B3) — the mission supervisor.
 *
 * The supervisor is the fallback layer that keeps a mission moving when a round stops
 * before its model declared done/blocked. Two feeds, both funnelling into the same
 * evaluate-and-act core:
 *
 * - [start] subscribes to the recent tail of the run-event journal
 *   ([RunEventRepository.observeRecent]) and reacts to `RUN_FINISHED` events of
 *   mission-bound runs (one evaluation per run id);
 * - [onBoot] scans mission rows once per process for a restart orphan: status `ACTIVE`
 *   with execution posture `RUNNING` whose latest run already reached a terminal state
 *   (the run-finished event may never have been emitted if the process died mid-run).
 *
 * Acting on a finished round means: collect the run's facts (done / blocked signals,
 * whether anything progressed, consecutive stall rounds, user intervention), ask
 * [MissionContinuePolicy] for a verdict, and execute it — complete + notify, block +
 * notify, auto-continue via [MissionLauncher], or yield to the user.
 *
 * Invariants (batch A):
 * - **Never throws.** Every public entry point swallows failures via `runCatching`;
 *   journal, probe and notification hiccups degrade to a no-op.
 * - In-memory state only: [processedRuns] and [stallCounts] reset with the process.
 *   The boot scan is the recovery path and is expected to run once per process — the
 *   dedup set covers replays within a single process, not across restarts.
 * - Notification copy is hardcoded Chinese for batch A — i18n TODO (move to
 *   strings.xml once the notification texts settle).
 * - Token circuit breaker input comes from [tokenProbe], which the DI wires to the usage
 *   ledger (sum of `input_tokens + output_tokens` for the mission's execution
 *   conversation). A probe failure reads as 0 tokens — a metering hiccup must never park
 *   a mission that is otherwise making progress.
 */
class MissionSupervisor(
    private val missionRepository: MissionRepository,
    private val launcher: MissionLauncher,
    private val runEventRepository: RunEventRepository,
    /** runId → Account status name (DI connects to the name of AgentRunRepository.getById(id)?.status); null=unknown. */
    private val runStatusProbe: RunStatusProbe,
    /**
     * runId → ledger kind (DI connects to AgentRunRepository.getById(id)?.kind); null=unknown.
     *
     * Child runs of `mission_dispatch` will be recorded with the missionId of the parent task, but they are not task rounds:
     * The end of the sub-agent cannot trigger the task to continue running, and the sub-agent is canceled and the parent task cannot be stopped in IDLE. Unknown kind Conservative release
     * (Keep batch A behavior when old data/probe fails).
     */
    private val runKindProbe: suspend (runId: String) -> String? = { null },
    /** Session-level probe (DI to ConversationRepository). */
    private val conversationProbe: MissionConversationProbe,
    /** Notification exit (DI to NotificationUtil; logger for JVM testing). */
    private val notify: (title: String, content: String) -> Unit,
    private val appScope: CoroutineScope,
    /**
     * conversationId → tokens spent under it (DI to UsageRecordDao.tokensForConversation).
     * Default 0 keeps every pre-existing construction site (and its tests) compiling while
     * turning the breaker off — exactly the batch-A behaviour.
     */
    private val tokenProbe: suspend (conversationId: String) -> Long = { 0L },
    /**
     * Batch F - Check the command executor (DI to workspace shell). null = do not run the hook, the behavior is consistent with batch E.
     */
    private val hookExecutor: MissionHookExecutor? = null,
    /**
     * Batch F - task status file reading outlet (DI connected to WorkspaceRepository). null = Do not make a judgment on "whether the status has been updated".
     */
    private val stateSource: MissionStateSource? = null,
    /**
     * Batch H — Structured Acceptance Executor (DI to workspace shell). null = No machine judgment is made, the behavior is consistent with batch F.
     */
    private val acceptanceVerifier: MissionAcceptanceVerifier? = null,
    /** Batch H — Clock injection (deadline judgment); test pegged time point. */
    private val now: () -> Long = { System.currentTimeMillis() },
    /**
     * Batch H - Turn off its foreground service registration when the task ends (DI connected to [MissionForegroundService.stop]).
     *
     * Only remove this one: while other tasks are still running, the front desk service must continue to live.
     */
    private val onMissionIdle: (missionId: String) -> Unit = {},
    /**
     * Batch 4 - Exit when the task is settled (REVIEW / DONE / BLOCKED), DI is connected to [MissionConversationEcho]:
     * For tasks initiated from a dialogue, you must reply a sentence to that dialogue. null = no echo (old task/workbench creation).
     */
    private val onSettled: (suspend (mission: MissionEntity, status: MissionStatus, summary: String?) -> Unit)? = null,
) {

    /** run id → ledger status name; null when the run is unknown to the ledger. */
    fun interface RunStatusProbe {
        suspend fun statusOf(runId: String): String?
    }

    /** Conversation-scoped questions the supervisor asks before acting. */
    interface MissionConversationProbe {
        /** Whether the last message of the session came from the user (user present → yield). */
        suspend fun userSpokeLast(conversationId: String): Boolean

        /** The last assistant text of the session (for handover); if not, null. */
        suspend fun lastAssistantText(conversationId: String): String?
    }

    /** Run ids already evaluated by this process (replay guard; empty after a restart). */
    private val processedRuns: MutableSet<String> = ConcurrentHashMap.newKeySet()

    /**
     * mission id → consecutive no-progress rounds. In-memory only: a process restart
     * resets the count (the boot scan grants one fresh round before the breaker can
     * trip again — acceptable for batch A; a persisted counter is a later refinement).
     */
    private val stallCounts = ConcurrentHashMap<String, Int>()

    /** The journal subscription started by [start]; null until it ran. */
    private var observeJob: Job? = null

    /**
     * Subscribe to the journal tail and dispatch `RUN_FINISHED` events to
     * [handleRunFinished]. Idempotent: an active subscription makes further calls
     * no-ops. Runs on [appScope] and never throws — any failure inside the collector
     * (including a broken flow) is swallowed; the next process boot re-scans via
     * [onBoot].
     */
    fun start() {
        if (observeJob?.isActive == true) return
        observeJob = runCatching {
            appScope.launch {
                runCatching {
                    runEventRepository.observeRecent(OBSERVE_RECENT_LIMIT).collect { events ->
                        for (event in events) {
                            runCatching {
                                if (
                                    event.type == RunEventType.RUN_FINISHED.name &&
                                    event.missionId != null &&
                                    event.runId != null
                                ) {
                                    handleRunFinished(event)
                                }
                            }
                        }
                    }
                }
            }
        }.getOrNull()
    }

    /**
     * Core dispatch for one finished mission-round run.
     *
     * Deduplicates by run id (first evaluation wins), loads the mission, and only acts
     * while it is still [MissionStatus.ACTIVE]. A run the user cancelled parks the
     * mission back to [MissionExecutionState.IDLE] and is never resurrected; every other
     * ending falls through to [evaluateAndAct], which decides complete / block / resume
     * / yield. Never throws.
     */
    suspend fun handleRunFinished(event: RunEventEntity) {
        runCatching {
            val missionId = event.missionId ?: return
            val runId = event.runId ?: return
            if (!isMissionRound(runId)) return
            if (!processedRuns.add(runId)) return

            val mission = missionRepository.getById(missionId) ?: return
            // Only the mission's CURRENT round may drive continuation. The journal
            // subscription replays a tail on every process start, so an older round's
            // RUN_FINISHED would otherwise launch a duplicate round while the live one is
            // still running. (A null lastRunId is legacy data — stay lenient.)
            val currentRunId = mission.lastRunId
            if (currentRunId != null && currentRunId != runId) return
            if (mission.statusEnum != MissionStatus.ACTIVE) {
                // The user completed / archived the mission while this round was still in
                // flight. Its end is not a continuation trigger; park the posture so a
                // stale RUNNING cannot strand the runtime (or a later boot).
                parkIfRunning(mission)
                return
            }
            // The mission's posture is the runtime's own answer to "is this round live?".
            // A user stop / a terminal transition parks it IDLE while the generation is
            // still winding down; the round's end must not restart what they just ended.
            if (!mission.executionStateEnum.isLive) return

            val status = runStatusProbe.statusOf(runId)
            if (status == RUN_STATUS_CANCELLED) {
                // The user stopped this run — do not resurrect it.
                missionRepository.updateExecutionState(missionId, MissionExecutionState.IDLE)
                // Just changing the DB is not enough: the one in the front-end service is turned off by missionId. If it is not clear, it will always be in the notification bar.
                markIdle(missionId)
                return
            }
            // Batch E — the round is parked on a user approval, not finished. The generation
            // job may end while the tool waits (the loop breaks), but the work resumes from
            // the same conversation once the approval is decided; auto-continuing here would
            // race a pending tool and duplicate the round.
            if (mission.executionStateEnum == MissionExecutionState.WAITING_APPROVAL) return

            evaluateAndAct(mission, runId, status)
        }
    }

    /** True when [runId] is a mission execution round (unknown kinds stay eligible). */
    private suspend fun isMissionRound(runId: String): Boolean {
        val kind = runCatching { runKindProbe(runId) }.getOrNull() ?: return true
        return kind == AgentRunKind.Mission.wire
    }

    /** Park a mission whose execution posture still claims a live round. */
    private suspend fun parkIfRunning(mission: MissionEntity) {
        if (mission.executionStateEnum.isLive) {
            missionRepository.updateExecutionState(mission.id, MissionExecutionState.IDLE)
            markIdle(mission.id)
        }
    }

    /**
     * Boot-time orphan scan: for every `ACTIVE` mission whose execution posture is
     * `RUNNING`, check the recorded [MissionEntity.lastRunId]. A run that still looks
     * alive (`null` / queued / awaiting_approval / running) is left alone; a cancelled
     * run parks the mission `IDLE`; a terminal run (succeeded / failed / process_lost)
     * is evaluated exactly like a `RUN_FINISHED` event — that is how a mission resumes
     * after the process died before the run-finished event could be written.
     *
     * Runs each mission in its own `runCatching`; never throws. Expected to be called
     * once per process — the in-memory dedup set is empty after a restart.
     */
    suspend fun onBoot() {
        runCatching {
            val missions = missionRepository.observeAll().first()
            for (mission in missions) {
                runCatching { scanOnBoot(mission) }
            }
        }
    }

    private suspend fun scanOnBoot(mission: MissionEntity) {
        if (mission.status != MissionStatus.ACTIVE.name) return
        if (mission.executionStateEnum != MissionExecutionState.RUNNING) return
        val runId = mission.lastRunId ?: return
        if (!isMissionRound(runId)) return

        when (runStatusProbe.statusOf(runId)) {
            null,
            RUN_STATUS_QUEUED,
            RUN_STATUS_AWAITING_APPROVAL,
            RUN_STATUS_RUNNING -> Unit // alive, or managed by the P5 resume machinery
            RUN_STATUS_CANCELLED -> missionRepository.updateExecutionState(
                mission.id,
                MissionExecutionState.IDLE,
            )
            RUN_STATUS_SUCCEEDED,
            RUN_STATUS_FAILED,
            RUN_STATUS_PROCESS_LOST -> if (processedRuns.add(runId)) evaluateAndAct(mission, runId)
            else -> Unit // unknown future status — stay conservative, do nothing
        }
    }

    /**
     * Gather the finished round's facts, ask [MissionContinuePolicy], and act.
     * Everything below is best-effort; failures are swallowed by the caller chain.
     */
    private suspend fun evaluateAndAct(
        mission: MissionEntity,
        runId: String,
        runStatus: String? = null,
    ) {
        runCatching {
            val events = runEventRepository.observeByRun(runId).first()

            val hasDoneSignal = events.any {
                it.type == RunEventType.NOTE.name && it.title == SIGNAL_DONE_TITLE
            }
            val hasBlockedSignal = events.any {
                it.type == RunEventType.NOTE.name && it.title == SIGNAL_BLOCKED_TITLE
            }
            val hasProgress = events.any {
                it.type == RunEventType.ARTIFACT.name || it.type == RunEventType.TOOL_RESULT.name
            }

            // Batch F - Whether the task status file has been touched at the end of this round. Facts that the system can see by itself do not rely on model self-reports.
            noteStateUpdate(mission, events, runId)

            // Batch F - This round ended with failure: first run the "check after failure" collection site, and the output will enter the next round of handover.
            val failureNote = runAfterFailureHook(mission, runId, runStatus)

            // Stall counter: cleared by any progress in the round, bumped otherwise.
            val stallRounds = if (hasProgress) {
                stallCounts.remove(mission.id)
                0
            } else {
                stallCounts.merge(mission.id, 1, Int::plus) ?: 1
            }

            val userIntervened = mission.conversationId
                ?.let { conversationProbe.userSpokeLast(it) }
                ?: false

            // Token breaker input: everything billed under the mission's execution
            // conversation. A null conversation or a failed probe reads as 0 — metering
            // must never be the reason a healthy mission is parked.
            val totalTokens = mission.conversationId
                ?.let { cid -> runCatching { tokenProbe(cid) }.getOrDefault(0L) }
                ?: 0L

            // Batch A — the user pressed "stop" on this mission: the detail page journals a NOTE
            // titled `user_stop`, and the round ends as a normal COMPLETED run, so without
            // this check the supervisor would "continue" what the user just halted. Treat it
            // like Yield: park the posture and leave the mission alone.
            val userStopped = events.any {
                it.type == RunEventType.NOTE.name && it.title == USER_STOP_TITLE
            }
            if (userStopped) {
                missionRepository.updateExecutionState(mission.id, MissionExecutionState.IDLE)
                markIdle(mission.id)
                return@runCatching
            }

            // Batch H - a task with a deadline, where the real constraint is time rather than the number of rounds.
            // The upper limit of the number of rounds (default 12 rounds/60 minutes for batch 4) is still the second lock in front of "running to 8 hours";
            // With the three gates of deadline + closing round + token budget, the number of rounds no longer has to be the second lock.
            val deadlineBounded = mission.limits.deadlineAt != null
            val input = ContinueInput(
                missionStatus = mission.status,
                hasDoneSignal = hasDoneSignal,
                hasBlockedSignal = hasBlockedSignal,
                resumeCount = mission.resumeCount,
                stallRounds = stallRounds,
                maxResumeRounds = if (deadlineBounded) Int.MAX_VALUE else mission.limits.maxResumeRounds,
                stallThreshold = mission.limits.stallRounds,
                // Token breaker: cumulative usage of the execution conversation. Wired
                // through the usage ledger (see tokenProbe); 0 when unavailable.
                totalTokens = totalTokens,
                tokenBudget = mission.limits.tokenBudget,
                userIntervened = userIntervened,
            )

            when (val decision = MissionContinuePolicy.decide(input)) {
                is ContinueDecision.Complete -> complete(mission, events, runId)
                is ContinueDecision.Block -> block(mission, decision.reason)
                is ContinueDecision.Resume -> resume(mission, checkNote = failureNote)
                is ContinueDecision.Yield -> {
                    // Over to the user: This round is over and the posture must fall back to IDLE. Leave it as RUNNING to allow front desk service
                    // Resident and scheduled triggers are always SKIPPED_BUSY, and the rollback snapshot is also blocked by "Task is executing".
                    missionRepository.updateExecutionState(mission.id, MissionExecutionState.IDLE)
                    markIdle(mission.id)
                }
                is ContinueDecision.NoOp -> Unit
            }
        }
    }

    /** Done signal: mission → DONE, notify the delivery summary (payload `note`, or a generic line). */
    private suspend fun complete(
        mission: MissionEntity,
        events: List<RunEventEntity>,
        runId: String? = null,
    ) {
        // Batch F - Pre-completion inspection: The model says done, only "application completed", the inspection order says so.
        if (!beforeDoneGate(mission, runId, events)) return
        val summary = doneNote(events) ?: "Goal achieved"
        // A "clean pass" must be passed through both gates: countCheckFailures counts the check_failed after it.
        // Therefore, this mark must only be written once when it is actually completed (writing it too early will clear the fuse count to zero).
        runCatching {
            runEventRepository.emit(
                type = RunEventType.NOTE,
                title = CHECK_PASSED_TITLE,
                detail = "Passed inspection before completion",
                missionId = mission.id,
                conversationId = mission.conversationId,
                runId = runId,
            )
        }

        // Batch B.5 — the model declared done: record its self-assessment against the goal
        // list. Reported indices are honoured; omitted / empty means "every goal met".
        // Tasks equipped with machine acceptance are subject to machine conclusions: acceptanceGate has just written down the results one by one, and then uses the model
        // Covering the self-reported goals (default = all checked) will invalidate the machine acceptance.
        if (mission.limits.acceptanceChecks.isEmpty()) recordGoalSelfAssessment(mission, events)

        // Batch B — a trigger-driven mission recurs. A done signal ends THIS occurrence, not the
        // mission: park it back to IDLE (resume budget reset) and keep it ACTIVE so the next
        // fire can launch a fresh round. The user archives it when they no longer want it.
        if (mission.isRecurring) {
            missionRepository.updateExecutionState(mission.id, MissionExecutionState.IDLE)
            markIdle(mission.id)
            missionRepository.resetResumeCount(mission.id)
            missionRepository.logEvent(
                missionId = mission.id,
                type = RunEventType.NOTE,
                title = "occurrence_done",
                detail = summary,
            )
            notify("Task completed this round: ${mission.title}", summary)
            return
        }

        // Batch D — completion gate: when the mission opts in (`requireConfirmation`), a done
        // signal parks it in REVIEW and waits for the user to accept the delivery. The
        // supervisor must not touch it again; approving (REVIEW -> DONE) or sending it back
        // (REVIEW -> ACTIVE) is the user's call from the detail page.
        if (mission.limits.requireConfirmation) {
            missionRepository.transition(
                mission.id,
                MissionStatus.REVIEW,
                note = "mission_report(done) · To be confirmed by the user",
            )
            missionRepository.updateExecutionState(mission.id, MissionExecutionState.IDLE)
            missionRepository.logEvent(
                missionId = mission.id,
                type = RunEventType.NOTE,
                title = "awaiting_review",
                detail = summary,
            )
            echoSettled(mission, MissionStatus.REVIEW, summary)
            notify("Task to be confirmed: ${mission.title}", summary)
            markIdle(mission.id)
            return
        }

        missionRepository.transition(mission.id, MissionStatus.DONE, note = "mission_report(done)")
        missionRepository.updateExecutionState(mission.id, MissionExecutionState.IDLE)
        markIdle(mission.id)
        echoSettled(mission, MissionStatus.DONE, summary)
        notify("Mission completed: ${mission.title}", summary)
    }

    /**
     * Time/token gate before rework.
     *
     * The rework is done through `launcher.launch` direct connection, bypassing the two budget checks in [MissionContinuePolicy]——
     * A task that can never pass the acceptance can be continued indefinitely by "rework". When the deadline is exceeded or the token budget is burned out
     * Directly hand over the task to the user, and return false to indicate that this round of rework should not be sent again.
     */
    private suspend fun reworkAllowed(mission: MissionEntity): Boolean {
        if (MissionTimeBudget.plan(mission.limits, now()).expired) {
            parkExpired(mission)
            return false
        }
        val budget = mission.limits.tokenBudget
        if (budget > 0) {
            val used = mission.conversationId
                ?.let { cid -> runCatching { tokenProbe(cid) }.getOrDefault(0L) }
                ?: 0L
            if (used >= budget) {
                val reason = "The token budget has been used up ($used/$budget), and the remaining part has been handed over to you for confirmation."
                runCatching {
                    missionRepository.transition(mission.id, MissionStatus.REVIEW, note = reason)
                    missionRepository.updateExecutionState(mission.id, MissionExecutionState.IDLE)
                }
                markIdle(mission.id)
                echoSettled(mission, MissionStatus.REVIEW, reason)
                notify("Task to be confirmed: ${mission.title}", reason)
                return false
            }
        }
        return true
    }

    /**
     * Echo after the status is settled.
     *
     * Include a layer of runCatching: it is "incidentally polite" to post messages in the conversation, and its failure (the conversation is deleted, the database is busy) must not
     * Let the ending of the mission itself fail.
     */
    private suspend fun echoSettled(mission: MissionEntity, status: MissionStatus, summary: String?) {
        val sink = onSettled ?: return
        runCatching { sink(mission, status, summary) }
    }

    /** Batch H - task ending: extinguish the one belonging to it in the foreground service (does not affect other tasks). */
    private fun markIdle(missionId: String) {
        runCatching { onMissionIdle(missionId) }
    }

    /**
     * Batch B.5 — persist the model's goal self-assessment when a round reports done.
     *
     * The `mission_report` call may carry `goals: [0-based indices]`; absent (or empty)
     * means the model claims every goal. Indices outside the list are dropped, so a
     * hallucinated index cannot corrupt the artifact library's ratio. Missions without a
     * goal list are skipped entirely. Best-effort: a write failure never blocks completion.
     */
    private suspend fun recordGoalSelfAssessment(
        mission: MissionEntity,
        events: List<RunEventEntity>,
    ) {
        runCatching {
            val criteria = mission.acceptanceCriteria
            if (criteria.isEmpty()) return@runCatching
            val reported = doneGoals(events)
            val checked = if (reported.isNullOrEmpty()) {
                criteria.indices.toList()
            } else {
                reported.filter { it in criteria.indices }.distinct().sorted()
            }
            missionRepository.setAcceptanceChecked(mission.id, checked)
        }
    }

    /** The `goals` array of the done payload, or null when the model did not send one. */
    private fun doneGoals(events: List<RunEventEntity>): List<Int>? =
        events.firstOrNull {
            it.type == RunEventType.NOTE.name && it.title == SIGNAL_DONE_TITLE
        }
            ?.payloadJson
            ?.let { raw ->
                runCatching {
                    val array = JsonInstant.parseToJsonElement(raw)
                        .jsonObject["goals"] as? JsonArray
                        ?: return@runCatching null
                    array.mapNotNull { it.jsonPrimitive.intOrNull }
                }.getOrNull()
            }

    /** Blocked signal / circuit breaker: mission → BLOCKED, notify the reason. */
    private suspend fun block(mission: MissionEntity, reason: String) {
        missionRepository.transition(mission.id, MissionStatus.BLOCKED, note = reason)
        missionRepository.updateExecutionState(mission.id, MissionExecutionState.BLOCKED)
        markIdle(mission.id)
        echoSettled(mission, MissionStatus.BLOCKED, reason)
        notify("The task has been stopped: ${mission.title}", reason)
    }

    /**
     * Auto-continue: spend one resume round, compose the handoff prompt (artifact paths
     * so far + the previous round's closing text) and launch the next round in the SAME
     * conversation. A failed launch only notifies — the mission state is left untouched
     * for the user to handle.
     */
    private suspend fun resume(mission: MissionEntity, checkNote: String? = null) {
        // Batch H — Deadline takes precedence over everything else: end-of-round checks and continuation budgets should not be spent beyond the timeout.
        val timePlan = MissionTimeBudget.plan(mission.limits, now())
        if (timePlan.expired) {
            parkExpired(mission)
            return
        }
        // Lot F — End of Run Inspection: Run before continuing. Failure of blocking directly stops the task (this is "a door"),
        // Failure of warn only carries the output forward to the next handover.
        val roundEnd = runRoundEndHook(mission)
        if (roundEnd != null && roundEnd.blocking) {
            block(mission, roundEnd.describe())
            return
        }
        val newCount = missionRepository.bumpResumeCount(mission.id)
        val artifacts = runEventRepository.observeByMission(mission.id).first()
            .mapNotNull { it.toArtifact()?.path }
        val tail = mission.conversationId?.let { conversationProbe.lastAssistantText(it) }
        val warned = roundEnd?.takeIf { it.failed }?.describe()
        val prompt = MissionContinueComposer.compose(
            HandoffContext(
                title = mission.title,
                goal = mission.description,
                goalsChecked = emptyList(),
                artifacts = artifacts,
                lastRunTail = tail,
                round = newCount,
                maxRounds = mission.limits.maxResumeRounds,
                stateBlock = readStateBlock(mission),
                checkNote = listOfNotNull(checkNote, warned).joinToString("\n\n").ifBlank { null },
                roundDigest = roundDigest(mission),
            )
        )
        val outcome = launcher.launch(
            missionId = mission.id,
            source = LaunchSource.Continue(newCount),
            continuePrompt = prompt,
        )
        if (!outcome.ok) {
            missionRepository.updateExecutionState(mission.id, MissionExecutionState.IDLE)
            markIdle(mission.id)
            notify("Task continuation failed: ${mission.title}", outcome.error ?: "unknown")
        }
    }

    /**
     * Batch H — To deadline: Give tasks to users instead of sitting there silently.
     *
     * Deliberately stop at REVIEW instead of DONE: if it is not done, it is not done, so that the user can see "the time is up, what is left",
     * It is up to him to decide whether to renew or accept the current product.
     */
    private suspend fun parkExpired(mission: MissionEntity) {
        val reason = "${MissionTimeBudget.expiredReason(mission.limits)}, has been handed over to you for confirmation"
        runCatching {
            missionRepository.transition(mission.id, MissionStatus.REVIEW, note = reason)
            missionRepository.updateExecutionState(mission.id, MissionExecutionState.IDLE)
        }
        echoSettled(mission, MissionStatus.REVIEW, reason)
        runCatching {
            runEventRepository.emit(
                type = RunEventType.NOTE,
                title = DEADLINE_TITLE,
                detail = reason,
                missionId = mission.id,
            )
        }
        markIdle(mission.id)
        notify("It’s time for the mission: ${mission.title}", reason)
    }

    // ---------------------------------------------------------------------------------------
    // Batch F - Check commands (hooks) and task status
    // ---------------------------------------------------------------------------------------

    /**
     * Lot H — Structured Acceptance Gate.
     *
     * Return true = all passed (or no configuration), you can continue to check the command / drop DONE;
     * false = has been blocked (a rework round has been issued, or the park has been given to the user after the number of failures has been exhausted).
     *
     * Three rules aligned with hooks: let it go if it is not suitable; do not block it if it cannot run (infrastructure failure does not mean that the work is unqualified);
     * The `MANUAL` item only records but does not judge. The only new semantics is that **all machine-checkable items must pass**——
     * Hooks is the "last command", and acceptance is "item-by-item reconciliation". The two have different responsibilities, so they are layered instead of merged.
     */
    private suspend fun acceptanceGate(mission: MissionEntity, runId: String?): Boolean {
        val verifier = acceptanceVerifier ?: return true
        val outcomes = runCatching { verifier.verify(mission, runId) }
            .getOrElse { emptyList<AcceptanceOutcome>() }
        if (outcomes.isEmpty()) return true

        outcomes.forEach { outcome ->
            runCatching {
                runEventRepository.emit(
                    type = RunEventType.NOTE,
                    title = ACCEPTANCE_TITLE,
                    detail = outcome.describe(),
                    missionId = mission.id,
                    conversationId = mission.conversationId,
                    runId = runId,
                )
            }
        }
        // The goals self-reported by the model no longer determine the acceptance check alone: ​​what the machine can judge shall prevail.
        runCatching {
            val passedIndices = outcomes.mapIndexedNotNull { index, outcome ->
                index.takeIf { outcome.passed == true }
            }
            if (passedIndices.isNotEmpty()) missionRepository.setAcceptanceChecked(mission.id, passedIndices)
        }

        val failed = outcomes.filter { it.blocking }
        if (failed.isEmpty()) {
            // **Do not write** check_passed here: followed by beforeDoneGate. If you write "pass" in advance, you will be able to
            // countCheckFailures clears all previous failures when the next door fails - counting to 1 each time,
            // `failures > maxReworks` will never be established, and the rework circuit breaker is useless.
            // The pass mark is only written once after both complete() gates have been passed.
            return true
        }

        // Record it as check_failed, so that the existing set of circuit breakers "number of consecutive failures" will continue to take effect without starting a new set of counts.
        runCatching {
            runEventRepository.emit(
                type = RunEventType.NOTE,
                title = CHECK_FAILED_TITLE,
                detail = failed.joinToString("\n") { it.describe() },
                missionId = mission.id,
                conversationId = mission.conversationId,
                runId = runId,
            )
        }
        val failures = countCheckFailures(mission.id)
        val maxReworks = mission.limits.maxCheckFailures.coerceAtLeast(0)
        if (failures > maxReworks) {
            val reason = "The acceptance failed for ${failures} consecutive times and has been handed over to the user."
            missionRepository.transition(mission.id, MissionStatus.REVIEW, note = reason)
            missionRepository.updateExecutionState(mission.id, MissionExecutionState.IDLE)
            markIdle(mission.id)
            echoSettled(mission, MissionStatus.REVIEW, reason)
            notify("Task to be confirmed: ${mission.title}", "$reason\n\n${failed.joinToString("\n") { it.describe() }}")
            return false
        }

        val prompt = composeAcceptanceRework(failed, failures, maxReworks)
        if (!reworkAllowed(mission)) return false
        // Rework is also a real round: the rounds in resumeCount, maxResumeRounds and handover prompts are not included.
        // Rework will be regarded as free retry, and the world seen by the model will not match the actual budget.
        val reworkRound = missionRepository.bumpResumeCount(mission.id)
        val launch = launcher.launch(
            missionId = mission.id,
            source = LaunchSource.Continue(reworkRound),
            continuePrompt = prompt,
            // Rework round: This is an instruction written into the session by the App due to user rejection/failed acceptance, not something new said by the user.
            promptOrigin = MessageOrigin.APP_REWORK,
        )
        if (!launch.ok) {
            // Rework is not started: the posture is rolled back, otherwise the task is stuck in RUNNING and will never be picked up by the supervisor.
            missionRepository.updateExecutionState(mission.id, MissionExecutionState.IDLE)
            markIdle(mission.id)
            notify("Task rework startup failed: ${mission.title}", launch.error ?: "unknown")
        }
        return false
    }

    /** Reminder for rework after failed acceptance: List the differences item by item and ask to make up for the difference only. */
    private fun composeAcceptanceRework(
        failed: List<AcceptanceOutcome>,
        attempt: Int,
        maxReworks: Int,
    ): String = buildString {
        appendLine("[System] You reported completion, but the acceptance criteria did not pass (rework $attempt/$maxReworks).")
        appendLine("Items that failed:")
        failed.forEach { appendLine("- ${it.describe()}") }
        appendLine()
        appendLine("Requirements: Only make up for the failed parts, do not redo the completed work; update task-state.md after the changes are completed, and then call mission_report(done).")
        appendLine("If these conditions themselves cannot be met (conflicting requirements/unsupported environment), call mission_report(blocked) to explain the reason, and do not retry the same method over and over again.")
    }

    /**
     * Check the door before finishing.
     *
     * Returns true = the drop-in can be completed; false = has been blocked (either a rework round is sent, or the task park is given to the user).
     *Three deliberate rules:
     * - Not qualified for inspection → release directly (old task behavior remains unchanged);
     * - Failure of `warn` → record but allow (the user chooses not to block);
     * - Check **cannot run** (no workspace/shell crashed) → release. Infrastructure failure should not constitute a failure of work.
     */
    private suspend fun beforeDoneGate(
        mission: MissionEntity,
        runId: String?,
        events: List<RunEventEntity>,
    ): Boolean {
        // Batch H - Structured acceptance precedes inspection orders: conditions that can be judged by machines are given priority, and those that cannot be judged are handed over to humans.
        if (!acceptanceGate(mission, runId)) return false
        val executor = hookExecutor ?: return true
        val hook = MissionHookSpec.runnable(mission.limits, MissionHookWhen.BEFORE_DONE).firstOrNull()
            ?: return true
        val outcome = executor.run(
            mission = mission,
            hook = hook,
            round = mission.resumeCount + 1,
            runId = runId,
            status = RUN_STATUS_SUCCEEDED,
        ) ?: return true

        if (outcome.skippedReason != null) {
            // Circumstantial reasons didn’t work ≠ Work was substandard: use a separate title and don’t make it look like a failure.
            journalHook(mission, outcome, runId, CHECK_SKIPPED_TITLE)
            return true
        }
        // Ditto: Unification by markup is written by complete() after both gates have been passed.
        if (!outcome.failed) return true

        journalHook(mission, outcome, runId, CHECK_FAILED_TITLE)
        if (!outcome.blocking) return true

        val failures = countCheckFailures(mission.id)
        val maxReworks = mission.limits.maxCheckFailures.coerceAtLeast(0)
        if (failures > maxReworks) {
            val reason = "The pre-completion check failed ${failures} times in a row and has been handed over to the user."
            missionRepository.transition(mission.id, MissionStatus.REVIEW, note = reason)
            missionRepository.updateExecutionState(mission.id, MissionExecutionState.IDLE)
            markIdle(mission.id)
            echoSettled(mission, MissionStatus.REVIEW, reason)
            notify("Task to be confirmed: ${mission.title}", "$reason\n\n${outcome.describe()}")
            return false
        }

        val prompt = MissionContinueComposer.composeCheckFailure(
            command = hook.command,
            output = outcome.result?.summary().orEmpty(),
            round = failures,
            maxCheckFailures = maxReworks,
        )
        if (!reworkAllowed(mission)) return false
        val reworkRound = missionRepository.bumpResumeCount(mission.id)
        val launch = launcher.launch(
            missionId = mission.id,
            source = LaunchSource.Continue(reworkRound),
            continuePrompt = prompt,
            // Rework round: This is an instruction written into the session by the App due to user rejection/failed acceptance, not something new said by the user.
            promptOrigin = MessageOrigin.APP_REWORK,
        )
        if (!launch.ok) {
            // Rework is not started: the posture is rolled back, otherwise the task is stuck in RUNNING and will never be picked up by the supervisor.
            missionRepository.updateExecutionState(mission.id, MissionExecutionState.IDLE)
            markIdle(mission.id)
            notify("Task rework startup failed: ${mission.title}", launch.error ?: "unknown")
        }
        return false
    }

    /**
     *End of round inspection. Return null = not running (no configuration/no workspace).
     *
     * Note that it is executed in [resume], **before consuming the continuation round**: checking that blocked tasks should not cost another round of budget.
     */
    private suspend fun runRoundEndHook(mission: MissionEntity): MissionHookOutcome? {
        val executor = hookExecutor ?: return null
        val hook = MissionHookSpec.runnable(mission.limits, MissionHookWhen.ROUND_END).firstOrNull()
            ?: return null
        val outcome = executor.run(
            mission = mission,
            hook = hook,
            round = mission.resumeCount + 1,
            runId = mission.lastRunId,
        ) ?: return null
        if (outcome.failed || outcome.skippedReason != null) {
            journalHook(mission, outcome, mission.lastRunId, ROUND_CHECK_FAILED_TITLE)
        }
        return outcome
    }

    /**
     * Post-failure check: When this round of run ends with failure/timeout/process loss, collect the scene and return it to the next round of handover.
     */
    private suspend fun runAfterFailureHook(
        mission: MissionEntity,
        runId: String,
        runStatus: String?,
    ): String? {
        val executor = hookExecutor ?: return null
        if (!isFailureStatus(runStatus)) return null
        val hook = MissionHookSpec.runnable(mission.limits, MissionHookWhen.AFTER_FAILURE).firstOrNull()
            ?: return null
        val outcome = executor.run(
            mission = mission,
            hook = hook,
            round = mission.resumeCount + 1,
            runId = runId,
            status = runStatus,
        ) ?: return null
        if (outcome.failed || outcome.skippedReason != null) {
            journalHook(mission, outcome, runId, FAILURE_CHECK_FAILED_TITLE)
        }
        return outcome.takeIf { it.failed }?.describe()
    }

    /**
     * The number of failed checks before "continuous" completion: counting from the last pass, counting subsequent failures.
     *
     * Do not count the historical sum - a task that ran for ten rounds and passed once should not use up the rework quota just because of the cumulative number of failures.
     */
    private suspend fun countCheckFailures(missionId: String): Int = runCatching {
        val notes = runEventRepository.observeByMission(missionId).first()
            .filter { it.type == RunEventType.NOTE.name }
        val lastPassed = notes.indexOfLast { it.title == CHECK_PASSED_TITLE }
        notes.drop(lastPassed + 1).count { it.title == CHECK_FAILED_TITLE }
    }.getOrDefault(0)

    private suspend fun journalHook(
        mission: MissionEntity,
        outcome: MissionHookOutcome,
        runId: String?,
        title: String,
    ) {
        runCatching {
            runEventRepository.emit(
                type = RunEventType.NOTE,
                title = title,
                detail = outcome.describe(),
                missionId = mission.id,
                conversationId = mission.conversationId,
                runId = runId,
            )
        }
    }

    /**
     * Is task-state.md updated at the end of this round: compare with the fingerprint written at the start of the run.
     *
     * Only record, not change the judgment: The fact that the status is not updated does not mean that there is no work (some rounds are just checking calculations), but it should be seen if it is like this for several consecutive rounds.
     */
    private suspend fun noteStateUpdate(
        mission: MissionEntity,
        events: List<RunEventEntity>,
        runId: String,
    ) {
        val source = stateSource ?: return
        val workspaceId = mission.workspaceIdOrNull ?: return
        val before = events.firstOrNull {
            it.type == RunEventType.NOTE.name && it.title == MissionLauncher.STATE_HASH_TITLE
        }?.detail ?: return
        val after = runCatching { MissionTaskState.fingerprint(source.read(workspaceId)) }.getOrNull() ?: return
        if (after != before) return
        runCatching {
            runEventRepository.emit(
                type = RunEventType.NOTE,
                title = STATE_UNCHANGED_TITLE,
                detail = "${MissionTaskState.PATH} has no change at the end of this round",
                missionId = mission.id,
                conversationId = mission.conversationId,
                runId = runId,
            )
        }
    }

    /** The task status block to be injected in the next round; no allocation / no workspace → null. */
    private suspend fun readStateBlock(mission: MissionEntity): String? {
        val source = stateSource ?: return null
        val workspaceId = mission.workspaceIdOrNull ?: return null
        val text = runCatching { source.read(workspaceId) }.getOrNull()
        return MissionTaskState.composeBlock(text)
    }

    /**
     * Current round facts on the system side: run status, number of tool calls, number of new products.
     *
     * The point of existence is to give the model a progress snapshot that is not written by itself - the readme will beautify it, the count will not.
     */
    private suspend fun roundDigest(mission: MissionEntity): String? = runCatching {
        val runId = mission.lastRunId
        if (runId == null) {
            null
        } else {
            val events = runEventRepository.observeByRun(runId).first()
            val tools = events.count { it.type == RunEventType.TOOL_RESULT.name }
            val artifacts = events.count { it.type == RunEventType.ARTIFACT.name }
            val status = events.firstOrNull { it.type == RunEventType.RUN_FINISHED.name }?.detail
            // Batch I - Failure attribution: Bring "which type of failure and how many times" into the handover, so that there is a basis for changing strategies in the next round.
            val failures = events
                .filter { it.type == RunEventType.TOOL_RESULT.name }
                .mapNotNull { event -> event.payloadJson?.let(::failureKindOf) }
            val failureText = me.rerere.rikkalaw.runtime.tools.ToolFailureClassifier
                .summarize(failures)
                .takeIf { it.isNotBlank() }
                ?.let { ";Tool failed: $it" }
                .orEmpty()
            "Status: ${status ?: "unknown"}; Tool calls: $tools times; New products in this round: $artifacts pieces $failureText"
        }
    }.getOrNull()

    /** Get the failure classification from the payload of TOOL_RESULT; return null if it is not a failure or the field is missing. */
    private fun failureKindOf(payloadJson: String): me.rerere.rikkalaw.runtime.tools.ToolFailureKind? =
        runCatching {
            val raw = JsonInstant.parseToJsonElement(payloadJson).jsonObject["failureKind"]
                ?.jsonPrimitive
                ?.contentOrNull
                ?: return null
            me.rerere.rikkalaw.runtime.tools.ToolFailureKind.entries
                .firstOrNull { it.name.equals(raw, ignoreCase = true) }
        }.getOrNull()

    /** Does the ledger status name indicate "this round was not completed normally". */
    private fun isFailureStatus(status: String?): Boolean {
        val normalized = status ?: return false
        return normalized !in setOf(
            RUN_STATUS_SUCCEEDED,
            RUN_STATUS_RUNNING,
            RUN_STATUS_QUEUED,
            RUN_STATUS_AWAITING_APPROVAL,
            RUN_STATUS_CANCELLED,
        )
    }

    /** The `note` field of the latest `mission_report: done` payload, when parseable. */
    private fun doneNote(events: List<RunEventEntity>): String? =
        events.firstOrNull {
            it.type == RunEventType.NOTE.name && it.title == SIGNAL_DONE_TITLE
        }
            ?.payloadJson
            ?.let { raw ->
                runCatching {
                    JsonInstant.parseToJsonElement(raw)
                        .jsonObject["note"]
                        ?.jsonPrimitive
                        ?.contentOrNull
                }.getOrNull()
            }
            ?.takeIf { it.isNotBlank() }
}
