package io.github.erstinn.kamomemo.core.text

import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min

/**
 * Turns the recogniser's lines back into paragraphs.
 *
 * A line that was wrapped runs to the right-hand margin; a line that ends on purpose usually stops
 * short of it. So two lines are joined when the first one is full and nothing about the second
 * says that something new starts there. The result has one paragraph per line of text, and every
 * newline left in it is a real break.
 */
object LineJoiner {

    fun join(blocks: List<OcrBlock>): String {
        val groups = blocks.map { block -> block.lines.filter { it.text.isNotBlank() } }.filter { it.isNotEmpty() }
        val out = StringBuilder()
        var previous: OcrLine? = null
        var previousColumn: Column? = null

        for (lines in groups) {
            val column = Column.of(lines)
            for (line in lines) {
                val before = previous
                val beforeColumn = previousColumn
                if (before != null && beforeColumn != null) {
                    // The recogniser sometimes cuts one paragraph into several blocks.
                    val sameBlock = beforeColumn === column
                    val shared = if (sameBlock) column else beforeColumn.mergedWith(column)
                    if (shared != null && isWrapped(before, line, shared, sameBlock)) {
                        appendWrapped(out, line.text)
                    } else {
                        out.append('\n').append(line.text.trim())
                    }
                } else {
                    out.append(line.text.trim())
                }
                previous = line
                previousColumn = column
            }
        }
        return out.toString().widenHalfWidthKatakana()
    }

    private fun isWrapped(line: OcrLine, next: OcrLine, column: Column, sameBlock: Boolean): Boolean {
        val size = column.characterSize
        val text = line.text.trim()
        val nextText = next.text.trim()

        if (text.last() in SENTENCE_END) return false
        if (startsNewItem(nextText)) return false
        // Side by side: table cells or columns, not a wrapped line.
        if (next.top < line.bottom - size * 0.5) return false
        if (next.top - line.bottom > size * 1.6) return false
        // A heading above body text.
        if (max(line.height, next.height) > min(line.height, next.height) * 1.5) return false
        // The next line starts a new, indented paragraph.
        if (next.left - column.left > size * 0.7 && next.left - line.left > size * 0.7) return false

        // Nobody ends a sentence on を or 、 even when there is room left on the line.
        if (text.last() in NEVER_LAST || nextText.first() in NEVER_FIRST) return true
        // Room for two more characters: whoever wrote this stopped here on purpose.
        if (column.right - line.right >= size * 1.8) return false
        // Nobody wraps text into columns this narrow; these are labels.
        if (line.width < size * 6) return false
        // The longest line always touches the margin it defines, so look for something that
        // tells a wrapped paragraph apart from a stack of labels or menu items.
        val marginIsReal = column.rightEdges.count { column.right - it < size * 1.8 } >= 2
        return marginIsReal || text.last() in PARTICLES || sameBlock && line.width >= size * 8
    }

    private fun appendWrapped(out: StringBuilder, raw: String) {
        val text = raw.trim()
        val last = out.last()
        val first = text.first()
        when {
            last == '-' && out.length > 1 && out[out.length - 2].isAsciiLetter() && first.isAsciiLetter() ->
                out.setLength(out.length - 1)
            last.isAsciiWord() && first.isAsciiWord() -> out.append(' ')
        }
        out.append(text)
    }

    private fun startsNewItem(text: String) = LIST_MARKER.containsMatchIn(text)

    private class Column(val left: Int, val rightEdges: List<Int>, val characterSize: Double) {
        val right = rightEdges.max()

        /** The combined column when two blocks are plausibly one paragraph, otherwise null. */
        fun mergedWith(other: Column): Column? {
            val size = min(characterSize, other.characterSize)
            if (max(characterSize, other.characterSize) > size * 1.3) return null
            // The first line of a paragraph is often indented by one character.
            if (abs(left - other.left) > size * 1.5) return null
            return Column(min(left, other.left), rightEdges + other.rightEdges, size)
        }

        companion object {
            fun of(lines: List<OcrLine>) = Column(
                left = lines.minOf { it.left },
                rightEdges = lines.map { it.right },
                characterSize = lines.map { it.height }.sorted()[lines.size / 2].toDouble().coerceAtLeast(1.0),
            )
        }
    }

    private const val SENTENCE_END = "。！？｡"
    private const val NEVER_LAST = "、，をがはに「『（"
    private const val NEVER_FIRST = "、。，．」』）ー々ぁぃぅぇぉっゃゅょァィゥェォッャュョん"
    private const val PARTICLES = "のとでもへや"
    private val LIST_MARKER =
        Regex("""^(?:[・●○■□◆◇▶▷★☆※✓•►‣]|[①-⑳]|[-–—*]\s|[(（]?[0-9０-９]{1,2}[)）.．、]\D|第[0-9０-９一二三四五六七八九十]+[条章節])""")
}

private fun Char.isAsciiLetter() = this in 'a'..'z' || this in 'A'..'Z'

private fun Char.isAsciiWord() = isAsciiLetter() || this in '0'..'9' || this in ",.;:!?%)'\""
