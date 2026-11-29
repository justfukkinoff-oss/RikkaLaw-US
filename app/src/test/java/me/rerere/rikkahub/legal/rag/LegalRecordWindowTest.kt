package me.rerere.rikkahub.legal.rag

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class LegalRecordWindowTest {
    @Test
    fun `long unpaginated text resumes on the same page without losing its tail`() {
        val evidence = "Source exhibit excerpt after the first window."
        val fullText = "A ".repeat(19_995) + "\uD83D\uDCC4" + " B".repeat(6_000) + "\n" + evidence
        val doc = LegalChunker.prepare(listOf(LegalChunker.Page(1, fullText)))
        val first = LegalRecordWindow.read(doc, 1, 1, null, 40_000)
        val cursor = checkNotNull(first.next)
        assertEquals(1, cursor.page)
        assertTrue(first.text.length <= 40_000)
        assertTrue(!first.text.last().isHighSurrogate())

        val second = LegalRecordWindow.read(doc, cursor.page, 1, cursor.charOffset, 40_000)
        assertEquals(
            doc.text,
            first.text.substringAfter('\n') + second.text.substringAfter('\n').removeSuffix("\n\n"),
        )
        assertTrue(second.text.contains(evidence))
        assertNull(second.next)
    }

    @Test
    fun `next cursor points at the actual next indexed page even with gaps`() {
        val doc = LegalChunker.prepare(listOf(
            LegalChunker.Page(2, "A".repeat(35)),
            LegalChunker.Page(7, "B".repeat(35)),
        ))
        val first = LegalRecordWindow.read(doc, 1, 10, null, 64)
        assertEquals(listOf(2), first.pages)
        val cursor = checkNotNull(first.next)
        assertEquals(LegalRecordWindow.Cursor(7, doc.pageStarts[1]), cursor)
        val second = LegalRecordWindow.read(doc, cursor.page, 10, cursor.charOffset, 64)
        assertEquals(listOf(7), second.pages)
        assertNull(second.next)
    }

    @Test
    fun `evidence offsets skip earlier text and out of range pages are not reported as read`() {
        val doc = LegalChunker.prepare(listOf(LegalChunker.Page(1, "First paragraph.\nEvidence.")))
        val offset = doc.text.indexOf("Evidence")
        assertEquals("[Page 1]\nEvidence.\n\n", LegalRecordWindow.read(doc, 1, 1, offset, 64).text)
        assertTrue(LegalRecordWindow.read(doc, 2, 4, null, 64).pages.isEmpty())
    }

    @Test
    fun `separator at the size limit does not create a spurious continuation`() {
        val doc = LegalChunker.prepare(listOf(LegalChunker.Page(1, "X".repeat(54))))
        val read = LegalRecordWindow.read(doc, 1, 1, null, 64)
        assertEquals(63, read.text.length)
        assertNull(read.next)
    }
}
