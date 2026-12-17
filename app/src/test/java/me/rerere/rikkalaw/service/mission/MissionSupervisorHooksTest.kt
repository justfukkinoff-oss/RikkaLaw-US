package me.rerere.rikkalaw.service.mission

import kotlin.uuid.Uuid
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.runBlocking
import me.rerere.rikkalaw.data.agentrun.AgentRunKind
import me.rerere.rikkalaw.data.ai.tools.ConversationSystemAddendum
import me.rerere.rikkalaw.data.mission.FakeMissionDao
import me.rerere.rikkalaw.data.mission.MissionEntity
import me.rerere.rikkalaw.data.mission.MissionExecutionState
import me.rerere.rikkalaw.data.mission.MissionHook
import me.rerere.rikkalaw.data.mission.MissionHookSpec
import me.rerere.rikkalaw.data.mission.MissionHookWhen
import me.rerere.rikkalaw.data.mission.MissionLimits
import me.rerere.rikkalaw.data.mission.MissionRepository
import me.rerere.rikkalaw.data.mission.MissionStatus
import me.rerere.rikkalaw.data.runevent.FakeRunEventDao
import me.rerere.rikkalaw.data.runevent.RunEventEntity
import me.rerere.rikkalaw.data.runevent.RunEventRepository
import me.rerere.rikkalaw.data.runevent.RunEventType
import me.rerere.rikkalaw.runtime.util.JsonInstant
import me.rerere.rikkalaw.service.run.RunHandle
import me.rerere.rikkalaw.service.run.RunRequest
import me.rerere.rikkalaw.service.run.RunResult
import me.rerere.rikkalaw.service.run.RunService
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

private const val CONV = "33333333-3333-3333-3333-333333333333"

/**
 * Batch F - two doors in the supervision: pre-completion inspection (stop done) and end-of-round inspection (stopped and continued), plus post-failure inspection
 * The output goes into the handover prompt.
 *
 * It uses the same set of real warehouse + fake dependency as MissionSupervisorTest; the only difference is that it will actually pass here
 * [MissionHookExecutor], uses a script table to determine the exit code of each command.
 */
class MissionSupervisorHooksTest {

    private class FakeRunService : RunService {
        val submitted = mutableListOf<RunRequest>()

        override suspend fun submit(request: RunRequest): RunHandle {
            submitted += request
            return RunHandle(
                id = "run-${submitted.size}",
                conversationId = request.conversationId ?: Uuid.random(),
                timeoutMs = request.timeoutMs,
                missionId = request.missionId,
            )
        }

        override suspend fun awaitTerminal(handle: RunHandle): RunResult =
            error("not exercised")

        override suspend fun cancel(handle: RunHandle) = Unit

        override suspend fun resume(runId: String): RunResult? = null

        override fun events(handle: RunHandle): Flow<List<RunEventEntity>> = flowOf(emptyList())
    }

    private class Fixture {
        val missionDao = FakeMissionDao()
        val runEvents = RunEventRepository(FakeRunEventDao())
        val missionRepo = MissionRepository(missionDao, runEvents)
        val runService = FakeRunService()
        val notifications = mutableListOf<Pair<String, String>>()
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
        val statuses = mutableMapOf<String, String?>()

        /** Command → Result. All unmatched commands pass (0). */
        val scripts = mutableMapOf<String, HookResult>()

        val launcher = MissionLauncher(
            missionRepository = missionRepo,
            runService = runService,
            runEventRepository = runEvents,
            assistantResolver = { Uuid.random() },
        )

        val supervisor = MissionSupervisor(
            missionRepository = missionRepo,
            launcher = launcher,
            runEventRepository = runEvents,
            runStatusProbe = MissionSupervisor.RunStatusProbe { runId -> statuses[runId] },
            runKindProbe = { AgentRunKind.Mission.wire },
            conversationProbe = object : MissionSupervisor.MissionConversationProbe {
                override suspend fun userSpokeLast(conversationId: String) = false
                override suspend fun lastAssistantText(conversationId: String): String? = "Finished here last time"
            },
            notify = { title, content -> notifications += title to content },
            appScope = scope,
            hookExecutor = MissionHookExecutor(
                shell = MissionHookShell { _, command, _ ->
                    scripts[command] ?: HookResult(exitCode = 0)
                },
            ),
        )

        fun cleanup() {
            scope.cancel()
            MissionSessions.unregister(CONV)
            ConversationSystemAddendum.clear(Uuid.parse(CONV))
        }

        /** Emit a mission_report signal for [runId]. */
        suspend fun signal(runId: String, missionId: String, title: String, payload: String) {
            runEvents.emit(
                type = RunEventType.NOTE,
                title = title,
                payloadJson = payload,
                missionId = missionId,
                conversationId = CONV,
                runId = runId,
            )
        }

