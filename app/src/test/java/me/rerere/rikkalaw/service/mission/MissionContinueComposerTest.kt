package me.rerere.rikkalaw.service.mission

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * B1 — [MissionContinueComposer] formatting: section presence, truncation rules
 * (artifacts > 20, tail > 800 chars), empty-list handling and the round line.
 * Pure string building, bare-JVM test.
 */
class MissionContinueComposerTest {

    private fun ctx(
        title: String = "Organize photo albums",
        goal: String = "Categorize the screenshots in the photo album by application",
        goalsChecked: List<String> = listOf("Scan screenshot", "File to folder"),
        artifacts: List<String> = listOf("/workspace/out/index.md"),
        lastRunTail: String? = "120 screenshots were scanned in the last round and archived next.",
        round: Int = 2,
        maxRounds: Int = 6,
    ) = HandoffContext(
        title = title,
        goal = goal,
        goalsChecked = goalsChecked,
        artifacts = artifacts,
        lastRunTail = lastRunTail,
        round = round,
        maxRounds = maxRounds,
    )

    @Test
    fun `the handoff starts with the supervisor marker and carries every section`() {
        val text = MissionContinueComposer.compose(ctx())
        assertTrue(text.startsWith("[Task Supervision]"))
        assertTrue(text.contains("Last round not completed"))
        assertTrue(text.contains("Task: Organize photo album"))
        assertTrue(text.contains("Goal: Categorize the screenshots in the photo album by application"))
        assertTrue(text.contains("Goal breakdown (unfinished items):"))
        assertTrue(text.contains("- Scan screenshots"))
        assertTrue(text.contains("- Archive to folder"))
        assertTrue(text.contains("Produced list:"))
        assertTrue(text.contains("- /workspace/out/index.md"))
        assertTrue(text.contains("End of last round:"))
        assertTrue(text.contains("120 screenshots were scanned in the last round and archived next."))
        assertTrue(text.contains("This is round 2/6."))
        assertTrue(text.contains("Don't redo"))
        assertTrue(text.contains("mission_report(done)"))
        assertTrue(text.contains("mission_report(blocked)"))
    }

    @Test
    fun `no artifacts yet renders an explicit placeholder`() {
        val text = MissionContinueComposer.compose(ctx(artifacts = emptyList()))
        assertTrue(text.contains("List of products produced: (none yet)"))
        assertFalse(text.contains("…wait"))
    }

    @Test
    fun `no goal breakdown omits the section`() {
        val text = MissionContinueComposer.compose(ctx(goalsChecked = emptyList()))
        assertFalse(text.contains("Goal decomposition"))
    }

    @Test
    fun `artifacts past twenty are truncated and the total is announced`() {
        val artifacts = (1..25).map { "/workspace/out/artifact-$it.txt" }
        val text = MissionContinueComposer.compose(ctx(artifacts = artifacts))
        assertEquals(20, Regex("/workspace/out/artifact-").findAll(text).count())
        assertTrue(text.contains("/workspace/out/artifact-20.txt"))
        assertFalse(text.contains("artifact-21"))
        assertTrue(text.contains("…etc. 25 items"))
    }

    @Test
    fun `exactly twenty artifacts are all listed without a marker`() {
        val artifacts = (1..20).map { "/workspace/out/artifact-$it.txt" }
        val text = MissionContinueComposer.compose(ctx(artifacts = artifacts))
        assertFalse(text.contains("…wait"))
        assertEquals(20, Regex("/workspace/out/artifact-").findAll(text).count())
    }

    @Test
    fun `an overlong run tail is capped at eight hundred characters`() {
        val pattern = "0123456789"
        val text = MissionContinueComposer.compose(ctx(lastRunTail = pattern.repeat(90)))
        assertTrue(text.contains(pattern.repeat(80)))
        assertFalse(text.contains(pattern.repeat(81)))
    }

    @Test
    fun `a null run tail omits the section`() {
        val text = MissionContinueComposer.compose(ctx(lastRunTail = null))
        assertFalse(text.contains("end of last round"))
    }

    @Test
    fun `a blank run tail omits the section`() {
        val text = MissionContinueComposer.compose(ctx(lastRunTail = "   "))
        assertFalse(text.contains("end of last round"))
    }

    @Test
    fun `the directive spells out mission mode and the reporting protocol`() {
        val text = MissionContinueComposer.composeDirective(
            title = "Organize photo albums",
            goal = "Categorize the screenshots in the photo album by application",
            goals = listOf("Scan screenshot", "File to folder"),
        )
        assertTrue(text.startsWith("[Mission Mode]"))
        assertTrue(text.contains("You are now in mission mode"))
        assertTrue(text.contains("Task: Organize photo album"))
        assertTrue(text.contains("Goal: Categorize the screenshots in the photo album by application"))
        assertTrue(text.contains("Goal breakdown:"))
        assertTrue(text.contains("- Scan screenshots"))
        assertTrue(text.contains("- Archive to folder"))
        assertTrue(text.contains("workspace"))
        assertTrue(text.contains("mission_report(done)"))
        assertTrue(text.contains("Delivery Summary"))
        assertTrue(text.contains("mission_report(blocked)"))
        assertTrue(text.contains("remind you to continue"))
    }

    @Test
    fun `the directive skips the breakdown when there are no goals`() {
        val text = MissionContinueComposer.composeDirective(
            title = "t",
            goal = "g",
            goals = emptyList(),
        )
        assertFalse(text.contains("Goal decomposition"))
    }

    @Test
    fun `the rework prompt carries the change request and keeps the signal contract`() {
        val text = MissionContinueComposer.composeRework("Charts should be grouped by week")

        assertTrue(text.startsWith("[Return for acceptance]"))
        assertTrue(text.contains("Charts should be grouped by week"))
        assertTrue(text.contains("mission_report(done)"))
        assertFalse(
            "a filled change request must not also print the empty fallback",
            text.contains("Not filled in"),
        )
    }

    @Test
    fun `the rework prompt falls back to a self-check when feedback is blank`() {
        val text = MissionContinueComposer.composeRework("   ")

        assertTrue(text.contains("Not filled in"))
        assertTrue(text.contains("Acceptance criteria"))
    }
}
