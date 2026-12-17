package me.rerere.rikkalaw.data.mission

import kotlinx.serialization.Serializable

/**
 * Batch H - Structured acceptance conditions: Replace "the model says it's done" with "the machine determines it's done".
 *
 * The acceptance criteria for batch A is a pure string list (`missions.acceptance_criteria_json`), and only prompt words,
 * You can only rely on the model for self-evaluation. Which items to report in `mission_report(goals=[...])` depends entirely on its own initiative. batch H in
 * [MissionLimits] Add a structured version: each item has an executable judgment method, and will be run one by one when completed.
 * Only when all are passed will DONE, otherwise the failed items will be reworked and asked to run again.
 *
 * Why put it in limits_json instead of a new table: The same reason as the hooks of batch F - adding fields does not migrate the schema,
 * The old task is read as an empty list, and the behavior is exactly the same as batch E.
 *
 * The determination method of [kind] deliberately maintains the bottom line of "can be determined locally on the mobile phone":
 * - [COMMAND]: Run the command in the workspace shell, and the exit code is 0 (`pytest -q`, `./verify.sh`).
 * - [FILE_EXISTS]: The file/directory exists in the workspace.
 * - [FILE_CONTAINS]: The text file contains the [target] substring.
 * - [FILE_NOT_CONTAINS]: The text file does not contain [target] (used to block "TODO not cleared" and "placeholder is still there").
 * - [MIN_BYTES]: file >= [value] bytes (blank file intersection).
 * - [MANUAL]: The machine cannot judge, it only records and does not block (manual confirmation conditions).
 */
@Serializable
data class AcceptanceCheck(
    /** Describe the conditions for people to see, and add prompt words to let the model know what will be checked. */
    val text: String = "",
    val kind: AcceptanceKind = AcceptanceKind.MANUAL,
    /** COMMAND = command; FILE_* = workspace relative path; FILE_CONTAINS = substring to include. */
    val target: String = "",
    /** The path of FILE_CONTAINS (target is the substring, path is the file). */
    val path: String = "",
    /** Threshold for MIN_BYTES. */
    val value: Long? = null,
    /** COMMAND timeout seconds. */
    val timeoutSec: Int = 120,
) {
    /** Whether it has executable judgment conditions; false items will only be recorded and will not participate in blocking. */
    val machineCheckable: Boolean
        get() = when (kind) {
            AcceptanceKind.COMMAND -> target.isNotBlank()
            AcceptanceKind.FILE_EXISTS -> target.isNotBlank()
            AcceptanceKind.FILE_CONTAINS -> path.isNotBlank() && target.isNotBlank()
            AcceptanceKind.FILE_NOT_CONTAINS -> path.isNotBlank() && target.isNotBlank()
            AcceptanceKind.MIN_BYTES -> target.isNotBlank() && (value ?: 0L) > 0L
            AcceptanceKind.MANUAL -> false
        }

    /** One line display (timeline/rework prompt words). */
    fun describe(): String = when (kind) {
        AcceptanceKind.COMMAND -> "$text (Command: $target)"
        AcceptanceKind.FILE_EXISTS -> "$text (File: $target)"
        AcceptanceKind.FILE_CONTAINS -> "$text ($path should contain \"$target\")"
        AcceptanceKind.FILE_NOT_CONTAINS -> "$text ($path should not contain \"$target\")"
        AcceptanceKind.MIN_BYTES -> "$text ($target at least ${value ?: 0} bytes)"
        AcceptanceKind.MANUAL -> "$text (manual confirmation)"
    }
}

/** Acceptance judgment method. Serialization uses names, and new enumeration values ​​do not affect old data. */
@Serializable
enum class AcceptanceKind {
    COMMAND,
    FILE_EXISTS,
    FILE_CONTAINS,
    FILE_NOT_CONTAINS,
    MIN_BYTES,
    MANUAL,
}

/** The judgment result of single acceptance. */
data class AcceptanceOutcome(
    val check: AcceptanceCheck,
    /** true = passed; false = clearly failed; null = did not run (infrastructure failure / manual item). */
    val passed: Boolean?,
    val detail: String = "",
) {
    val blocking: Boolean get() = passed == false && check.machineCheckable

    fun describe(): String = when (passed) {
        true -> "✓ ${check.text}"
        false -> "✗ ${check.text}${if (detail.isBlank()) "" else " — $detail"}"
        null -> "… ${check.text}${if (detail.isBlank()) "" else " — $detail"}"
    }
}

/** Cleaning and textualization of acceptance conditions. */
object AcceptanceCheckSpec {

    const val MAX_CHECKS: Int = 20
    const val MIN_TIMEOUT_SEC: Int = 5
    const val MAX_TIMEOUT_SEC: Int = 1_800
    const val MAX_TEXT_CHARS: Int = 300

