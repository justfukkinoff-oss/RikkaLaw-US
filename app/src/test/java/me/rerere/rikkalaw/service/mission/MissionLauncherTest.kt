package me.rerere.rikkalaw.service.mission

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeoutOrNull
import me.rerere.rikkalaw.data.agentrun.AgentRunKind
import me.rerere.rikkalaw.data.ai.tools.ConversationSystemAddendum
import me.rerere.rikkalaw.data.mission.FakeMissionDao
import me.rerere.rikkalaw.data.mission.MissionEntity
import me.rerere.rikkalaw.data.mission.MissionExecutionState
import me.rerere.rikkalaw.data.mission.MissionRepository
import me.rerere.rikkalaw.data.mission.MissionStatus
import me.rerere.rikkalaw.data.runevent.FakeRunEventDao
import me.rerere.rikkalaw.data.runevent.RunEventEntity
import me.rerere.rikkalaw.data.runevent.RunEventRepository
import me.rerere.rikkalaw.data.runevent.RunEventType
import me.rerere.rikkalaw.service.run.RunHandle
import me.rerere.rikkalaw.service.run.RunRequest
import me.rerere.rikkalaw.service.run.RunResult
import me.rerere.rikkalaw.service.run.RunService
import me.rerere.rikkalaw.service.run.RunStatus
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.uuid.Uuid

/**
 * JVM unit tests for [MissionLauncher] + [MissionSessions].
 *
 * Fake stack: [FakeMissionDao] + [FakeRunEventDao] back a REAL [MissionRepository]
 * (read-modify-write through the DAO, exactly like production), while [FakeRunService]
 * records every submitted [RunRequest] and the [RunHandle] it returned. No Room, no
 * Android — runs fast on the JVM. The mission directive / addendum assertions read
 * [ConversationSystemAddendum] directly and clean up after themselves.
 */
class MissionLauncherTest {

    // ---------------------------------------------------------------- fixtures

    private class FakeRunService(
        /**
         * When true the handle echoes a FRESH conversation id even when the request asked
         * to reuse one. Probe used by the reuse test: a wrongly-backfilled mission row
         * would be overwritten with that fresh id and the assertion would catch it.
         */
        private val freshHandleConversation: Boolean = false,
    ) : RunService {
        val submitted = mutableListOf<RunRequest>()
        val handles = mutableListOf<RunHandle>()

        /** Batch E — how many times the launcher's background watcher awaited this run. */
        var awaitCalls = 0

        /** How many interactive (approval-aware) watchers the launcher started. */
        var interactiveAwaitCalls = 0

        /**
         * What the mission↔conversation registry held for the requested conversation at the
         * instant generation was dispatched. Proves the launcher registers BEFORE submit: a
         * model request can start as soon as submit dispatches, so a mapping written after
         * submit returns would race the first tool assembly.
         */
        var missionAtSubmit: String? = null

        override suspend fun submit(request: RunRequest): RunHandle {
            missionAtSubmit = request.conversationId
                ?.let { MissionSessions.missionIdFor(it.toString()) }
            submitted += request
            val handle = RunHandle(
                id = "run-${submitted.size}",
                conversationId = if (freshHandleConversation) {
                    Uuid.random()
                } else {
                    request.conversationId ?: Uuid.random()
                },
                timeoutMs = request.timeoutMs,
                missionId = request.missionId,
            )
            handles += handle
            return handle
        }

        override suspend fun awaitTerminal(handle: RunHandle): RunResult {
            awaitCalls++
            return RunResult(RunStatus.COMPLETED, handle.conversationId)
        }

        /** SEMI/MANUAL rounds: the watcher that waits through tool approvals. */
        override suspend fun awaitInteractiveTerminal(handle: RunHandle): RunResult {
            interactiveAwaitCalls++
            return RunResult(RunStatus.COMPLETED, handle.conversationId)
        }

        override suspend fun cancel(handle: RunHandle) = Unit

        override suspend fun resume(runId: String): RunResult? = null

        override fun events(handle: RunHandle): Flow<List<RunEventEntity>> = flowOf(emptyList())
    }

