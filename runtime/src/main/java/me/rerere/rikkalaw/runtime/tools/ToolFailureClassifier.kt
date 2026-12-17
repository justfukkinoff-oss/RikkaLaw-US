package me.rerere.rikkalaw.runtime.tools

/**
 * Batch I — Tool failure attribution.
 *
 * The task ran for eight hours. The real decision of "what to do in the next round" was not "how many times the tool was adjusted", but "which category failed":
 * Just try again if the network jitters. If permission is denied, you need to change the path. If the parameters are written incorrectly, you need to change the call. If the environment lacks dependencies, you need to install things first.
 * Previously, all this information was buried in the first 300 characters output by the tool. The model could only guess by reading the snippets in the next round, and the supervisor could not calculate it.
 *
 * This layer only performs plain text judgment: **no exceptions are thrown, no IO is read, and no specific tools are known**. Input is the output of the tool
 * (usually a JSON envelope), the output is a category; when in doubt, [ToolFailureKind.UNKNOWN].
 * It is better to be classified as UNKNOWN than to have the model change the code because of a wrong guess and mistaking "network problem" for "parameter error".
 */
enum class ToolFailureKind {
    /** Unable to connect, DNS, certificate, disconnection. */
    NETWORK,
    /** 401/403, key invalid, quota exhausted. */
    AUTH,
    /** File/system permission denied (EACCES, SAF not authorized). */
    PERMISSION,
    /** General 404 except path does not exist and command does not exist. */
    NOT_FOUND,
    /** Timeout (tool itself or shell). */
    TIMEOUT,
    /** Parameters are missing/illegal/wrong type. */
    PARAMETER,
    /** The dependencies are not installed and the environment does not support it (such as no root or accessibility service). */
    ENVIRONMENT,
    /** User/system cancelled. */
    CANCELLED,
    /** Not enough information, or not a failure. */
    UNKNOWN,
}

data class ToolFailure(
    val kind: ToolFailureKind,
    /** A short snippet of the original text for the log/handover (truncated). */
    val detail: String = "",
)

object ToolFailureClassifier {

    /** The maximum number of characters left in the details: it will be stuffed into the payload of the run event, and is not used to read the full text for the model. */
    const val MAX_DETAIL_CHARS: Int = 240

    /**
     * Recognize failure from a tool output; returns null if not failed (or unrecognized).
     *
     * Recognize three forms:
     * 1. Structured envelope: `{"error": "code", "detail": "..."}` (Tools in this project generally report this error);
     * 2. `{"success": false, ...}`;
     * 3. Plain text starts with `Error:` / `Error` / `Exception` (external tool, script output).
     */
    fun detect(output: String): ToolFailure? {
        val text = output.trim()
        if (text.isEmpty()) return null
        val fromJson = detectEnvelope(text)
        if (fromJson != null) return fromJson
        val lower = text.take(200).lowercase()
        // Only recognizing `error:` / `error ` prefix: `Errors: 0 warnings: 2` is not a failure.
        val looksLikeError = lower.startsWith("error:") ||
            lower.startsWith("error ") ||
            lower.startsWith("exception") ||
            lower.startsWith("mistake") ||
            lower.startsWith("fail")
        if (!looksLikeError) return null
        return ToolFailure(kind = classifyText(text), detail = clip(text))
    }

    private fun detectEnvelope(text: String): ToolFailure? {
        // Only handle input that "looks like objects": full JSON parsing is not done, and the tool output may be an array or plain text.
        // What we want here is zero dependencies and no exceptions thrown due to half of JSON.
        if (!text.startsWith("{")) return null
        val errorCode = stringField(text, "error")
        val success = booleanField(text, "success")
        val detail = stringField(text, "detail").orEmpty()
        if (errorCode.isNullOrBlank() && success != false) return null
        val haystack = listOfNotNull(errorCode, detail).joinToString(" ")
        return ToolFailure(kind = classifyText(haystack), detail = clip(haystack.ifBlank { text }))
    }

