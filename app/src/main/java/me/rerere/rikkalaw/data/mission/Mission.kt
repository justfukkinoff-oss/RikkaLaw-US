package me.rerere.rikkalaw.data.mission

import androidx.room.ColumnInfo
import androidx.room.Entity
import androidx.room.Index
import androidx.room.PrimaryKey
import kotlinx.serialization.Serializable
import me.rerere.rikkalaw.runtime.util.JsonInstant

/**
 * Workbench Mission — lifecycle status for a mission row.
 *
 * The state machine allows missions to flow from active work through review to completion
 * (and eventual archival). Terminal states ([DONE], [ARCHIVED]) cannot be left except via
 * the single [DONE] → [ARCHIVED] edge.
 */
enum class MissionStatus(val isTerminal: Boolean) {
    ACTIVE(false),
    BLOCKED(false),
    REVIEW(false),
    DONE(true),
    ARCHIVED(true);

    /**
     * Whether a transition from `this` to [to] is legal under the mission state machine.
     */
    fun canTransitionTo(to: MissionStatus): Boolean = when (this) {
        ACTIVE -> to in setOf(BLOCKED, REVIEW, DONE, ARCHIVED)
        BLOCKED -> to in setOf(ACTIVE, ARCHIVED)
        REVIEW -> to in setOf(ACTIVE, DONE, ARCHIVED)
        DONE -> to == ARCHIVED
        ARCHIVED -> false
    }
}

/**
 * Batch A — execution posture of a mission, stored as the name in [MissionEntity.executionState].
 *
 * Kept separate from [MissionStatus] on purpose: status is the *workflow* state the user
 * manages (active → blocked/review → done), while this tracks what the runtime is doing
 * right now (idle / a run in flight / parked on a tool approval / stopped by the circuit
 * breaker). One mission can be ACTIVE status while its execution state cycles many times.
 */
enum class MissionExecutionState {
    IDLE,
    RUNNING,
    WAITING_APPROVAL,
    BLOCKED,
}

/**
 * A workbench mission — a tracked unit of work with acceptance criteria, lifecycle
 * status, and a timeline of events (see [me.rerere.rikkalaw.data.runevent.RunEventEntity],
 * the unified run-event journal that superseded the day-one `mission_events` table).
 *
 * JSON columns ([acceptanceJson], [acceptanceCheckedJson]) are decoded via the
 * convenience extensions ([acceptanceCriteria], [acceptanceChecked]) using
 * [JsonInstant].
 */
