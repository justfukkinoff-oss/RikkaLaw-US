package me.rerere.rikkahub.legal

/** Facts from the tool surface attached to this request, not guesses about the user's files. */
internal object LegalRuntimeContext {
    fun describe(toolNames: Set<String>, toolCapable: Boolean, workspaceCwd: String?): String = buildString {
        appendLine("## Live RikkaLaw environment (this request)")
        appendLine("This is the RikkaLaw-U.S. Android app. Projects/Library is its on-device case index; a bound Linux workspace, chat attachments, and generic memory are separate.")
        if (!toolCapable) {
            appendLine("The selected model is not configured for tool calling. Do not claim to have inspected or saved records on this turn.")
            return@buildString
        }
        val legal = toolNames.filter {
            it.startsWith("legal_") || it.startsWith("case_law_") || it in setOf("docx_create", "citation_verify", "us_code_section")
        }.sorted()
        appendLine("Attached legal tools: ${legal.joinToString().ifEmpty { "none" }}.")
        val workspace = toolNames.filter { it in setOf("workspace_read_file", "workspace_read_folder", "workspace_shell") }.sorted()
        if (workspace.isEmpty()) {
            appendLine("No Linux workspace reader/shell is attached. That says nothing about Projects or attachment contents.")
        } else {
            appendLine("Attached Linux workspace tools: ${workspace.joinToString()}. Workspace files root: /workspace.")
            workspaceCwd?.takeIf { it.isNotBlank() }?.let { appendLine("Working directory: $it.") }
        }
        if ("legal_case_memory" in toolNames) {
            appendLine("Use legal_case_memory for scoped matter continuity. Do not put case facts in global or assistant-wide memory.")
        }
    }.trim()
}
