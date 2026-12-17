package me.rerere.rikkalaw.data.mission

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** Batch F — Injection block and fingerprint of task-state.md. */
class MissionTaskStateTest {

    @Test
    fun `missing state turns into a build-it-first instruction`() {
        val block = MissionTaskState.composeBlock(null)

        assertTrue(block.contains(MissionTaskState.PATH))
        assertTrue(block.contains("not yet"))
        assertTrue(block.contains("Next step"))
    }

    @Test
    fun `present state is injected verbatim`() {
        val content = "## Target \n archive screenshot \n## Completed \n scanning 120 pictures"
        val block = MissionTaskState.composeBlock(content)

        assertTrue(block.contains("Archive screenshots"))
        assertTrue(block.contains("Scan 120 sheets"))
        assertTrue(block.contains("Please update it before ending the round"))
    }

    @Test
    fun `long state is clipped from the head and keeps the tail`() {
        val head = "H".repeat(MissionTaskState.MAX_INJECT_CHARS + 200)
        val tail = "Next step: Complete the screenshots for 2024"
        val content = head + tail

        val block = MissionTaskState.composeBlock(content)

        assertTrue(block.contains(tail))
        assertTrue(block.contains("Omit"))
    }

    @Test
    fun `fingerprint is stable and changes with content`() {
        val a = MissionTaskState.fingerprint("same")
        assertEquals(a, MissionTaskState.fingerprint("same"))
        assertNotEquals(a, MissionTaskState.fingerprint("same!"))
    }

    @Test
    fun `blank and missing share the empty fingerprint`() {
        assertEquals(MissionTaskState.EMPTY_FINGERPRINT, MissionTaskState.fingerprint(null))
        assertEquals(MissionTaskState.EMPTY_FINGERPRINT, MissionTaskState.fingerprint("   \n "))
    }

    @Test
    fun `directive rule names the state file`() {
        assertTrue(MissionTaskState.directiveRule().contains(MissionTaskState.PATH))
    }
}