        suspend fun finished(runId: String, missionId: String): RunEventEntity {
            runEvents.emit(
                type = RunEventType.RUN_FINISHED,
                title = "finished",
                missionId = missionId,
                runId = runId,
            )
            return MissionEventPicker.pick(runEvents, runId)
        }
    }

    private fun mission(
        id: String = "m1",
        limits: MissionLimits = MissionLimits(),
        workspaceId: String? = "ws1",
        resumeCount: Int = 0,
    ) = MissionEntity(
        id = id,
        title = "write weekly report",
        description = "Summary of this week’s progress",
        status = MissionStatus.ACTIVE.name,
        conversationId = CONV,
        workspaceId = workspaceId,
        limitsJson = JsonInstant.encodeToString(limits),
        resumeCount = resumeCount,
        executionState = MissionExecutionState.RUNNING.name,
        createdAt = 1_000L,
        updatedAt = 1_000L,
    )

    private fun hooksLimits(
        roundEnd: String = "",
        beforeDone: String = "",
        afterFailure: String = "",
        maxCheckFailures: Int = 2,
        action: String = MissionHook.ACTION_BLOCK,
    ) = MissionLimits(
        maxCheckFailures = maxCheckFailures,
        hooks = MissionHookSpec.of(roundEnd, beforeDone, afterFailure, action),
    )

    // ------------------------------------------------------------------ Check before completion

    @Test
    fun `failing before-done check refuses the completion and starts a rework round`() = runBlocking {
        val fx = Fixture()
        try {
            fx.missionDao.upsert(
                mission(limits = hooksLimits(beforeDone = "./verify.sh", maxCheckFailures = 2))
            )
            fx.statuses["r1"] = "succeeded"
            fx.scripts["./verify.sh"] = HookResult(exitCode = 1, stderr = "2 tests failed\nFAILED test_report")
            fx.signal("r1", "m1", "mission_report: done", """{"mission_signal":"done","note":"Done"}""")

            fx.supervisor.handleRunFinished(fx.finished("r1", "m1"))

            val row = fx.missionDao.getById("m1")!!
            assertEquals("Tasks cannot be closed just because the model says done", MissionStatus.ACTIVE.name, row.status)
            assertEquals(1, fx.runService.submitted.size)
            val prompt = fx.runService.submitted.single().prompt
            assertTrue(prompt.contains(""))
            assertTrue(prompt.contains("2 tests failed"))
            assertTrue(prompt.contains("./verify.sh"))
            assertTrue(
                "Failure must stay on the timeline",
                fx.runEvents.observeByMission("m1").first()
                    .any { it.title == "check_failed" },
            )
        } finally {
            fx.cleanup()
        }
    }

    @Test
    fun `passing before-done check lets the mission complete`() = runBlocking {
        val fx = Fixture()
        try {
            fx.missionDao.upsert(mission(limits = hooksLimits(beforeDone = "./verify.sh")))
            fx.statuses["r1"] = "succeeded"
            fx.scripts["./verify.sh"] = HookResult(exitCode = 0, stdout = "all good")
            fx.signal("r1", "m1", "mission_report: done", """{"mission_signal":"done","note":"Done"}""")

            fx.supervisor.handleRunFinished(fx.finished("r1", "m1"))

            assertEquals(MissionStatus.DONE.name, fx.missionDao.getById("m1")!!.status)
            assertTrue(fx.runService.submitted.isEmpty())
        } finally {
            fx.cleanup()
        }
    }

    @Test
    fun `warn hooks never block a completion`() = runBlocking {
        val fx = Fixture()
        try {
            fx.missionDao.upsert(
                mission(
                    limits = hooksLimits(
                        beforeDone = "./verify.sh",
                        action = MissionHook.ACTION_WARN,
                    )
                )
            )
            fx.statuses["r1"] = "succeeded"
            fx.scripts["./verify.sh"] = HookResult(exitCode = 1, stderr = "nope")
            fx.signal("r1", "m1", "mission_report: done", """{"mission_signal":"done","note":"Done"}""")

            fx.supervisor.handleRunFinished(fx.finished("r1", "m1"))

            assertEquals(MissionStatus.DONE.name, fx.missionDao.getById("m1")!!.status)
            assertTrue(fx.runService.submitted.isEmpty())
        } finally {
            fx.cleanup()
        }
    }

