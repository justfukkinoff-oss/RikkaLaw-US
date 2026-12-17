package me.rerere.rikkalaw.service.mission

import kotlinx.coroutines.runBlocking
import me.rerere.rikkalaw.data.mission.AcceptanceCheck
import me.rerere.rikkalaw.data.mission.AcceptanceKind
import me.rerere.rikkalaw.data.mission.MissionEntity
import me.rerere.rikkalaw.data.mission.MissionLimits
import me.rerere.rikkalaw.data.mission.MissionStatus
import me.rerere.rikkalaw.runtime.util.JsonInstant
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Batch H - Acceptance determination: command translation, exit code semantics, infrastructure failure non-blocking, quotation mark escaping.
 *
 * The most common mistake at this level is "converting a fail to a pass" - the task is then closed without deliverables.
 * So each kind has a separate pin.
 */
class MissionAcceptanceVerifierTest {

    private val sent = mutableListOf<String>()

    private fun verifier(scripts: Map<String, HookResult> = emptyMap()) = MissionAcceptanceVerifier(
        shell = MissionHookShell { _, command, _ ->
            sent += command
            scripts[command] ?: HookResult(exitCode = 0)
        }
    )

    private fun mission(
        checks: List<AcceptanceCheck>,
        workspaceId: String? = "ws1",
    ) = MissionEntity(
        id = "m1",
        title = "Delivery report",
        description = "write a report",
        status = MissionStatus.ACTIVE.name,
        conversationId = null,
        workspaceId = workspaceId,
        limitsJson = JsonInstant.encodeToString(MissionLimits(acceptanceChecks = checks)),
        createdAt = 1L,
        updatedAt = 1L,
    )

    @Test
    fun `no checks means no work`() = runBlocking {
        val outcomes = verifier().verify(mission(emptyList()))
        assertTrue(outcomes.isEmpty())
        assertTrue(sent.isEmpty())
    }

    @Test
    fun `missing workspace reports every check as not run instead of failing them`() = runBlocking {
        val outcomes = verifier().verify(
            mission(listOf(AcceptanceCheck(text = "Test passed", kind = AcceptanceKind.COMMAND, target = "pytest")), workspaceId = null)
        )
        assertNull(outcomes.single().passed)
        assertFalse("Infrastructure failure should not render work unqualified", outcomes.single().blocking)
        assertTrue(outcomes.single().detail.contains("no workspace"))
    }

    @Test
    fun `command exit code decides pass and fail`() = runBlocking {
        val ok = verifier().verify(
            mission(listOf(AcceptanceCheck(text = "Test passed", kind = AcceptanceKind.COMMAND, target = "pytest -q")))
        )
        assertTrue(ok.single().passed == true)

        val failed = verifier(mapOf("pytest -q" to HookResult(exitCode = 1, stderr = "3 failed")))
            .verify(mission(listOf(AcceptanceCheck(text = "Test passed", kind = AcceptanceKind.COMMAND, target = "pytest -q"))))
        assertTrue(failed.single().passed == false)
        assertTrue(failed.single().blocking)
        assertTrue(failed.single().detail.contains("3 failed"))
    }

    @Test
    fun `file checks translate into shell tests with quoting`() = runBlocking {
        verifier().verify(
            mission(
                listOf(
                    AcceptanceCheck(text = "There is a summary", kind = AcceptanceKind.FILE_EXISTS, target = "out/summary.md"),
                    AcceptanceCheck(
                        text = "no placeholder",
                        kind = AcceptanceKind.FILE_NOT_CONTAINS,
                        path = "out/summary.md",
                        target = "TODO",
                    ),
                )
            )
        )
        assertEquals("test -e 'out/summary.md'", sent[0])
        assertEquals("! grep -qF -- 'TODO' 'out/summary.md'", sent[1])
    }

    @Test
    fun `single quotes in targets are escaped`() {
        assertEquals("'it'\\''s'", MissionAcceptanceVerifier.shellQuote("it's"))
    }

    @Test
    fun `min bytes compares the reported size`() = runBlocking {
        val check = AcceptanceCheck(
            text = "The report is not empty",
            kind = AcceptanceKind.MIN_BYTES,
            target = "report.md",
            value = 1_000L,
        )
        val pass = verifier(mapOf("wc -c < 'report.md'" to HookResult(exitCode = 0, stdout = "1200\n")))
            .verify(mission(listOf(check)))
        assertTrue(pass.single().passed == true)

        val fail = verifier(mapOf("wc -c < 'report.md'" to HookResult(exitCode = 0, stdout = "12\n")))
            .verify(mission(listOf(check)))
        assertTrue(fail.single().passed == false)
        assertTrue(fail.single().detail.contains("12"))
    }

    @Test
    fun `timeout is a failure with a clear detail`() = runBlocking {
        val outcome = verifier(mapOf("pytest" to HookResult(timedOut = true)))
            .verify(mission(listOf(AcceptanceCheck(text = "test", kind = AcceptanceKind.COMMAND, target = "pytest"))))
            .single()
        assertTrue(outcome.passed == false)
        assertTrue(outcome.detail.contains("time out"))
    }

    @Test
    fun `manual checks are recorded but never block`() = runBlocking {
        val outcome = verifier()
            .verify(mission(listOf(AcceptanceCheck(text = "Natural tone", kind = AcceptanceKind.MANUAL))))
            .single()
        assertNull(outcome.passed)
        assertFalse(outcome.blocking)
    }
}