    /** Discard meaningless items (empty description with no judgment conditions, out-of-bounds values) and truncate them according to the upper limit. */
    fun sanitize(checks: List<AcceptanceCheck>): List<AcceptanceCheck> =
        checks.asSequence()
            .mapNotNull { check ->
                val text = check.text.trim().take(MAX_TEXT_CHARS)
                val target = check.target.trim()
                val path = check.path.trim()
                if (text.isEmpty() && target.isEmpty()) return@mapNotNull null
                check.copy(
                    text = text.ifEmpty { target },
                    target = target,
                    path = path,
                    value = check.value?.takeIf { it > 0L },
                    timeoutSec = check.timeoutSec.coerceIn(MIN_TIMEOUT_SEC, MAX_TIMEOUT_SEC),
                ).takeIf { it.machineCheckable || it.kind == AcceptanceKind.MANUAL }
            }
            .take(MAX_CHECKS)
            .toList()

    /**
     * Editor syntax: one per line, `Type: Parameter`.
     *
     * The reason why structured forms are not used: The acceptance conditions are naturally "several assertions". One line per line is much faster than a bunch of drop-down boxes.
     * And users can paste commands directly from README. The grammar is deliberately loose (both Chinese and English type names are recognized),
     * Lines that fail to parse will not be silently discarded, but will be retained as [AcceptanceKind.MANUAL] - at least it will be visible if it is written wrong.
     *
     * - `Command: pytest -q`
     * - `File: report.md`
     * - `Contains: report.md | conclusion` (path | substring)
     * - `without: report.md | TODO`
     * - `size: report.md | 1024`
     * - any other text → manual confirmation item
     */
    fun parseEditorLines(text: String): List<AcceptanceCheck> =
        text.lineSequence()
            .map { it.trim() }
            .filter { it.isNotEmpty() && !it.startsWith("#") }
            .mapNotNull { line -> parseLine(line) }
            .toList()

    private fun parseLine(line: String): AcceptanceCheck? {
        val colon = line.indexOfFirst { it == ':' }
        if (colon <= 0) {
            return AcceptanceCheck(text = line.take(MAX_TEXT_CHARS), kind = AcceptanceKind.MANUAL)
        }
        val rawType = line.substring(0, colon).trim().lowercase()
        val arg = line.substring(colon + 1).trim()
        if (arg.isEmpty()) return null
        return when (rawType) {
            "Order", "command", "cmd" -> AcceptanceCheck(
                text = arg,
                kind = AcceptanceKind.COMMAND,
                target = arg,
            )
            "document", "file", "exists" -> AcceptanceCheck(
                text = arg,
                kind = AcceptanceKind.FILE_EXISTS,
                target = arg,
            )
            "Include", "contains" -> splitPair(arg)?.let { (path, needle) ->
                AcceptanceCheck(text = "Contains \"$needle\"", kind = AcceptanceKind.FILE_CONTAINS, path = path, target = needle)
            }
            "Does not contain", "not_contains", "notcontains" -> splitPair(arg)?.let { (path, needle) ->
                AcceptanceCheck(text = "Does not include \"$needle\"", kind = AcceptanceKind.FILE_NOT_CONTAINS, path = path, target = needle)
            }
            "size", "size", "min_bytes" -> splitPair(arg)?.let { (path, size) ->
                AcceptanceCheck(
                    text = "At least $size bytes",
                    kind = AcceptanceKind.MIN_BYTES,
                    target = path,
                    value = size.toLongOrNull(),
                )
            }
            else -> AcceptanceCheck(text = line.take(MAX_TEXT_CHARS), kind = AcceptanceKind.MANUAL)
        }
    }

    private fun splitPair(raw: String): Pair<String, String>? {
        val parts = raw.split("|").map { it.trim() }
        if (parts.size < 2) return null
        val left = parts[0]
        val right = parts.drop(1).joinToString("|").trim()
        if (left.isEmpty() || right.isEmpty()) return null
        return left to right
    }

    /** Reverse: Render the saved check back to the editor text (preserving the writing style that users can understand). */
    fun toEditorLines(checks: List<AcceptanceCheck>): String =
        checks.joinToString("\n") { check ->
            when (check.kind) {
                AcceptanceKind.COMMAND -> "Command: ${check.target}"
                AcceptanceKind.FILE_EXISTS -> "File: ${check.target}"
                AcceptanceKind.FILE_CONTAINS -> "Contains: ${check.path} | ${check.target}"
                AcceptanceKind.FILE_NOT_CONTAINS -> "Not included: ${check.path} | ${check.target}"
                AcceptanceKind.MIN_BYTES -> "Size: ${check.target} | ${check.value ?: 0}"
                AcceptanceKind.MANUAL -> check.text
            }
        }

    /** For prompt words: tell the model what will be checked one by one when it is completed. */
    fun composePromptBlock(checks: List<AcceptanceCheck>): String {
        val runnable = checks.filter { it.text.isNotBlank() }
        if (runnable.isEmpty()) return ""
        return buildString {
            appendLine("[Acceptance Conditions] When the task is completed, it will be judged by the machine one by one, and it will be considered complete only if all are passed:")
            runnable.forEachIndexed { index, check -> appendLine("${index + 1}. ${check.describe()}") }
        }.trimEnd()
    }
}