    private class Fixture(
        freshHandleConversation: Boolean = false,
        workflowSource: MissionWorkflowSource? = null,
        scope: CoroutineScope? = null,
    ) {
        val missionDao = FakeMissionDao()
        val runEventDao = FakeRunEventDao()
        val runEvents = RunEventRepository(runEventDao)
        val missionRepo = MissionRepository(missionDao, runEvents)
        val runService = FakeRunService(freshHandleConversation)

        /** What the resolver returns; tests set it to null to exercise the no-assistant path. */
        var assistantResult: Uuid? = Uuid.random()

        val launcher = MissionLauncher(
            missionRepository = missionRepo,
            runService = runService,
            runEventRepository = runEvents,
            assistantResolver = { assistantResult },
            workflowSource = workflowSource,
            appScope = scope,
        )

        suspend fun seed(mission: MissionEntity) = missionDao.upsert(mission)

        /** The launcher's `launch` NOTE events for [missionId]. */
        fun launchNotes(missionId: String): List<RunEventEntity> =
            runEventDao.snapshot().filter {
                it.missionId == missionId &&
                    it.type == RunEventType.NOTE.name &&
                    it.title == "launch"
            }
    }

    private fun mission(
        id: String,
        conversationId: String? = null,
        status: String = MissionStatus.ACTIVE.name,
        approvalMode: String? = null,
        workspaceId: String? = null,
        workflowPath: String? = null,
    ) = MissionEntity(
        id = id,
        title = "write weekly report",
        description = "Summary of this week’s progress",
        status = status,
        conversationId = conversationId,
        approvalMode = approvalMode,
        workspaceId = workspaceId,
        workflowPath = workflowPath,
        createdAt = 1_000L,
        updatedAt = 1_000L,
    )

    // ---------------------------------------------------------------- Batch C: workflow docs

    /** `docs` is keyed by full relative path (`workflows/x.md`). */
    private class FakeWorkflowSource(
        val docs: MutableMap<String, String> = mutableMapOf(),
    ) : MissionWorkflowSource {
        var lastWorkspaceId: String? = null

        override suspend fun list(workspaceId: String): List<String> {
            lastWorkspaceId = workspaceId
            return docs.keys.map { it.substringAfterLast('/') }.sorted()
        }

        override suspend fun read(workspaceId: String, path: String): String? {
            lastWorkspaceId = workspaceId
            return docs[path]
        }
    }

    @Test
    fun `a pinned workflow document is injected into the create prompt`() = runBlocking {
        val docs = FakeWorkflowSource(
            mutableMapOf("workflows/weekly report.md" to "1. Collect data \n2. Write the text \n3. Archive"),
        )
        val fx = Fixture(workflowSource = docs)
        fx.seed(mission(id = "m-wf1", workspaceId = "ws-1", workflowPath = "workflows/weekly report.md"))

        fx.launcher.launch("m-wf1", LaunchSource.Create)

        val prompt = fx.runService.submitted.single().prompt
        assertTrue("the path is named", prompt.contains("workflows/weekly report.md"))
        assertTrue("the body is injected", prompt.contains("1. Collect data"))
        assertTrue("the block is delimited", prompt.contains("--- Process starts ---"))
        assertTrue(
            "conflicts defer to the mission goal",
            prompt.contains("Based on mission objectives"),
        )
        assertEquals("ws-1", docs.lastWorkspaceId)
    }

    @Test
    fun `without a pinned document the prompt lists what is available`() = runBlocking {
        val docs = FakeWorkflowSource(
            mutableMapOf(
                "workflows/daily.md" to "Daily process",
                "workflows/weekly report.md" to "Weekly reporting process",
            ),
        )
        val fx = Fixture(workflowSource = docs)
        fx.seed(mission(id = "m-wf2", workspaceId = "ws-1"))

        fx.launcher.launch("m-wf2", LaunchSource.Create)

        val prompt = fx.runService.submitted.single().prompt
        assertTrue("the chooser block is present", prompt.contains("No process is specified for this task"))
        assertTrue("documents are listed", prompt.contains("- daily.md") && prompt.contains("- weekly report.md"))
        assertTrue("the model is told to pick one", prompt.contains("Best for this task"))
    }

    @Test
    fun `an empty workflow folder adds no workflow section`() = runBlocking {
        val fx = Fixture(workflowSource = FakeWorkflowSource())
        fx.seed(mission(id = "m-wf3", workspaceId = "ws-1"))

        fx.launcher.launch("m-wf3", LaunchSource.Create)

        val prompt = fx.runService.submitted.single().prompt
        assertFalse("nothing to say, so nothing is injected", prompt.contains("[Workflow]"))
    }