    /**
     * Classification. The order is deliberate, from "most specific evidence" to "most general words":
     * - "command not found" must precede "not found", otherwise missing dependencies will be misjudged as path errors;
     * - "Connection failure" must precede "Not Found", otherwise DNS failure will be misjudged as the file does not exist;
     * - The parameter class is always last, because words like `invalid` / `missing` often appear in other errors.
     */
    fun classifyText(raw: String?): ToolFailureKind {
        val text = raw?.lowercase().orEmpty()
        if (text.isBlank()) return ToolFailureKind.UNKNOWN
        return when {
            containsAny(text, "timeout", "timed out", "time out", "deadline exceeded") ->
                ToolFailureKind.TIMEOUT
            containsAny(text, "cancelled", "canceled", "aborted", "Canceled", "interrupt") ->
                ToolFailureKind.CANCELLED
            containsAny(text, "unauthorized", "invalid api key", "invalid_api_key", "401", "Authentication failed", "Invalid key", "Quota") ->
                ToolFailureKind.AUTH
            containsAny(text, "permission", "eacces", "denied", "not granted", "access denied", "Permissions") ->
                ToolFailureKind.PERMISSION
            containsAny(text, "command not found", "not installed", "enotfound", "Not installed") ->
                ToolFailureKind.ENVIRONMENT
            containsAny(
                text,
                "network",
                "connect",
                "unreachable",
                "socket",
                "ssl",
                "dns",
                "resolve host",
                "could not resolve",
                "network",
                "connect",
            ) ->
                ToolFailureKind.NETWORK
            containsAny(text, "no such file", "not found", "404", "does not exist", "not found") ->
                ToolFailureKind.NOT_FOUND
            containsAny(text, "unsupported", "not supported", "Not supported", "Not available") ->
                ToolFailureKind.ENVIRONMENT
            containsAny(text, "invalid", "required", "missing", "parameter", "malformed", "parameter", "illegal", "is empty") ->
                ToolFailureKind.PARAMETER
            else -> ToolFailureKind.UNKNOWN
        }
    }

    /**  */
    fun summarize(kinds: List<ToolFailureKind>): String {
        val counted = kinds.filter { it != ToolFailureKind.UNKNOWN }.groupingBy { it }.eachCount()
        if (counted.isEmpty()) return ""
        return counted.entries
            .sortedByDescending { it.value }
            .joinToString(", ") { (kind, count) -> "${label(kind)}×$count" }
    }

    fun label(kind: ToolFailureKind): String = when (kind) {
        ToolFailureKind.NETWORK -> "network"
        ToolFailureKind.AUTH -> "Certification"
        ToolFailureKind.PERMISSION -> "Permissions"
        ToolFailureKind.NOT_FOUND -> "not found"
        ToolFailureKind.TIMEOUT -> "time out"
        ToolFailureKind.PARAMETER -> "parameter"
        ToolFailureKind.ENVIRONMENT -> "environment"
        ToolFailureKind.CANCELLED -> "Cancel"
        ToolFailureKind.UNKNOWN -> "unknown"
    }

    private fun containsAny(text: String, vararg needles: String): Boolean =
        needles.any { needle -> text.contains(needle) }

    private fun clip(text: String): String =
        text.replace('\n', ' ').trim().take(MAX_DETAIL_CHARS)

    /** Minimalist field reading: only `"key": "value"` and `"key": true/false` are recognized to avoid introducing JSON dependencies. */
    private fun stringField(text: String, key: String): String? {
        val marker = "\"$key\""
        val at = text.indexOf(marker)
        if (at < 0) return null
        val colon = text.indexOf(':', at + marker.length)
        if (colon < 0) return null
        var index = colon + 1
        while (index < text.length && text[index].isWhitespace()) index++
        if (index >= text.length || text[index] != '"') return null
        var cursor = index + 1
        val builder = StringBuilder()
        while (cursor < text.length) {
            val ch = text[cursor]
            when (ch) {
                '\\' -> {
                    cursor++
                    if (cursor < text.length) builder.append(text[cursor])
                }
                '"' -> return builder.toString()
                else -> builder.append(ch)
            }
            cursor++
        }
        return null
    }

    private fun booleanField(text: String, key: String): Boolean? {
        val marker = "\"$key\""
        val at = text.indexOf(marker)
        if (at < 0) return null
        val colon = text.indexOf(':', at + marker.length)
        if (colon < 0) return null
        val rest = text.substring(colon + 1).trimStart()
        return when {
            rest.startsWith("false") -> false
            rest.startsWith("true") -> true
            else -> null
        }
    }
}
