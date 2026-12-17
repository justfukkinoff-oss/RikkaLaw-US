package me.rerere.rikkalaw.service.mission

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import me.rerere.rikkalaw.data.mission.MissionTaskState

/**
 * Batch F - Increment of handover prompts: task status block, check failure prompt, system fact summary, and "check failed" rework prompt.
 */
class MissionContinueComposerLongRunTest {

    private fun ctx(
        stateBlock: String? = null,
        checkNote: String? = null,
        roundDigest: String? = null,
        tail: String? = "Ending of last round",
    ) = HandoffContext(
        title = "Organize photo albums",
        goal = "Sort screenshots by application",
        goalsChecked = emptyList(),
        artifacts = listOf("/workspace/out/index.md"),
        lastRunTail = tail,
        round = 3,
        maxRounds = 6,
        stateBlock = stateBlock,
        checkNote = checkNote,
        roundDigest = roundDigest,
    )

    @Test
    fun `state block is injected before the artifact list`() {
        val text = MissionContinueComposer.compose(
            ctx(stateBlock = MissionTaskState.composeBlock("## The 3rd batch of \n archives in progress"))
        )

        assertTrue(text.contains("Archive Batch 3"))
        assertTrue(text.indexOf("Task status") < text.indexOf("Produced list"))
    }

    @Test
    fun `check failure is placed early and capped`() {
        val longFailure = "F".repeat(MissionContinueComposer.MAX_CHECK_CHARS + 500)
        val text = MissionContinueComposer.compose(ctx(checkNote = longFailure))

        val checkIndex = text.indexOf("Check failed")
        assertTrue(checkIndex in 0..text.indexOf("Produced list"))
        assertTrue(text.length < longFailure.length + 1_000)
    }

    @Test
    fun `round digest is labelled as system facts`() {
        val text = MissionContinueComposer.compose(
            ctx(roundDigest = "Status: succeeded; Tool calls: 12 times; New products this round: 2 pieces")
        )

        assertTrue(text.contains("System logging"))
        assertTrue(text.contains("Tool calls: 12 times"))
    }

    @Test
    fun `absent optional sections leave no empty headers`() {
        val text = MissionContinueComposer.compose(ctx())

        assertFalse(text.contains("Task status"))
        assertFalse(text.contains("Check failed"))
        assertFalse(text.contains("System logging"))
    }

    @Test
    fun `directive tells the model to maintain the state file`() {
        val directive = MissionContinueComposer.composeDirective("t", "g", emptyList())
        assertTrue(directive.contains(MissionTaskState.PATH))
    }

    @Test
    fun `check failure prompt carries command, output and the rework budget`() {
        val text = MissionContinueComposer.composeCheckFailure(
            command = "./verify.sh",
            output = "FAILED test_report (2 failed)",
            round = 1,
            maxCheckFailures = 2,
        )

        assertTrue(text.startsWith("[Check failed]"))
        assertTrue(text.contains("./verify.sh"))
        assertTrue(text.contains("FAILED test_report"))
        assertTrue(text.contains("Maximum 2 times"))
        assertTrue(text.contains("mission_report(done)"))
    }

    @Test
    fun `check failure output is truncated from the head`() {
        val output = "x".repeat(5_000) + "\nFINAL FAILURE"
        val text = MissionContinueComposer.composeCheckFailure("./v.sh", output, 1, 1)

        assertTrue(text.contains("FINAL FAILURE"))
        assertTrue("Truncation must leave traces", text.contains("Omit"))
        assertTrue(text.length < output.length)
    }
}