    @Test
    fun `a deleted workflow file degrades to a warning instead of failing the launch`() = runBlocking {
        val fx = Fixture(workflowSource = FakeWorkflowSource())
        fx.seed(mission(id = "m-wf4", workspaceId = "ws-1", workflowPath = "workflows/gone.md"))

        val outcome = fx.launcher.launch("m-wf4", LaunchSource.Create)

        assertTrue("the launch still succeeds", outcome.ok)
        val prompt = fx.runService.submitted.single().prompt
        assertTrue("the model is warned", prompt.contains("Unable to read"))
        assertTrue("the goal still drives the round", prompt.contains("Summary of this week’s progress"))
    }

    @Test
    fun `a continuation only carries a one-line workflow reminder`() = runBlocking {
        val docs = FakeWorkflowSource(
            mutableMapOf("workflows/weekly report.md" to "Very long process text"),
        )
        val fx = Fixture(workflowSource = docs)
        fx.seed(
            mission(
                id = "m-wf5",
                conversationId = "33333333-3333-3333-3333-333333333333",
                workspaceId = "ws-1",
                workflowPath = "workflows/weekly report.md",
            )
        )

        fx.launcher.launch("m-wf5", LaunchSource.Continue(1), continuePrompt = "[Task Supervision] Continue")

        val prompt = fx.runService.submitted.single().prompt
        assertTrue("the reminder names the file", prompt.contains("Continue using the workflow for this task"))
        assertTrue(
            "the body is NOT re-injected on every round",
            !prompt.contains("Very long process text"),
        )
        fx.runService.handles.forEach { handle ->
            MissionSessions.unregister(handle.conversationId.toString())
            ConversationSystemAddendum.clear(handle.conversationId)
        }
    }

    // ---------------------------------------------------------------- create

    @Test
    fun `Create without a conversation submits fresh and backfills the mission`() = runBlocking {
        val fx = Fixture()
        fx.seed(mission(id = "m-create"))

        val outcome = fx.launcher.launch("m-create", LaunchSource.Create)
        assertTrue(outcome.ok)
        assertEquals("run-1", outcome.runId)

        val request = fx.runService.submitted.single()
        assertNull("a fresh conversation means no conversationId on the request", request.conversationId)
        assertEquals("m-create", request.missionId)
        assertEquals(AgentRunKind.Mission, request.kind)
        assertEquals("Task: Write a weekly report", request.title)
        assertNull("promptPrefix must not be used by the launcher", request.promptPrefix)
        assertTrue("null approvalMode inherits the default headless posture", request.headless)
        // Batch 4 - The round limit is raised from 30 minutes to 60 minutes by default.
        assertEquals(60L * 60_000L, request.timeoutMs)

        // Create prompt = mission directive + kickoff instruction.
        val expectedDirective = MissionContinueComposer.composeDirective("write weekly report", "Summary of this week’s progress", emptyList())
        assertTrue(request.prompt.startsWith(expectedDirective))
        assertTrue(request.prompt.contains("Start executing this task now"))

        val handle = fx.runService.handles.single()
        val row = fx.missionDao.getById("m-create")!!
        assertEquals("the new conversation is backfilled onto the mission", handle.conversationId.toString(), row.conversationId)
        assertEquals(MissionExecutionState.RUNNING.name, row.executionState)
        assertEquals(handle.id, row.lastRunId)

        // Registered for tool wiring + yield checks, journaled, directive armed.
        assertEquals("m-create", MissionSessions.missionIdFor(handle.conversationId.toString()))
        assertEquals(handle.conversationId.toString(), MissionSessions.conversationIdFor("m-create"))
        val note = fx.launchNotes("m-create").single()
        assertEquals("create", note.detail)
        assertEquals(handle.id, note.runId)
        assertEquals(handle.conversationId.toString(), note.conversationId)
        assertNotNull("system addendum is armed for the fresh conversation", ConversationSystemAddendum.get(handle.conversationId))

        MissionSessions.unregister(handle.conversationId.toString())
        ConversationSystemAddendum.clear(handle.conversationId)
    }