@Entity(
    tableName = "missions",
    indices = [
        Index("status"),
        Index("conversation_id"),
        Index("updated_at"),
    ],
)
data class MissionEntity(
    @PrimaryKey
    @ColumnInfo("id")
    val id: String,
    @ColumnInfo("title")
    val title: String,
    @ColumnInfo("description")
    val description: String = "",
    @ColumnInfo("status")
    val status: String = "ACTIVE",
    @ColumnInfo("acceptance_json")
    val acceptanceJson: String = "[]",
    @ColumnInfo("acceptance_checked_json")
    val acceptanceCheckedJson: String = "[]",
    @ColumnInfo("conversation_id")
    val conversationId: String? = null,
    @ColumnInfo("assistant_id")
    val assistantId: String? = null,
    @ColumnInfo("artifact_count")
    val artifactCount: Int = 0,
    @ColumnInfo("created_at")
    val createdAt: Long,
    @ColumnInfo("updated_at")
    val updatedAt: Long,
    @ColumnInfo("completed_at")
    val completedAt: Long? = null,
    // -------------------------------------------------------------------------------------
    // Batch A (task runtime, v35)—execution & configuration columns
    // -------------------------------------------------------------------------------------
    /** Execution workspace (WorkspaceEntity.id); null = not bound to a workspace. */
    @ColumnInfo("workspace_id")
    val workspaceId: String? = null,
    /** Per-mission approval posture (ApprovalMode name); null = inherit the global setting. */
    @ColumnInfo("approval_mode")
    val approvalMode: String? = null,
    /** Per-mission runtime-limit overrides ([MissionLimits] JSON); null = global defaults. */
    @ColumnInfo("limits_json")
    val limitsJson: String? = null,
    /** Auto-continue rounds already consumed (circuit-breaker counter; reset on user action). */
    @ColumnInfo("resume_count", defaultValue = "0")
    val resumeCount: Int = 0,
    /** Latest execution run id (= agent_runs.id); null before the first launch. */
    @ColumnInfo("last_run_id")
    val lastRunId: String? = null,
    /** Execution posture, stored as [MissionExecutionState]'s name. Default "idle". */
    @ColumnInfo("execution_state", defaultValue = "idle")
    val executionState: String = "idle",
    // -------------------------------------------------------------------------------------
    // Batch B (start mode, v36) — trigger / schedule columns
    // -------------------------------------------------------------------------------------
    /**
     * Start mode: serialized [me.rerere.rikkalaw.workflow.model.TriggerSpec] JSON. `null` means
     * the mission only ever runs when the user presses "start" (the wish-style immediate path).
     * A non-null value makes the mission **recurring**: every fire of the trigger starts a new
     * execution round, and a `mission_report(done)` ends the occurrence rather than the mission.
     */
    @ColumnInfo("trigger_json")
    val triggerJson: String? = null,
    /** Whether the trigger is armed. Paused missions stay ACTIVE but are not scheduled. */
    @ColumnInfo("trigger_enabled", defaultValue = "1")
    val triggerEnabled: Boolean = true,
    /** Minimum gap between two trigger fires, seconds. 0 = no cooldown. */
    @ColumnInfo("cooldown_seconds", defaultValue = "0")
    val cooldownSeconds: Int = 0,
    /** Max fires per local day. `null` = unlimited. */
    @ColumnInfo("max_runs_per_day")
    val maxRunsPerDay: Int? = null,
    /** Wall-clock of the last accepted trigger fire. */
    @ColumnInfo("last_fired_at")
    val lastFiredAt: Long? = null,
    /** Fires already consumed on [firesDay]. */
    @ColumnInfo("fires_today", defaultValue = "0")
    val firesToday: Int = 0,
    /** Local calendar day (`yyyy-MM-dd`) that [firesToday] belongs to. */
    @ColumnInfo("fires_day")
    val firesDay: String? = null,
    /** Next expected fire for time-based triggers (display only; WorkManager owns the real one). */
    @ColumnInfo("next_run_at")
    val nextRunAt: Long? = null,
    // -------------------------------------------------------------------------------------
    // Batch C (workflow, v37) — the .md playbook the mission follows
    // -------------------------------------------------------------------------------------
    /**
     * Path of a workflow document inside the mission's workspace, relative to the FILES
     * area root (e.g. `workflows/weekly-report.md`). `null` means "let the model choose":
     * the launch prompt lists the .md` files and the model picks under the workspace's `workflows/
     * one (or works without one). The path is stored, never the content — editing the .md
     * changes the next round without touching the mission row.
     */
    @ColumnInfo("workflow_path")
    val workflowPath: String? = null,
)

// ---------------------------------------------------------------------------
// Convenience extensions — decode JSON columns via JsonInstant.
// ---------------------------------------------------------------------------

/** Decode the stored status string into a [MissionStatus], defaulting to [MissionStatus.ACTIVE]. */
val MissionEntity.statusEnum: MissionStatus
    get() = MissionStatus.entries.firstOrNull { it.name == status }
        ?: MissionStatus.ACTIVE

/** Decode [MissionEntity.acceptanceJson] into a list of acceptance criteria strings. */
val MissionEntity.acceptanceCriteria: List<String>
    get() = runCatching {
        JsonInstant.decodeFromString<List<String>>(acceptanceJson)
    }.getOrDefault(emptyList())

/** Decode [MissionEntity.acceptanceCheckedJson] into a list of checked criterion indices. */
val MissionEntity.acceptanceChecked: List<Int>
    get() = runCatching {
        JsonInstant.decodeFromString<List<Int>>(acceptanceCheckedJson)
    }.getOrDefault(emptyList())

