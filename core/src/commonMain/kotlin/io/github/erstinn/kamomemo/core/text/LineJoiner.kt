package io.github.erstinn.kamomemo.core.text

import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min

/**
 * Turns the recogniser's lines back into paragraphs.
 *
 * A line that was wrapped runs to the right-hand margin; a line that ends on purpose usually stops
 * short of it. So two lines are joined when the first one is full and nothing about the two says
 * that something new starts there. On signs and packages every line can look full: there, the end
 * of the first line and the beginning of the second have to sound like one sentence. The result
 * has one paragraph per line of text, and every newline left in it is a real break.
 */
object LineJoiner {

    /** The lines of one column, by paragraph. */
    fun paragraphs(lines: List<OcrLine>): List<List<OcrLine>> {
        val column = Column.of(OcrBlock(lines))
        val out = mutableListOf(mutableListOf(lines.first()))
        for ((line, next) in lines.zipWithNext()) if (isWrapped(line, next, column, true)) out.last() += next else out += mutableListOf(next)
        return out
    }

    fun join(blocks: List<OcrBlock>): String {
        val groups = blocks.map { block -> block.copy(lines = block.lines.filter { it.text.isNotBlank() }) }.filter { it.lines.isNotEmpty() }
        val out = StringBuilder()
        var previous: OcrLine? = null
        var previousColumn: Column? = null

        for (block in groups) {
            val column = Column.of(block)
            for ((i, line) in block.lines.withIndex()) {
                val before = previous
                val beforeColumn = previousColumn
                if (before != null && beforeColumn != null) {
                    // The recogniser sometimes cuts one paragraph into several blocks.
                    val sameBlock = beforeColumn === column
                    val isApart = !sameBlock && (block.isCell || beforeColumn.isCell)
                    val shared = if (sameBlock) column else beforeColumn.mergedWith(column)
                    val goesOn = sameBlock && block.isOneName || !isApart && (shared != null && isWrapped(before, line, shared, sameBlock) ||
                        i == 0 && goesOnInNextColumn(before, beforeColumn, line, column))
                    if (goesOn) {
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

        if (endsSentence(text) || startsNewItem(nextText)) return false
        // Side by side: table cells or columns, not a wrapped line.
        val gap = next.top - line.bottom
        if (gap < -size * 0.5) return false
        // Entries of a menu are further apart than lines. But the last few characters of a sentence are no entry.
        val isEnding = nextText.length <= 3 && endsSentence(nextText)
        if (gap > size * (if (sameBlock && !isEnding) 1.25 else 1.6)) return false
        // A heading above body text.
        if (max(line.height, next.height) > min(line.height, next.height) * 1.5) return false
        // The next line starts a new, indented paragraph. Only the text of a list goes on below itself, not below its mark.
        val indent = next.left - line.left
        if (next.left - column.left > size * 0.7 && indent > size * 0.7 && !(startsNewItem(text) && indent < size * 2.2)) return false
        // Someone has finished speaking.
        if (text.last() in "」』" && (nextText[0] in "「『" || next.left - column.left > size * 0.5)) return false

        // Nobody ends a sentence on を or 、 even when there is room left on the line. But もの is a noun: things.
        if (text.last() in NEVER_LAST && !text.endsWith("もの") || nextText.first() in NEVER_FIRST) return true
        // One word in two parts.
        if (text.last() == '-' && nextText.first().isAsciiLetter()) return true
        // Paragraphs are further apart than the lines within them.
        if (column.usualPitch?.let { next.middle - line.middle > it + size * 0.3 } == true) return false
        // A whole sentence. Only a few words can still follow: ですが, ますので.
        if (POLITE_END.containsMatchIn(text) && nextText.first() !in "がかねよしのとけ") return false
        // A name, and below it how it is written abroad.
        if (isForeign(text) != isForeign(nextText) && !nextText.first().isHiragana() && text.last() !in "のてでとも") return false
        val isFull = column.right - line.right < size * 1.8
        if (isForeign(text) && isForeign(nextText)) return ' ' in text && (nextText.first().isLowerCase() || isFull && column.fullLines > 1 && line.width >= size * 15)

        // Words end in hiragana within a sentence. A row of kanji is more likely to be a label.
        val goesOn = text.last().let { it.isHiragana() || it in "…―" } || nextText.first().isHiragana() ||
            text.last().isAsciiLetter() && nextText.first().isAsciiLetter()
        // A speech bubble is narrow, and its lines end wherever it looks good. A newspaper is as narrow, but even.
        if (column.isVertical && column.width < size * 10 && !column.isNewspaper) return goesOn
        // Room for two more characters: whoever wrote this stopped here on purpose.
        if (!isFull) return false
        // Nobody wraps text into columns this narrow; these are labels.
        if (line.width < size * 6 && !column.isNewspaper) return text.last() in "てで"
        // The longest line always touches the margin it defines, so look for something that
        // tells a wrapped paragraph apart from a stack of labels or menu items.
        if (goesOn) return column.fullLines > 1 || text.last() in PARTICLES || sameBlock && line.width >= size * 8
        return column.isProse || line.width >= size * 15 && text.last() !in "）)】］]"
    }

    /** At the foot of a column a sentence goes on at the top of the next one. */
    private fun goesOnInNextColumn(line: OcrLine, column: Column, next: OcrLine, nextColumn: Column): Boolean {
        val size = column.characterSize
        if (column.isVertical != nextColumn.isVertical || abs(nextColumn.characterSize - size) > size * 0.25) return false
        if (nextColumn.left < column.right || nextColumn.top >= column.bottom) return false
        // Both have to be real columns of text, set to the same width.
        if (min(column.rightEdges.size, nextColumn.rightEdges.size) < 3) return false
        if (min(column.width, nextColumn.width) < max(size * 8, max(column.width, nextColumn.width) * 0.8)) return false
        if (column.right - line.right > size * 1.2 || next.left - nextColumn.left > size * 0.7) return false
        return !endsSentence(line.text.trim()) && !startsNewItem(next.text.trim())
    }

    internal fun endsSentence(text: String) = text.trimEnd('」', '』', '）', ')').lastOrNull().let { it == null || it in SENTENCE_END }

    private fun isForeign(text: String) = text.any { it.isAsciiLetter() } && text.none { it.isHiragana() || it.isKatakana() || it.isKanji() }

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

    internal fun startsNewItem(text: String) = LIST_MARKER.containsMatchIn(text)

    private class Column(
        val left: Int,
        val top: Int,
        val bottom: Int,
        val rightEdges: List<Int>,
        val characterSize: Double,
        val isVertical: Boolean,
        private val pitches: List<Int>,
        private val marks: Int,
        private val length: Int,
        val isCell: Boolean = false,
    ) {
        val right = rightEdges.max()
        val width get() = right - left

        val fullLines = rightEdges.count { right - it < characterSize * 1.8 }

        /** Sentences, not labels: three 、 or 。 in a hundred characters, or half as many in a long text. */
        val isProse = marks > 1 && marks * 100 >= length * (if (marks > 3) 1.5 else 3.0)
        val isNewspaper = isProse && rightEdges.size >= 5 && fullLines * 3 >= rightEdges.size * 2

        /** From one line to the next, if there are enough of them to tell. */
        val usualPitch = if (pitches.size < 3) null else pitches.sorted()[(pitches.size - 1) / 2]

        /** The combined column when two blocks are plausibly one paragraph, otherwise null. */
        fun mergedWith(other: Column): Column? {
            val size = min(characterSize, other.characterSize)
            if (isVertical != other.isVertical || max(characterSize, other.characterSize) > size * 1.3) return null
            // The first line of a paragraph is often indented by one character.
            if (abs(left - other.left) > size * 1.5) return null
            return Column(min(left, other.left), min(top, other.top), max(bottom, other.bottom), rightEdges + other.rightEdges, size, isVertical, pitches + other.pitches, marks + other.marks, length + other.length)
        }

        companion object {
            fun of(block: OcrBlock) = Column(
                left = block.lines.minOf { it.left },
                top = block.lines.minOf { it.top },
                bottom = block.lines.maxOf { it.bottom },
                rightEdges = block.lines.map { it.right },
                characterSize = block.lines.map { it.height }.sorted()[block.lines.size / 2].toDouble().coerceAtLeast(1.0),
                isVertical = block.isVertical,
                pitches = block.lines.zipWithNext { a, b -> b.middle - a.middle },
                marks = block.lines.sumOf { line -> line.text.count { it in "、。" } },
                length = block.lines.sumOf { it.text.length },
                isCell = block.isCell,
            )
        }
    }

    private const val SENTENCE_END = "。！？｡!?"
    private const val NEVER_LAST = "、，をがはにの「『（"
    private const val NEVER_FIRST = "、。，．」』）ー々ぁぃぅぇぉっゃゅょァィゥェォッャュョんン"
    private const val PARTICLES = "のとでもへや"
    private val POLITE_END = Regex("(?:です|ます|ません|ました|でした|ください|下さい|ましょう|でしょう)$")
    private val LIST_MARKER =
        Regex("""^(?:[・●○■□◆◇▶▷★☆※✓•►‣]|[①-⑳]|[-–—*]\s|[(（]?[0-9０-９]{1,2}[)）.．、]\D|第[0-9０-９一二三四五六七八九十]+[条章節])""")
}

private val OcrLine.middle get() = (top + bottom) / 2

private fun Char.isAsciiLetter() = this in 'a'..'z' || this in 'A'..'Z'

private fun Char.isAsciiWord() = isAsciiLetter() || this in '0'..'9' || this in ",.;:!?%)'\""