    @Test
    fun `Create with an existing conversation reuses it and keeps the mission binding`() = runBlocking {
        val fx = Fixture()
        val conv = "22222222-2222-2222-2222-222222222222"
        fx.seed(mission(id = "m-reuse", conversationId = conv))

        val outcome = fx.launcher.launch("m-reuse", LaunchSource.Create)
        assertTrue(outcome.ok)

        val request = fx.runService.submitted.single()
        assertEquals("the existing conversation is requested for reuse", Uuid.parse(conv), request.conversationId)
        assertEquals(
            "the mission is registered before submit dispatches generation",
            "m-reuse",
            fx.runService.missionAtSubmit,
        )

        val handle = fx.runService.handles.single()
        val row = fx.missionDao.getById("m-reuse")!!
        assertEquals("a reused conversation is not re-written onto the mission", conv, row.conversationId)
        assertNotNull(
            "directive is armed for the reused conversation before submit",
            ConversationSystemAddendum.get(Uuid.parse(conv)),
        )
        assertEquals("m-reuse", MissionSessions.missionIdFor(handle.conversationId.toString()))

        MissionSessions.unregister(handle.conversationId.toString())
        ConversationSystemAddendum.clear(Uuid.parse(conv))
        ConversationSystemAddendum.clear(handle.conversationId)
    }

    @Test
    fun `a submit that falls back to a fresh conversation rebinds the mission to it`() = runBlocking {
        // The seeded id no longer resolves in production, so submit creates a fresh
        // conversation. The mission must follow the handle, otherwise every later round
        // reports into a conversation that no longer exists.
        val fx = Fixture(freshHandleConversation = true)
        val stale = "22222222-2222-2222-2222-222222222222"
        fx.seed(mission(id = "m-rebind", conversationId = stale))

        val outcome = fx.launcher.launch("m-rebind", LaunchSource.Create)
        assertTrue(outcome.ok)

        val handle = fx.runService.handles.single()
        assertNotEquals(stale, handle.conversationId.toString())
        assertEquals(
            "the mission follows the conversation submit actually used",
            handle.conversationId.toString(),
            fx.missionDao.getById("m-rebind")!!.conversationId,
        )
        assertEquals("m-rebind", MissionSessions.missionIdFor(handle.conversationId.toString()))
        assertNull(
            "the stale conversation is no longer bound to the mission",
            MissionSessions.missionIdFor(stale),
        )

        MissionSessions.unregister(handle.conversationId.toString())
        ConversationSystemAddendum.clear(handle.conversationId)
    }

    @Test
    fun `Create with an unparseable conversation id falls back to a fresh conversation`() = runBlocking {
        val fx = Fixture()
        fx.seed(mission(id = "m-garbage", conversationId = "not-a-uuid"))

        val outcome = fx.launcher.launch("m-garbage", LaunchSource.Create)
        assertTrue(outcome.ok)

        assertNull("an unparseable id is treated as no conversation", fx.runService.submitted.single().conversationId)
        val handle = fx.runService.handles.single()
        assertEquals(
            "the freshly created conversation replaces the garbage id",
            handle.conversationId.toString(),
            fx.missionDao.getById("m-garbage")!!.conversationId,
        )

        MissionSessions.unregister(handle.conversationId.toString())
        ConversationSystemAddendum.clear(handle.conversationId)
    }

    // ---------------------------------------------------------------- continue

    @Test
    fun `Continue reuses the mission conversation and passes the continue prompt through`() = runBlocking {
        val fx = Fixture()
        val conv = "33333333-3333-3333-3333-333333333333"
        fx.seed(mission(id = "m-cont", conversationId = conv))

        val outcome = fx.launcher.launch(
            "m-cont",
            LaunchSource.Continue(round = 2),
            continuePrompt = "Moving on to Round 2: run the test first and wrap up later.",
        )
        assertTrue(outcome.ok)

        val request = fx.runService.submitted.single()
        assertEquals(Uuid.parse(conv), request.conversationId)
        assertEquals("the continue prompt is used verbatim", "Moving on to Round 2: run the test first and wrap up later.", request.prompt)
        assertEquals(
            "a continuation is registered before submit dispatches generation",
            "m-cont",
            fx.runService.missionAtSubmit,
        )

        val note = fx.launchNotes("m-cont").single()
        assertEquals("continue round 2", note.detail)

        val handle = fx.runService.handles.single()
        MissionSessions.unregister(handle.conversationId.toString())
        ConversationSystemAddendum.clear(Uuid.parse(conv))
    }

