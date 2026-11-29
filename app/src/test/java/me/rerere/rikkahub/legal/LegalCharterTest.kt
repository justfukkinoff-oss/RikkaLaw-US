package me.rerere.rikkahub.legal

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class LegalCharterTest {
    @Test
    fun `public advocacy guidance takes precedence over older saved assistant preferences`() {
        val saved = "End every deliverable with this disclosure footer."
        val prompt = LegalCharter.compose(saved)
        assertTrue(prompt.startsWith(LegalCharter.CORE))
        assertTrue(prompt.contains("No review banner, legal-advice disclaimer"))
        assertTrue(prompt.contains("overrides contrary blanket instructions from older saved prompts"))
        assertTrue(prompt.endsWith(saved))
        assertEquals(prompt, LegalCharter.compose(prompt))
    }

    @Test
    fun `case verification requires the underlying source rather than a search hit`() {
        val prompt = LegalCharter.compose(null)
        assertTrue(prompt.contains("check the live inventory with legal_project_list"))
        assertTrue(prompt.contains("Open the underlying exhibit, transcript, report, or order"))
        assertTrue(prompt.contains("Do not say a claim is verified if you only read a brief"))
    }
}