    @Test
    fun `one failing check with zero rework budget parks the mission for the user`() = runBlocking {
        val fx = Fixture()
        try {
            fx.missionDao.upsert(
                mission(limits = hooksLimits(beforeDone = "./verify.sh", maxCheckFailures = 0))
            )
            fx.statuses["r1"] = "succeeded"
            fx.scripts["./verify.sh"] = HookResult(exitCode = 2, stderr = "broken")
            fx.signal("r1", "m1", "mission_report: done", """{"mission_signal":"done","note":"Done"}""")

            fx.supervisor.handleRunFinished(fx.finished("r1", "m1"))

            val row = fx.missionDao.getById("m1")!!
            assertEquals(MissionStatus.REVIEW.name, row.status)
            assertEquals(MissionExecutionState.IDLE.name, row.executionState)
            assertTrue(fx.runService.submitted.isEmpty())
            assertTrue(fx.notifications.single().first.contains("To be confirmed"))
        } finally {
            fx.cleanup()
        }
    }

    // ------------------------------------------------------------------ End of Round Inspection

    @Test
    fun `blocking round-end failure stops the mission without spending a resume round`() = runBlocking {
        val fx = Fixture()
        try {
            fx.missionDao.upsert(mission(limits = hooksLimits(roundEnd = "./gate.sh")))
            fx.statuses["r1"] = "succeeded"
            fx.scripts["./gate.sh"] = HookResult(exitCode = 1, stderr = "acceptance 3/4")
            fx.signal("r1", "m1", "launch", "{}")

            fx.supervisor.handleRunFinished(fx.finished("r1", "m1"))

            val row = fx.missionDao.getById("m1")!!
            assertEquals(MissionStatus.BLOCKED.name, row.status)
            assertEquals(MissionExecutionState.BLOCKED.name, row.executionState)
            assertEquals("Being blocked by a check should not consume continuation rounds.", 0, row.resumeCount)
            assertTrue(fx.runService.submitted.isEmpty())
            assertTrue(fx.notifications.single().second.contains("End of round inspection"))
        } finally {
            fx.cleanup()
        }
    }

    @Test
    fun `warn round-end failure still continues and carries the output forward`() = runBlocking {
        val fx = Fixture()
        try {
            fx.missionDao.upsert(
                mission(limits = hooksLimits(roundEnd = "./gate.sh", action = MissionHook.ACTION_WARN))
            )
            fx.statuses["r1"] = "succeeded"
            fx.scripts["./gate.sh"] = HookResult(exitCode = 1, stderr = "lint: 3 warnings")

            fx.supervisor.handleRunFinished(fx.finished("r1", "m1"))

            assertEquals(MissionStatus.ACTIVE.name, fx.missionDao.getById("m1")!!.status)
            val prompt = fx.runService.submitted.single().prompt
            assertTrue(prompt.contains("lint: 3 warnings"))
        } finally {
            fx.cleanup()
        }
    }

    // ------------------------------------------------------------------ Check after failure

    @Test
    fun `after-failure check output is injected into the next handoff`() = runBlocking {
        val fx = Fixture()
        try {
            fx.missionDao.upsert(mission(limits = hooksLimits(afterFailure = "./collect.sh")))
            fx.statuses["r1"] = "failed"
            fx.scripts["./collect.sh"] = HookResult(exitCode = 1, stderr = "ANR in com.tencent.mm")

            fx.supervisor.handleRunFinished(fx.finished("r1", "m1"))

            val prompt = fx.runService.submitted.single().prompt
            assertTrue(prompt.contains("ANR in com.tencent.mm"))
            assertTrue(prompt.contains("Check after failure"))
        } finally {
            fx.cleanup()
        }
    }

    @Test
    fun `hooks are skipped when the mission has no workspace`() = runBlocking {
        val fx = Fixture()
        try {
            fx.missionDao.upsert(
                mission(limits = hooksLimits(beforeDone = "./verify.sh"), workspaceId = null)
            )
            fx.statuses["r1"] = "succeeded"
            fx.scripts["./verify.sh"] = HookResult(exitCode = 9, stderr = "should never run")
            fx.signal("r1", "m1", "mission_report: done", """{"mission_signal":"done","note":"Done"}""")

            fx.supervisor.handleRunFinished(fx.finished("r1", "m1"))

            // The inspection cannot be run ≠ The work is unqualified: completed normally
            assertEquals(MissionStatus.DONE.name, fx.missionDao.getById("m1")!!.status)
        } finally {
            fx.cleanup()
        }
    }
}

/** Remove the RUN_FINISHED line of a certain run from the journal (testing aid). */
private object MissionEventPicker {
    suspend fun pick(repository: RunEventRepository, runId: String): RunEventEntity =
        repository.observeByRun(runId).first()
            .first { it.type == RunEventType.RUN_FINISHED.name }
}