    @Test
    fun `Continue without a conversation is refused`() = runBlocking {
        val fx = Fixture()
        fx.seed(mission(id = "m-noconv")) // conversationId = null

        val outcome = fx.launcher.launch("m-noconv", LaunchSource.Continue(round = 1), continuePrompt = "go")
        assertFalse(outcome.ok)
        assertNotNull(outcome.error)
        assertNull(outcome.runId)
        assertTrue("nothing may be submitted on a refusal", fx.runService.submitted.isEmpty())
    }

    @Test
    fun `Continue with an unparseable conversation id is refused`() = runBlocking {
        val fx = Fixture()
        fx.seed(mission(id = "m-badconv", conversationId = "not-a-uuid"))

        val outcome = fx.launcher.launch("m-badconv", LaunchSource.Continue(round = 1), continuePrompt = "go")
        assertFalse(outcome.ok)
        assertTrue(fx.runService.submitted.isEmpty())
    }

    @Test
    fun `Continue is refused when the mission is not ACTIVE`() = runBlocking {
        val fx = Fixture()
        val conv = "55555555-5555-5555-5555-555555555555"
        fx.seed(mission(id = "m-done", conversationId = conv, status = MissionStatus.DONE.name))

        val outcome = fx.launcher.launch("m-done", LaunchSource.Continue(round = 1), continuePrompt = "go")
        assertFalse(outcome.ok)
        assertTrue(outcome.error.orEmpty().contains("ACTIVE"))
        assertTrue(fx.runService.submitted.isEmpty())
    }

    // ---------------------------------------------------------------- refusals

    @Test
    fun `launch on a missing mission returns an error`() = runBlocking {
        val fx = Fixture()

        val outcome = fx.launcher.launch("m-missing", LaunchSource.Create)
        assertFalse(outcome.ok)
        assertTrue(outcome.error.orEmpty().contains("m-missing"))
        assertTrue(fx.runService.submitted.isEmpty())
    }

    @Test
    fun `launch is refused when no assistant resolves`() = runBlocking {
        val fx = Fixture()
        fx.assistantResult = null
        fx.seed(mission(id = "m-noassistant"))

        val outcome = fx.launcher.launch("m-noassistant", LaunchSource.Create)
        assertFalse(outcome.ok)
        assertNotNull(outcome.error)
        assertNull(outcome.runId)
        assertTrue(fx.runService.submitted.isEmpty())
    }

    // ---------------------------------------------------------------- approval posture

    @Test
    fun `SEMI and MANUAL approval modes turn headless off while AUTO keeps it on`() = runBlocking {
        val fx = Fixture()
        val conv = "77777777-7777-7777-7777-777777777777"
        fx.seed(mission(id = "m-semi", conversationId = conv, approvalMode = "SEMI"))

        fx.launcher.launch("m-semi", LaunchSource.Continue(round = 1), continuePrompt = "go")
        fx.missionDao.upsert(fx.missionDao.getById("m-semi")!!.copy(approvalMode = "MANUAL"))
        fx.launcher.launch("m-semi", LaunchSource.Continue(round = 2), continuePrompt = "go")
        fx.missionDao.upsert(fx.missionDao.getById("m-semi")!!.copy(approvalMode = "AUTO"))
        fx.launcher.launch("m-semi", LaunchSource.Continue(round = 3), continuePrompt = "go")

        assertFalse(fx.runService.submitted[0].headless)
        assertFalse(fx.runService.submitted[1].headless)
        assertTrue(fx.runService.submitted[2].headless)

        MissionSessions.unregister(conv)
        ConversationSystemAddendum.clear(Uuid.parse(conv))
    }

    // ---------------------------------------------------------------- trigger

    @Test
    fun `Trigger launch on an ACTIVE mission reuses the conversation and names the trigger`() = runBlocking {
        val fx = Fixture()
        val conv = "44444444-4444-4444-4444-444444444444"
        fx.seed(mission(id = "m-trigger", conversationId = conv))

        val outcome = fx.launcher.launch("m-trigger", LaunchSource.Trigger("Wi-Fi connection"))
        assertTrue(outcome.ok)
        assertEquals("run-1", outcome.runId)

        val request = fx.runService.submitted.single()
        assertEquals(AgentRunKind.Mission, request.kind)
        assertEquals("m-trigger", request.missionId)
        assertEquals(
            "the existing execution conversation is reused",
            Uuid.parse(conv),
            request.conversationId,
        )
        assertTrue("the prompt names the trigger", request.prompt.contains("Wi-Fi connection"))
        assertTrue("the prompt carries the trigger preamble", request.prompt.contains("[system]"))

        val handle = fx.runService.handles.single()
        val row = fx.missionDao.getById("m-trigger")!!
        assertEquals("a reused conversation is not rewritten", conv, row.conversationId)
        assertEquals(MissionExecutionState.RUNNING.name, row.executionState)
        assertEquals(handle.id, row.lastRunId)
        assertEquals("trigger: Wi-Fi connection", fx.launchNotes("m-trigger").single().detail)

        MissionSessions.unregister(handle.conversationId.toString())
        ConversationSystemAddendum.clear(Uuid.parse(conv))
    }

