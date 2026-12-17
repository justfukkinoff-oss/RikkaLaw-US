package me.rerere.rikkalaw.utils

/**
 * Remove Markdown formatting from strings
 * @return plain text after removing Markdown format
 */
fun String.stripMarkdown(): String {
    return this
        // Remove code blocks (```...``` and `...`)
        .replace(Regex("```[\\s\\S]*?```|`[^`]*?`"), "")
        // Remove images and links but keep their text content
        .replace(Regex("!?\\[([^\\]]+)\\]\\([^\\)]*\\)"), "$1")
        // Remove bold and italics (process the two asterisks first)
        .replace(Regex("\\*\\*([^*]+?)\\*\\*"), "$1")
        .replace(Regex("\\*([^*]+?)\\*"), "$1")
        // Remove underline
        .replace(Regex("__([^_]+?)__"), "$1")
        .replace(Regex("_([^_]+?)_"), "$1")
        // Remove strikethrough
        .replace(Regex("~~([^~]+?)~~"), "$1")
        // Remove title tag (multiline mode)
        .replace(Regex("(?m)^#+\\s*"), "")
        // Remove list markers (multiline mode)
        .replace(Regex("(?m)^\\s*[-*+]\\s+"), "")
        .replace(Regex("(?m)^\\s*\\d+\\.\\s+"), "")
        // Remove quotation marks (multiline mode)
        .replace(Regex("(?m)^>\\s*"), "")
        // Remove horizontal dividing lines
        .replace(Regex("(?m)^(\\s*[-*_]){3,}\\s*$"), "")
        // Squeeze multiple line breaks to preserve paragraphs
        .replace(Regex("\n{3,}"), "\n\n")
        .trim()
}

fun String.extractThinkingTitle(): String? {
    // Split text by lines
    val lines = this.lines()

    // Find the last bold text line that meets the criteria from back to front
    for (i in lines.indices.reversed()) {
        val line = lines[i].trim()

        // Check whether it is in bold format and occupies a whole line
        val boldPattern = Regex("^\\*\\*(.+?)\\*\\*$")
        val match = boldPattern.find(line)

        if (match != null) {
            // Returns the text content within the bold tag
            return match.groupValues[1].trim().takeUnless { it.isBlank() }
        }
    }

    return null
}
