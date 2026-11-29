package me.rerere.rikkahub.legal

import org.junit.Assert.*
import org.junit.Test

class LegalRuntimeContextTest {
    @Test fun onlyLiveToolsAreAdvertised() {
        val text = LegalRuntimeContext.describe(setOf("legal_project_list", "legal_case_memory"), true, null)
        assertTrue(text.contains("Attached legal tools: legal_case_memory, legal_project_list"))
        assertTrue(text.contains("No Linux workspace reader/shell is attached"))
        assertFalse(text.contains("legal_search"))
    }

    @Test fun currentWorkspaceIsDistinguishedFromProjects() {
        val text = LegalRuntimeContext.describe(setOf("workspace_read_file"), true, "/workspace/matters/example")
        assertTrue(text.contains("Projects/Library"))
        assertTrue(text.contains("Working directory: /workspace/matters/example"))
        assertFalse(text.contains("Use legal_case_memory for"))
    }

    @Test fun nonToolModelDoesNotSeeInstructionsToUseUnavailableTools() {
        val text = LegalRuntimeContext.describe(setOf("legal_case_memory"), false, null)
        assertTrue(text.contains("not configured for tool calling"))
        assertFalse(text.contains("legal_case_memory"))
    }
}