/**
 * Batch A — per-mission runtime limits with balanced defaults ("balanced values"), overridable per mission
 * via [MissionEntity.limitsJson] and globally via the task settings screen.
 *
 * - [maxResumeRounds]: the auto-continue circuit breaker — how many extra rounds the supervisor
 *   may start after a round ends without a done/blocked signal.
 * - [stallRounds]: consecutive no-progress rounds (no new artifact, no tool result) that stop
 *   the loop even before [maxResumeRounds] is reached.
 * - [tokenBudget]: cumulative token ceiling for the whole mission (checked when the usage
 *   aggregation lands; kept here so the wire format does not change later).
 * - [requireConfirmation]: batch D — when true, a model-declared `done` parks the mission in
 *   [MissionStatus.REVIEW] instead of closing it, so the user confirms the delivery first.
 *   Recurring (trigger-driven) missions ignore it: a done signal only ends the occurrence.
 *   Default false keeps the batch-A/B behaviour for existing rows (JSON decode fills the
 *   default, so no schema migration is involved).
 */
@Serializable
data class MissionLimits(
    // Batch 4 - The default value is "Standard File": 12 rounds of continuation + 3 million tokens. Old 5 rounds / 500,000 in real missions
    // It's only enough for one and a half rounds before it fuses (see MissionBudgetTiers), so the default value is moved up as a whole; the limits_json of the old mission
    // The specific number has been written in. During deserialization, the stored value will overwrite the default and will not be affected.
    val maxResumeRounds: Int = 12,
    val stallRounds: Int = 2,
    val tokenBudget: Long = 3_000_000L,
    val requireConfirmation: Boolean = false,
    /**
     * Batch F - How many consecutive "pre-completion check failed" reworks are required before the task is handed over to the user.
     *
     * `mission_report(done)` is no longer equal to completion: run the check of [MissionHookWhen.BEFORE_DONE] first, and if it fails,
     * Output when rework requires another run. If the same task fails continuously for this number of times, stop (park to REVIEW) to avoid infinite rework.
     * Burn money. 0 means no rework once (if the inspection fails, it will be handed over directly).
     */
    val maxCheckFailures: Int = 2,
    /**
     * Batch F - the check command ([MissionHook]) that comes with the task. Empty list = no checks, behavior consistent with batch E.
     *
     * Storing this JSON column is deliberate: adding fields does not migrate the schema, and the old tasks will be read as empty lists.
     */
    val hooks: List<MissionHook> = emptyList(),
    /**
     * Batch H — Upper wall clock limit per round (one run), in minutes.
     *
     * Previously it was a 30-minute constant in `MissionLauncher`. Long tasks cannot be adjusted according to task type: research type is suitable for short rounds.
     * With more connections, writing code is suitable for running longer in one round. Sandwiched between [MissionTimeBudget.MIN_ROUND_MIN]–[MAX_ROUND_MIN]
     * between; tasks without deadlines use it as the upper limit of a single round, and tasks with deadlines take the smaller value of it and the remaining time.
     */
    val roundTimeoutMinutes: Int = MissionTimeBudget.DEFAULT_ROUND_MIN,
    /**
     * Batch H — task deadline (epoch millis). null = no time limit.
     *
     
     * A round started within [wrapUpMinutes] minutes before the deadline is marked as the "ending round", and the prompt word requires only summary and delivery.
     * No more opening new fronts. This is the half that turns “running 8 hours” from an aspiration to a manageable commitment.
     */
    val deadlineAt: Long? = null,
    /**
     * Batch H — How many minutes before deadline to enter the closing round. 0 means no ending window (hard stop at the point).
     */
    val wrapUpMinutes: Int = MissionTimeBudget.DEFAULT_WRAPUP_MIN,
    /**
     * Batch H — Structured acceptance criteria ([AcceptanceCheck]). Empty list = Inherit string acceptance from batch A (model self-evaluation).
     *
     * In the same limits_json as [hooks], it also does not touch the schema. When there is structured acceptance,
     * `mission_report(done)` Pass the acceptance judgment first: all items pass before going to DONE, otherwise the items that failed will be considered as rework requirements.
     */
    val acceptanceChecks: List<AcceptanceCheck> = emptyList(),
    /**
     * Batch 4 (M102 Feedback ④) - which conversation this task was initiated from; null = created from the workbench / old task.
     *
     * There are two purposes: the summary of the source conversation ([ConversationBrief]) in the first round of the task, and the task start/pending acceptance/
     * Push back an App message to the source conversation when completed/blocked. A null value means **no echo at all** and the behavior is the same as before.
     *
     * **This is an expedient, not a final state**: The formal solution is to add a column to the `missions` table (`source_conversation_id`),
     * But that requires bumping the Room schema (`36.json` + the identity hash of `ImportedDatabaseReconciler` together,
     * One round of CI is only enough for one verification). The cost of stuffing `limits_json` is zero migration - the old task's JSON doesn't have this key,
     * Deserialization automatically takes the default value of null, which is exactly the semantics of "no source". Future True Column Time: Reading Old JSON Value Backfill
     * New column, delete this item from [MissionLimits], no compatibility layer is needed on both reading and writing ends.
     */
    val sourceConversationId: String? = null,
) {
    /** Only keep executable hooks/acceptance items (discard empty commands, out-of-bounds timeouts, empty targets), and go here before writing the library. */
    fun sanitized(): MissionLimits = copy(
        hooks = MissionHookSpec.sanitize(hooks),
        roundTimeoutMinutes = MissionTimeBudget.clampRoundMinutes(roundTimeoutMinutes),
        wrapUpMinutes = MissionTimeBudget.clampWrapUpMinutes(wrapUpMinutes),
        acceptanceChecks = AcceptanceCheckSpec.sanitize(acceptanceChecks),
        // Empty strings are not "a session" and are always downgraded to null - otherwise Echo will parse an empty UUID and fail.
        sourceConversationId = sourceConversationId?.trim()?.takeIf { it.isNotEmpty() },
    )
}

