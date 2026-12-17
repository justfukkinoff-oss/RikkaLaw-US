package me.rerere.rikkalaw.data.ai.tools

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The core of "all workspaces" is actually only this pure function: how the `workspace` parameter given by the model falls to the specific id.
 *
 * Two rules that are easy to make mistakes: the single workspace assistant should **ignore** this parameter (you cannot report an error just because you write one more model),
 * and the name should be case-insensitive (when the user names the workspace "RikkaLaw", the model is likely to write "rikkalaw").
 */
class WorkspaceTargetsTest {

    private val rikkalaw = WorkspaceTargets.Option(id = "11111111-aaaa", name = "RikkaLaw", root = "rikkalaw")
    private val notes = WorkspaceTargets.Option(id = "22222222-bbbb", name = "notes", root = "notes")

    @Test
    fun `a single-workspace assistant ignores the argument entirely`() {
        val targets = WorkspaceTargets(primaryId = rikkalaw.id, options = emptyList())
        assertFalse(targets.multi)
        assertEquals(rikkalaw.id, targets.resolveOrNull(null))
        // The model should not fail when hallucinating a workspace parameter - a single workspace is just that.
        assertEquals(rikkalaw.id, targets.resolveOrNull("whatever"))
    }

    @Test
    fun `multi mode resolves by name case-insensitively, by id and by root`() {
        val targets = WorkspaceTargets(primaryId = rikkalaw.id, options = listOf(rikkalaw, notes))
        assertTrue(targets.multi)
        assertEquals(notes.id, targets.resolveOrNull("notes"))
        assertEquals(notes.id, targets.resolveOrNull("notes"))
        assertEquals(rikkalaw.id, targets.resolveOrNull("rikkalaw"))
        assertEquals(notes.id, targets.resolveOrNull(notes.id))
    }

    @Test
    fun `omitting the argument falls back to the primary workspace`() {
        val targets = WorkspaceTargets(primaryId = notes.id, options = listOf(rikkalaw, notes))
        assertEquals(notes.id, targets.resolveOrNull(null))
        assertEquals(notes.id, targets.resolveOrNull("   "))
    }

    @Test
    fun `an unknown name resolves to null so the tool can explain instead of guessing`() {
        val targets = WorkspaceTargets(primaryId = rikkalaw.id, options = listOf(rikkalaw, notes))
        assertNull(targets.resolveOrNull("does-not-exist"))
    }

    @Test
    fun `the description lists every option so the model can pick without another call`() {
        val targets = WorkspaceTargets(primaryId = rikkalaw.id, options = listOf(rikkalaw, notes))
        val described = targets.describe()
        assertTrue(described.contains("RikkaLaw"))
        assertTrue(described.contains("notes"))
    }
}
