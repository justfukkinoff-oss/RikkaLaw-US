package me.rerere.rikkalaw.service.mission

import kotlin.uuid.Uuid
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.runBlocking
import me.rerere.rikkalaw.data.mission.AcceptanceCheck
import me.rerere.rikkalaw.data.mission.AcceptanceKind
import me.rerere.rikkalaw.data.mission.FakeMissionDao
import me.rerere.rikkalaw.data.mission.MissionEntity
import me.rerere.rikkalaw.data.mission.MissionExecutionState
import me.rerere.rikkalaw.data.mission.MissionLimits
import me.rerere.rikkalaw.data.mission.MissionRepository
import me.rerere.rikkalaw.data.mission.MissionStatus
import me.rerere.rikkalaw.data.runevent.FakeRunEventDao
import me.rerere.rikkalaw.data.runevent.RunEventEntity
import me.rerere.rikkalaw.data.runevent.RunEventRepository
import me.rerere.rikkalaw.runtime.util.JsonInstant
import me.rerere.rikkalaw.service.run.RunHandle
import me.rerere.rikkalaw.service.run.RunRequest
import me.rerere.rikkalaw.service.run.RunResult
import me.rerere.rikkalaw.service.run.RunService
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

private const val NOW = 1_700_000_000_000L
private const val MINUTE = 60_000L

/**
 * Batch H - The time dimension of starting the entrance: refusing to start at the point, changing the upper limit of a single round according to the task configuration, entering the closing window and adding instructions.
 */
class MissionLauncherTimeTest {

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

        override suspend fun awaitTerminal(handle: RunHandle): RunResult = error("not exercised")
        override suspend fun cancel(handle: RunHandle) = Unit
        override suspend fun resume(runId: String): RunResult? = null
        override fun events(handle: RunHandle): Flow<List<RunEventEntity>> = flowOf(emptyList())
    }

    private class Fixture(nowMs: Long = NOW) {
        val missionDao = FakeMissionDao()
        val runEvents = RunEventRepository(FakeRunEventDao())
        val missionRepo = MissionRepository(missionDao, runEvents)
        val runService = FakeRunService()
        val started = mutableListOf<Pair<String, String>>()
        val launcher = MissionLauncher(
            missionRepository = missionRepo,
            runService = runService,
            runEventRepository = runEvents,
            assistantResolver = { Uuid.random() },
            now = { nowMs },
            onRoundStarted = { missionId, label -> started += missionId to label },
        )
    }

    private fun mission(limits: MissionLimits) = MissionEntity(
        id = "m1",
        title = "Research report",
        description = "write a report",
        status = MissionStatus.ACTIVE.name,
        conversationId = "55555555-5555-5555-5555-555555555555",
        workspaceId = null,
        limitsJson = JsonInstant.encodeToString(limits),
        executionState = MissionExecutionState.IDLE.name,
        createdAt = 1L,
        updatedAt = 1L,
    )

    @Test
    fun `a passed deadline refuses the launch`() = runBlocking {
        val fx = Fixture()
        fx.missionDao.upsert(mission(MissionLimits(deadlineAt = NOW - MINUTE)))

        val outcome = fx.launcher.launch("m1", LaunchSource.Continue(2), continuePrompt = "continue")

        assertFalse(outcome.ok)
        assertTrue(outcome.error.orEmpty().contains("Deadline"))
        assertTrue("It’s not the right time to get up and run", fx.runService.submitted.isEmpty())
        assertTrue("You shouldn’t light up the front desk service either", fx.started.isEmpty())
    }

    @Test
    fun `the per-round limit from the mission config reaches the run request`() = runBlocking {
        val fx = Fixture()
        fx.missionDao.upsert(mission(MissionLimits(roundTimeoutMinutes = 90)))

        val outcome = fx.launcher.launch("m1", LaunchSource.Create)

        assertTrue(outcome.ok)
        assertEquals(90 * MINUTE, fx.runService.submitted.single().timeoutMs)
        assertTrue(fx.started.single().second.contains("start up"))
    }

    @Test
    fun `near the deadline the round is shortened to the remaining time`() = runBlocking {
        val fx = Fixture()
        fx.missionDao.upsert(
            mission(MissionLimits(roundTimeoutMinutes = 90, deadlineAt = NOW + 12 * MINUTE))
        )

        fx.launcher.launch("m1", LaunchSource.Create)

        assertEquals("Cannot exceed deadline", 12 * MINUTE, fx.runService.submitted.single().timeoutMs)
    }

    @Test
    fun `inside the wrap-up window the prompt gains the wrap-up directive`() = runBlocking {
        val fx = Fixture()
        fx.missionDao.upsert(
            mission(
                MissionLimits(
                    deadlineAt = NOW + 3 * MINUTE,
                    wrapUpMinutes = 5,
                )
            )
        )

        fx.launcher.launch("m1", LaunchSource.Create)

        val prompt = fx.runService.submitted.single().prompt
        assertTrue(prompt.contains("closing round"))
        assertTrue(prompt.contains("Do not start new"))
    }

    @Test
    fun `structured acceptance is injected into the prompt`() = runBlocking {
        val fx = Fixture()
        fx.missionDao.upsert(
            mission(
                MissionLimits(
                    acceptanceChecks = listOf(
                        AcceptanceCheck(text = "Test passed", kind = AcceptanceKind.COMMAND, target = "pytest -q")
                    )
                )
            )
        )

        fx.launcher.launch("m1", LaunchSource.Create)

        val prompt = fx.runService.submitted.single().prompt
        assertTrue(prompt.contains("Acceptance conditions"))
        assertTrue(prompt.contains("pytest -q"))
    }
}
