package me.rerere.rikkahub.legal.rag

import org.junit.Assert.*
import org.junit.Test

class CaseMemoryRulesTest {
    @Test fun caseKeysAreCanonicalAndDoNotAliasDifferentDockets() {
        assertEquals("ok-cleveland:cf-2024-123", CaseMemoryRules.matterKey(" OK-Cleveland:CF-2024-123 "))
        assertNotEquals(CaseMemoryRules.matterKey("ok-cleveland:cf-2024-123"), CaseMemoryRules.matterKey("ok-tulsa:cf-2024-123"))
        assertNull(CaseMemoryRules.matterKey("../case"))
        assertNull(CaseMemoryRules.matterKey("  "))
    }

    @Test fun staleWritesCannotClobberWorkingNotes() {
        assertEquals(1, CaseMemoryRules.nextRevision(0, 0))
        assertEquals(3, CaseMemoryRules.nextRevision(2, 2))
        assertNull(CaseMemoryRules.nextRevision(2, 1))
    }

    @Test fun openTasksCanBeSavedWithoutPretendingThatEvidenceHasBeenRead() {
        assertFalse(CaseMemoryRules.requiresSources("next_steps"))
        assertTrue(CaseMemoryRules.sections.minus("next_steps").all(CaseMemoryRules::requiresSources))
    }
}
