package io.github.erstinn.kamomemo.core.ocr

import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin

/**
 * In vertical text, two or three digits often stand side by side in the place of one character, as in
 * 12月31日. The network has only learned one character below the other and sees just one of the digits.
 * So such a place is cut out by itself and read from left to right.
 */
class Upright(private val reader: LineReader) {

    /** The [line] that was read at [place], with all of the digits. [strip] is what it was read from. */
    fun completed(line: List<ReadCharacter>, source: PixelSource, place: Slab, strip: Strip): List<ReadCharacter> {
        if (!place.isVertical) return line
        val out = ArrayList<ReadCharacter>()
        var i = 0
        while (i < line.size) {
            // One of the digits may have been read twice.
            var end = i + 1
            if (line[i].text in SEEN) while (end < line.size && line[end].text in SEEN && (line[end].at - line[i].at) * strip.width < Strip.EM * 0.6f) end++
            val here = line.subList(i, end)
            val mayBeSeveral = line[i].text in SEEN || line[i].sureness < DOUBTFUL
            val cell = if (mayBeSeveral) cellOf(here, strip) else null
            val several = cell?.let { sideBySide(here, it, source, place, strip) }
            out += several ?: here
            i = end
            // Or both were read, one after the other.
            if (several != null) while (i < line.size && line[i].text in SEEN && line[i].at * strip.width < cell.middle + cell.along / 2f + 2) i++
        }
        return out
    }

    /** Where some digits are, if there is room for more than one side by side. */
    private fun cellOf(seen: List<ReadCharacter>, strip: Strip) =
        strip.cellAround((seen.first().at + seen.last().at) / 2 * strip.width)?.takeIf { it.across >= Strip.EM * WIDE && it.along <= Strip.EM * LONG }

    private fun sideBySide(seen: List<ReadCharacter>, cell: Strip.Cell, source: PixelSource, place: Slab, strip: Strip): List<ReadCharacter>? {
        val step = place.thickness / Strip.HEIGHT
        val along = (cell.middle - strip.width / 2f) * step
        val across = place.bendAt(cell.middle * step)
        val upright = Slab(
            place.x + along * cos(place.angle) - across * sin(place.angle),
            place.y + along * sin(place.angle) + across * cos(place.angle),
            length = place.thickness, thickness = cell.along * step * MARGIN, angle = place.angle - PI.toFloat() / 2,
        )
        val read = reader.read(Strip.cut(source, upright), tightly = true)
        if (read.size !in 2..3 || LineReader.sureness(read) < if (seen[0].text in SEEN) DOUBTFUL else SURE) return null
        val characters = when {
            // Two strokes can be anything.
            seen[0].text !in SEEN && read.all { it.text == "1" } -> return null
            seen.any { it.text in MARKS } -> read.map { it.copy(text = LIKE_MARKS[it.text] ?: return null) }
            read.all { it.text[0].isDigit() } || read.all { it.text in MARKS } -> read
            else -> return null
        }
        return characters.map { it.copy(at = (seen.first().at + seen.last().at) / 2) }
    }

    private companion object {
        const val DOUBTFUL = 0.8f
        const val SURE = 0.9f
        const val WIDE = 0.55f
        const val LONG = 1.3f
        const val MARGIN = 1.3f
        val MARKS = setOf("!", "?", "！", "？")
        val SEEN = MARKS + (0..9).map { "$it" }

        /** Next to an exclamation mark, a 1 is another one. */
        val LIKE_MARKS = MARKS.associateWith { it } + mapOf("1" to "!", "l" to "!", "I" to "!", "2" to "?", "7" to "?")
    }
}
