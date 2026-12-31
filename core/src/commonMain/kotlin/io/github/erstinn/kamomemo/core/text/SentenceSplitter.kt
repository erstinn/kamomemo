package io.github.erstinn.kamomemo.core.text

/** Splits text on 。！？ and on newlines. The text must already have been through [LineJoiner]. */
object SentenceSplitter {

    fun split(text: String): List<String> = text.lineSequence().flatMap(::splitParagraph).toList()

    private fun splitParagraph(paragraph: String): List<String> {
        val sentences = mutableListOf<String>()
        var start = 0
        var i = 0
        while (i < paragraph.length) {
            if (!paragraph.isTerminatorAt(i)) {
                i++
                continue
            }
            var end = i + 1
            while (end < paragraph.length && (paragraph.isTerminatorAt(end) || paragraph[end] in CLOSING)) end++
            i = end
            // 「行きます。」と言った: the quotation is part of a longer sentence.
            val closedQuote = paragraph[end - 1] in CLOSING
            if (closedQuote && QUOTATIVE.matchesAt(paragraph, end)) continue
            sentences += paragraph.substring(start, end)
            start = end
        }
        sentences += paragraph.substring(start)
        return sentences.map { it.trim() }.filter { sentence -> sentence.any { it.isLetterOrDigit() } }
    }

    private fun String.isTerminatorAt(index: Int): Boolean = when (this[index]) {
        '。', '！', '？', '｡' -> true
        // Recognisers often return the half-width forms, but https://example.jp/?q=1 is not a sentence end.
        '!', '?' -> getOrNull(index + 1).let { it == null || !(it.code < 128 && it.isLetterOrDigit()) }
        else -> false
    }

    private const val CLOSING = "」』）)】〕〉》”\"’"
    private val QUOTATIVE = Regex("と|って|という|、|の(?=[一-龯])|など|に|を|は|が")
}
