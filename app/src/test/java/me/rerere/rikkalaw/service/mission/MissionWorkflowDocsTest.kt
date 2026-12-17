package me.rerere.rikkalaw.service.mission

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * JVM unit tests for [MissionWorkflowDocs] — the pure half of batch C (workflow documents).
 *
 * The launcher's IO is covered in [MissionLauncherTest]; here we pin the filtering rules,
 * the truncation marker and the exact prompt wording the model will read.
 */
class MissionWorkflowDocsTest {

    @Test
    fun `only direct markdown files under workflows are workflow docs`() {
        assertTrue(MissionWorkflowDocs.isWorkflowDoc("workflows/weekly.md"))
        assertTrue(MissionWorkflowDocs.isWorkflowDoc("workflows/Weekly.MD"))
        assertTrue(MissionWorkflowDocs.isWorkflowDoc("./workflows/a.md"))

        assertFalse("no directory prefix", MissionWorkflowDocs.isWorkflowDoc("weekly.md"))
        assertFalse("nested folders are not candidates", MissionWorkflowDocs.isWorkflowDoc("workflows/sub/a.md"))
        assertFalse("not markdown", MissionWorkflowDocs.isWorkflowDoc("workflows/a.txt"))
        assertFalse("outside the folder", MissionWorkflowDocs.isWorkflowDoc("docs/a.md"))
        assertFalse("just the folder", MissionWorkflowDocs.isWorkflowDoc("workflows/"))
    }

    @Test
    fun `pathOf joins the workflow folder`() {
        assertEquals("workflows/weekly report.md", MissionWorkflowDocs.pathOf(" weekly report.md "))
    }

    @Test
    fun `long documents are truncated with a visible marker`() {
        val long = "x".repeat(WORKFLOW_MAX_CHARS + 500)
        val trimmed = MissionWorkflowDocs.trimContent(long)

        assertTrue("cut at the cap", trimmed.length < long.length)
        assertTrue("the cut is disclosed", trimmed.contains("Truncated"))
        assertEquals(
            "short documents are only trimmed at the edges",
            "abc",
            MissionWorkflowDocs.trimContent("  abc \n"),
        )
    }

    @Test
    fun `the pinned block names the file, delimits the body and defers to the goal`() {
        val block = MissionWorkflowDocs.composePinned("workflows/weekly report.md", "First step\nSecond step")

        assertTrue(block.contains("workflows/weekly report.md"))
        assertTrue(block.contains("--- Process starts ---"))
        assertTrue(block.contains("first step"))
        assertTrue(block.contains("Based on mission objectives"))
    }

    @Test
    fun `the chooser block is empty without candidates and sorted when present`() {
        assertEquals("", MissionWorkflowDocs.composeChooser(emptyList()))
        assertEquals("", MissionWorkflowDocs.composeChooser(listOf("  ")))

        val block = MissionWorkflowDocs.composeChooser(listOf("b.md", "a.md", "a.md"))
        assertTrue(block.contains("- a.md"))
        assertTrue(block.contains("- b.md"))
        assertEquals("deduplicated", 1, Regex("- a\\.md").findAll(block).count())
        assertTrue(
            "a is listed before b",
            block.indexOf("a.md") < block.indexOf("b.md"),
        )
    }

    @Test
    fun `at most twenty documents are listed`() {
        val many = (1..WORKFLOW_MAX_LISTED + 5).map { "doc$it.md" }
        val block = MissionWorkflowDocs.composeChooser(many)
        assertEquals(WORKFLOW_MAX_LISTED, Regex("^- doc", RegexOption.MULTILINE).findAll(block).count())
    }

    @Test
    fun `the continuation hint is one line`() {
        val hint = MissionWorkflowDocs.composeContinueHint("workflows/weekly report.md")
        assertTrue(hint.contains("continue to use"))
        assertTrue(hint.contains("workflows/weekly report.md"))
        assertFalse("no newline — it is a single reminder line", hint.contains("\n"))
    }

    // -------------------------------------------------------------------------- Batch D — authoring helpers

    @Test
    fun `doc names are sanitized into safe workflow paths`() {
        assertEquals("workflows/weekly report.md", MissionWorkflowDocs.sanitizeDocName("weekly"))
        assertEquals("workflows/weekly report.md", MissionWorkflowDocs.sanitizeDocName("  weekly report.md  "))
        assertEquals("workflows/weekly-report.md", MissionWorkflowDocs.sanitizeDocName("weekly report"))
        assertEquals("workflows/a-b.md", MissionWorkflowDocs.sanitizeDocName("a/b.md"))
        assertEquals(
            "path traversal cannot escape the workflow directory",
            "workflows/etc-passwd.md",
            MissionWorkflowDocs.sanitizeDocName("../etc/passwd"),
        )
        assertEquals("empty input is rejected", null, MissionWorkflowDocs.sanitizeDocName("   "))
        assertEquals("a bare .md is rejected", null, MissionWorkflowDocs.sanitizeDocName(".md"))
        assertEquals("dots are rejected", null, MissionWorkflowDocs.sanitizeDocName(".."))
    }

    @Test
    fun `the template names the document and keeps the expected sections`() {
        val doc = MissionWorkflowDocs.template("Weekly reporting process", "Summary of progress every Friday")

        assertTrue(doc.startsWith("# Weekly report process"))
        assertTrue(doc.contains("Summary of progress every Friday"))
        listOf("## Target", "## Input", "## Steps", "## Output", "## Acceptance", "## Notes").forEach {
            assertTrue("missing section: $it", doc.contains(it))
        }
        assertTrue("the conflict rule matches composePinned", doc.contains("Based on mission objectives"))
    }
}