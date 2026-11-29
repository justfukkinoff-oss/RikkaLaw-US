package me.rerere.rikkahub.legal.rag

internal object CaseMemoryRules {
    val sections = setOf("overview", "chronology", "evidence", "issues", "next_steps")
    const val MAX_BODY = 6_000
    const val MAX_SOURCES = 24
    private val id = Regex("[a-z0-9][a-z0-9._:-]{0,79}")

    fun matterKey(raw: String?): String? = raw?.trim()?.lowercase()?.takeIf(id::matches)

    fun nextRevision(current: Int, expected: Int): Int? =
        if (current == expected && current in 0 until Int.MAX_VALUE) current + 1 else null

    fun requiresSources(section: String): Boolean = section != "next_steps"
}