/** Decode [MissionEntity.limitsJson]; null / blank / malformed → balanced defaults. */
val MissionEntity.limits: MissionLimits
    get() = runCatching {
        limitsJson?.takeIf { it.isNotBlank() }
                ?.let { JsonInstant.decodeFromString<MissionLimits>(it) }
    }.getOrNull() ?: MissionLimits()

/** The bound execution workspace id; blank strings are always treated as "no workspace". */
val MissionEntity.workspaceIdOrNull: String?
    get() = workspaceId?.takeIf { it.isNotBlank() }

/** Decode [MissionEntity.executionState] into a [MissionExecutionState], defaulting to [MissionExecutionState.IDLE]. */
val MissionEntity.executionStateEnum: MissionExecutionState
    get() = MissionExecutionState.entries.firstOrNull { it.name == executionState }
        ?: MissionExecutionState.IDLE

/**
 * True while the posture says a round is live (running, or parked on a tool approval).
 * IDLE / BLOCKED mean the runtime has no round to continue — the supervisor must not
 * restart one just because a generation was still winding down.
 */
val MissionExecutionState.isLive: Boolean
    get() = this == MissionExecutionState.RUNNING || this == MissionExecutionState.WAITING_APPROVAL

// ---------------------------------------------------------------------------
// Batch B — start-mode (trigger) helpers
// ---------------------------------------------------------------------------

/**
 * Decode [MissionEntity.triggerJson] into a [TriggerSpec]. `null` for the immediate start mode,
 * for blank/malformed JSON, or for a trigger type this build no longer knows.
 */
val MissionEntity.triggerSpec: me.rerere.rikkalaw.workflow.model.TriggerSpec?
    get() = runCatching {
        triggerJson?.takeIf { it.isNotBlank() }
            ?.let { JsonInstant.decodeFromString<me.rerere.rikkalaw.workflow.model.TriggerSpec>(it) }
    }.getOrNull()

/**
 * True when this mission is driven by a trigger (time / event) and therefore recurs: every fire
 * starts a new round, and a done signal ends the occurrence rather than the whole mission.
 *
 * `Manual` triggers count as non-recurring — a manual-trigger mission is just the immediate mode
 * with an explicit label.
 */
val MissionEntity.isRecurring: Boolean
    get() = triggerSpec.let { it != null && it !is me.rerere.rikkalaw.workflow.model.TriggerSpec.Manual }

/** True when this mission should be registered with the trigger engine right now. */
val MissionEntity.isTriggerArmed: Boolean
    get() = triggerEnabled &&
        statusEnum == MissionStatus.ACTIVE &&
        triggerSpec != null &&
        triggerSpec !is me.rerere.rikkalaw.workflow.model.TriggerSpec.Manual
