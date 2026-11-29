package me.rerere.rikkahub.legal.rag

/** Bounded, resumable text reads. Offsets refer to the normalized indexed document. */
internal object LegalRecordWindow {
    data class Cursor(val page: Int, val charOffset: Int)
    data class Result(val text: String, val pages: List<Int>, val next: Cursor?)

    fun read(
        document: LegalChunker.Prepared,
        from: Int,
        to: Int,
        charFrom: Int?,
        maxChars: Int,
    ): Result {
        require(maxChars >= 64)
        val out = StringBuilder()
        val pages = mutableListOf<Int>()
        for (i in document.pageNumbers.indices) {
            val page = document.pageNumbers[i]
            if (page !in from..to) continue
            val start = document.pageStarts[i]
            val end = document.pageStarts.getOrElse(i + 1) { document.text.length }
            if (charFrom != null && (charFrom > end || (charFrom == end && end > start))) continue
            val offset = maxOf(start, charFrom ?: start)
            val marker = "[Page $page]\n"
            val pageText = document.text.substring(offset, end)
            val content = if (offset == start && pageText.isBlank()) {
                "(no usable text on this page; check the source or OCR)"
            } else pageText
            val blockLength = marker.length + content.length + 2
            if (out.isNotEmpty() && blockLength > maxChars - out.length) {
                return Result(out.toString(), pages, Cursor(page, offset))
            }
            out.append(marker)
            pages += page
            if (marker.length + content.length > maxChars) {
                var count = maxChars - marker.length
                // Keep UTF-16 surrogate pairs intact when splitting a long page.
                if (content[count - 1].isHighSurrogate() && content[count].isLowSurrogate()) count--
                out.append(content, 0, count)
                return Result(out.toString(), pages, Cursor(page, offset + count))
            }
            out.append(content)
            if (out.length <= maxChars - 2) out.append("\n\n")
        }
        return Result(out.toString(), pages, null)
    }
}
