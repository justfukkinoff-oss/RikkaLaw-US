package me.rerere.rikkalaw.service.mission

/**
 * Batch C — workflow documents ("task workflow").
 *
 * A mission may follow a Markdown playbook that lives **inside its workspace**, under
 * `workflows/`. The mission row stores only the relative path (`missions.workflow_path`),
 * never the content: editing the .md changes the next round without touching the mission,
 * and a recurring mission picks up the edited version on its next fire.
 *
 * Two modes, both handled here:
 * - **pinned** — [MissionEntity.workflowPath] is set. The launcher reads the file and
 *   injects its body into the round's prompt (truncated to [WORKFLOW_MAX_CHARS]).
 * - **chooser** — no path. The launcher lists .md` under `workflows/ and tells the model to read
 *   the most suitable one with its workspace file tools (or work without one).
 *
 * Everything here is a pure function so the wording, the filtering rules and the
 * truncation are JVM-testable; [MissionLauncher] does the IO through a
 * [MissionWorkflowSource].
 */

/** Directory (relative to the workspace FILES root) that holds workflow documents. */
const val WORKFLOW_DIR: String = "workflows"

/**
 * How many characters of a pinned document are injected into the prompt. Long enough for a
 * detailed playbook, short enough that a recurring mission does not pay for it twice a day.
 */
const val WORKFLOW_MAX_CHARS: Int = 6_000

/** Upper bound on how many documents the chooser block lists. */
const val WORKFLOW_MAX_LISTED: Int = 20

/** Upper bound on the file-name stem produced by [MissionWorkflowDocs.sanitizeDocName]. */
const val WORKFLOW_NAME_MAX_CHARS: Int = 60

/**
 * Where the launcher gets workflow documents from. The DI wires this to
 * [me.rerere.rikkalaw.data.repository.WorkspaceRepository] (FILES area); tests use a fake.
 *
 * Implementations must never throw for a missing workspace/file — the launcher treats a
 * failure as "no document", because a broken playbook must not stop a mission from running.
 */
interface MissionWorkflowSource {

    /** File names (no directory) of the workspace's `workflows/ under .md`, sorted; empty on error. */
    suspend fun list(workspaceId: String): List<String>

    /** Reads a workspace-relative path; null when missing / unreadable. */
    suspend fun read(workspaceId: String, path: String): String?
}

object MissionWorkflowDocs {

    /** True for `workflows/<name>.md` — the only shapes the picker and the chooser accept. */
    fun isWorkflowDoc(path: String): Boolean {
        val normalized = path.trim().replace('\\', '/').removePrefix("./")
        if (!normalized.startsWith("$WORKFLOW_DIR/")) return false
        val name = normalized.removePrefix("$WORKFLOW_DIR/")
        return name.isNotEmpty() && !name.contains('/') && name.endsWith(".md", ignoreCase = true)
    }

    /** Full relative path for a bare file name in the workflow directory. */
    fun pathOf(name: String): String = "$WORKFLOW_DIR/${name.trim()}"

    /**
     * Batch D — turn free-form user input into a safe workflow document path.
     *
     * Accepts "weekly report", "weekly report.md", " work/week report.md" … and returns `workflows/<name>.md`.
     * Rules: strip a trailing `.md` (any case), drop path separators and characters that
     * are illegal in workspace paths / awkward in prompts, collapse whitespace to `-`,
     * cap the stem at [WORKFLOW_NAME_MAX_CHARS]. Returns null when nothing usable remains
     * (`""`, `"."`, `".."`), so callers can keep the dialog open instead of writing a
     * garbage file.
     */
    fun sanitizeDocName(raw: String): String? {
        var name = raw.trim().trim('"', '\'', '\u201c', '\u201d')
        if (name.endsWith(".md", ignoreCase = true)) name = name.dropLast(3)
        // Path separators and the Windows-reserved set; also strip control chars.
        name = name
            .replace('\\', ' ')
            .replace('/', ' ')
            .replace(Regex("""[:*?"<>|]"""), " ")
            .replace(Regex("""\s+"""), "-")
            .trim('-', '.')
            .take(WORKFLOW_NAME_MAX_CHARS)
        if (name.isBlank() || name == "." || name == "..") return null
        return pathOf("$name.md")
    }

    /**
     * Batch D — starter document written by the detail page's "new workflow" action.
     *
     * Deliberately short and structural: headings the model can follow, no invented domain
     * content. The user (or the mission itself) fills the blanks; keeping the skeleton tiny
     * means the first round does not spend 6k characters of prompt on boilerplate.
     */
    fun template(title: String, goal: String = ""): String = buildString {
        appendLine("# ${title.trim().ifBlank { "Workflow" }}")
        appendLine()
        appendLine("> This document is the workflow (playbook) of the task. Prompt words will be injected when each round is started; directly edit this file to change the execution method of the next round.")
        appendLine()
        appendLine("## Target")
        appendLine(goal.trim().ifBlank { "- (Write clearly what this process will produce)" })
        appendLine()
        appendLine("## Input")
        appendLine("- File/data to be read:")
        appendLine("- Prerequisites:")
        appendLine()
        appendLine("## Steps")
        appendLine("1. ")
        appendLine("2. ")
        appendLine("3. ")
        appendLine()
        appendLine("## Output")
        appendLine("- Write the path to the workspace:")
        appendLine("- Delivery requirements (format/length):")
        appendLine()
        appendLine("## Acceptance")
        appendLine("- [ ] ")
        appendLine()
        appendLine("## Notes")
        appendLine("- When the process conflicts with the task goal, the task goal shall prevail and be explained in the timeline.")
    }

    /** Truncates a document body to [WORKFLOW_MAX_CHARS], marking the cut. */
    fun trimContent(content: String): String =
        if (content.length <= WORKFLOW_MAX_CHARS) {
            content.trim()
        } else {
            content.take(WORKFLOW_MAX_CHARS).trimEnd() + "\n\n…(The process document is too long and has been truncated)"
        }

    /**
     * Prompt block for a pinned document. The closing note matters: a playbook that
     * conflicts with the mission goal could otherwise make the model argue with itself.
     */
    fun composePinned(path: String, content: String): String = buildString {
        appendLine("[Workflow] This task is executed according to the process document in the workspace: $path")
        appendLine()
        appendLine("--- Process starts ---")
        appendLine(trimContent(content))
        appendLine("---End of process ---")
        appendLine()
        append("Proceed according to the above process; when the process conflicts with the task goal, the task goal shall prevail and be explained in the timeline.")
    }

    /**
     * Prompt block for the chooser mode. Empty when there is nothing to choose from — the
     * launcher then injects nothing at all rather than a "no workflows" apology.
     */
    fun composeChooser(names: List<String>): String {
        val listed = names
            .filter { it.isNotBlank() }
            .distinct()
            .sorted()
            .take(WORKFLOW_MAX_LISTED)
        if (listed.isEmpty()) return ""
        return buildString {
            appendLine("[Workflow] There is no specified process for this task. The following process documents are available under the workspace `$WORKFLOW_DIR/`:")
            listed.forEach { appendLine("- $it") }
            appendLine()
            append(
                "Please use the workspace file tool to read the most suitable one for this task and execute it accordingly;" +
                    "If there is no suitable one, there will be no need for a process and we will proceed directly to the goal.",
            )
        }
    }

    /**
     * One-line reminder injected into continuation rounds. The full document was already
     * injected on the first/trigger round and its text is in the transcript, so repeating
     * 6k characters every round would only burn tokens.
     */
    fun composeContinueHint(path: String): String =
        "[Workflow] Continue to follow the workflow for this task: $path (read the file when details are needed)."
}