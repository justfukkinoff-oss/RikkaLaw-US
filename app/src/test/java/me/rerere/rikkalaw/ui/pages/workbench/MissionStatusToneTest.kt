package me.rerere.rikkalaw.ui.pages.workbench

import me.rerere.rikkalaw.data.mission.MissionStatus
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/**
 * This set of tests focuses on "visual semantics" itself, not pixels:
 *
 * - Each task state gets a **unique** tone - if two states share a tone, "Running" and "Running" will appear
 * There is a conflict of synonyms such as "to be accepted" with the same color. Users can only know the difference by reading the text.
 * - "Stuck" must be the only alarm tone - if there are two red spots on the screen, the red color will lose its meaning.
 * - The acceptance progress must be null when there is no acceptance item, not 0 or NaN, otherwise the card will draw a line
 * A solid progress bar that looks "passed".
 */
class MissionStatusToneTest {

    private val allStatuses = MissionStatus.entries

    @Test
    fun `every status maps to exactly one tone`() {
        // The enumeration itself is full, and what is asserted here is that "there is no omission of the when branch to reuse the same tone."
        val tones = allStatuses.map { statusTone(it) }
        assertEquals(allStatuses.size, tones.toSet().size)
    }

    @Test
    fun `each status keeps its documented tone`() {
        assertEquals(MissionStatusTone.PROGRESS, statusTone(MissionStatus.ACTIVE))
        assertEquals(MissionStatusTone.ATTENTION, statusTone(MissionStatus.BLOCKED))
        assertEquals(MissionStatusTone.REVIEW, statusTone(MissionStatus.REVIEW))
        assertEquals(MissionStatusTone.COMPLETE, statusTone(MissionStatus.DONE))
        assertEquals(MissionStatusTone.MUTED, statusTone(MissionStatus.ARCHIVED))
    }

    @Test
    fun `blocked is the only attention tone`() {
        val attention = allStatuses.filter { statusTone(it) == MissionStatusTone.ATTENTION }
        assertEquals(listOf(MissionStatus.BLOCKED), attention)
    }

    @Test
    fun `running and review never share a tone`() {
        // These two are most likely to be mixed together with the same color: both are "waiting for the next step", but one is running and the other is asking for acceptance.
        val running = statusTone(MissionStatus.ACTIVE)
        val review = statusTone(MissionStatus.REVIEW)
        assertEquals(false, running == review)
    }

    @Test
    fun `progress fraction is null when there is nothing to check`() {
        assertNull(MissionProgress.fraction(done = 0, total = 0))
        assertNull(MissionProgress.fraction(done = 3, total = -1))
    }

    @Test
    fun `progress fraction is clamped into zero one`() {
        assertEquals(0f, MissionProgress.fraction(done = 0, total = 6)!!, 0.0001f)
        assertEquals(0.5f, MissionProgress.fraction(done = 3, total = 6)!!, 0.0001f)
        assertEquals(1f, MissionProgress.fraction(done = 6, total = 6)!!, 0.0001f)
        // After the acceptance item is deleted, a larger subscript may remain in checked, and progress >100% cannot be drawn.
        assertEquals(1f, MissionProgress.fraction(done = 9, total = 6)!!, 0.0001f)
        assertEquals(0f, MissionProgress.fraction(done = -2, total = 6)!!, 0.0001f)
    }
}