    @Test
    fun `Trigger launch on a DONE mission is refused without submitting`() = runBlocking {
        val fx = Fixture()
        val conv = "66666666-6666-6666-6666-666666666666"
        fx.seed(
            mission(
                id = "m-trigger-done",
                conversationId = conv,
                status = MissionStatus.DONE.name,
            )
        )

        val outcome = fx.launcher.launch("m-trigger-done", LaunchSource.Trigger("Schedule 09:00"))
        assertFalse(outcome.ok)
        assertTrue(outcome.error.orEmpty().contains("ACTIVE"))
        assertTrue("a refused trigger must not submit", fx.runService.submitted.isEmpty())
        assertEquals(MissionStatus.DONE.name, fx.missionDao.getById("m-trigger-done")!!.status)
    }

    // ---------------------------------------------------------------- sessions registry

    @Test
    fun `MissionSessions maps both directions, re-points, and clears on unregister`() {
        MissionSessions.register("c-1", "m-1")
        assertEquals("m-1", MissionSessions.missionIdFor("c-1"))
        assertEquals("c-1", MissionSessions.conversationIdFor("m-1"))

        // Re-pointing the same mission to a new conversation drops the stale reverse pointer.
        MissionSessions.register("c-2", "m-1")
        assertNull(MissionSessions.missionIdFor("c-1"))
        assertEquals("c-2", MissionSessions.conversationIdFor("m-1"))

        // Re-pointing the same conversation to a new mission drops the stale forward pointer.
        MissionSessions.register("c-2", "m-2")
        assertNull(MissionSessions.conversationIdFor("m-1"))
        assertEquals("m-2", MissionSessions.missionIdFor("c-2"))

        MissionSessions.unregister("c-2")
        assertNull(MissionSessions.missionIdFor("c-2"))
        assertNull(MissionSessions.conversationIdFor("m-2"))

        // Unregister is a no-op for unknown conversations.
        MissionSessions.unregister("c-unknown")
        assertNull(MissionSessions.missionIdFor("c-unknown"))
    }

    // --------------------------------------------------------------------- Batch E: run watcher

    @Test
    fun `a headless launch drives the run to its terminal so the supervisor is fed`() = runBlocking {
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
        try {
            val fx = Fixture(scope = scope)
            fx.seed(mission(id = "m-watch", conversationId = "c-watch"))

            val outcome = fx.launcher.launch("m-watch", LaunchSource.Create)

            assertTrue(outcome.ok)
            withTimeoutOrNull(2_000) {
                while (fx.runService.awaitCalls == 0) delay(10)
            }
            assertEquals(
                "a headless round must be awaited — RUN_FINISHED is the supervisor's only feed",
                1,
                fx.runService.awaitCalls,
            )
        } finally {
            scope.cancel()
        }
    }

    @Test
    fun `an interactive launch is watched through its approvals`() = runBlocking {
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
        try {
            val fx = Fixture(scope = scope)
            fx.seed(mission(id = "m-manual", conversationId = "c-manual", approvalMode = "MANUAL"))

            val outcome = fx.launcher.launch("m-manual", LaunchSource.Create)

            assertTrue(outcome.ok)
            withTimeoutOrNull(2_000) {
                while (fx.runService.interactiveAwaitCalls == 0) delay(10)
            }
            assertEquals(
                "a SEMI/MANUAL round needs a watcher too: without one nothing settled the ledger, " +
                    "no RUN_FINISHED reached the supervisor, and the mission stayed RUNNING",
                1,
                fx.runService.interactiveAwaitCalls,
            )
            assertEquals(
                "the interactive watcher is a different one — the plain one would settle at the " +
                    "first idle, which is the approval pause",
                0,
                fx.runService.awaitCalls,
            )
        } finally {
            scope.cancel()
        }
    }
}
