package io.github.erstinn.kamomemo.core.ocr

import io.github.erstinn.kamomemo.core.text.LineJoiner
import io.github.erstinn.kamomemo.core.text.OcrBlock
import io.github.erstinn.kamomemo.core.text.OcrLine
import io.github.erstinn.kamomemo.core.text.ReadingOrder
import io.github.erstinn.kamomemo.core.text.isHiragana
import io.github.erstinn.kamomemo.core.text.isJapanese
import io.github.erstinn.kamomemo.core.text.isKanji
import io.github.erstinn.kamomemo.core.text.isKatakana
import io.github.erstinn.kamomemo.core.text.widenPunctuation
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.math.sin

/** How the text on a page runs, or that the page itself shall tell. */
enum class Orientation { AUTO, HORIZONTAL, VERTICAL }

/** One line of text, where it is and what it says. */
class TextLine(val place: Slab, val characters: List<ReadCharacter>) {
    val sureness = LineReader.sureness(characters)

    /** Whether one cannot tell from the line alone if it is horizontal or vertical. */
    val isShort get() = place.isShort || characters.size == 1

    /**
     * The network likes to put a space after punctuation, and leaves out others. Next to a Japanese
     * character there is a space where one can see it on the page, and nowhere else.
     */
    val text = buildString {
        val printed = characters.filter { it.text.isNotBlank() }
        val steps = printed.zipWithNext { a, b -> (b.at - a.at) * place.length }.sorted()
        val wide = if (steps.size < 4) place.thickness * 2f else max(place.thickness * 1.4f, steps[steps.size / 2] * 1.6f)
        var previous: ReadCharacter? = null
        var blank = false
        for (character in characters) {
            if (character.text.isBlank()) {
                blank = true
                continue
            }
            previous?.let {
                val japanese = it.text.last().isJapanese() || character.text[0].isJapanese()
                if (if (japanese) (character.at - it.at) * place.length > wide else blank) append(' ')
            }
            append(character.text)
            previous = character
            blank = false
        }
    }.widenPunctuation()

    fun without(first: Int) = TextLine(place, characters.drop(first))

    /** The characters as lines of their own, each as large as they are far apart. */
    fun apart(): List<TextLine> {
        val printed = characters.filter { it.text.isNotBlank() }
        val size = place.length / printed.size
        return printed.map { character ->
            val along = (character.at - 0.5f) * place.length
            val x = place.x + along * cos(place.angle)
            val y = place.y + along * sin(place.angle)
            TextLine(Slab(x, y, size, size, place.angle), listOf(character.copy(at = 0.5f)))
        }
    }
}

/** A page that has been read, in the order in which one reads it. */
class Page(
    /** One paragraph per line. */
    val text: String,
    /** The lines behind [text], in the same order. */
    val lines: List<TextLine> = emptyList(),
    /** Readings printed next to kanji. They are not part of the text. */
    val furigana: List<TextLine> = emptyList(),
    val isVertical: Boolean = false,
) {
    /** What was read at each place of [text]. Null for a line break, and where the text is all there is. */
    val characters: List<ReadCharacter?> by lazy {
        val read = lines.flatMap { it.characters }.filter { it.text.isNotBlank() }
        val out = arrayOfNulls<ReadCharacter>(text.length)
        var next = 0
        for (i in text.indices) {
            if (text[i].isWhitespace()) continue
            // Between the two, signs were widened, and rows of dots and some hyphens taken out.
            val found = (next until min(read.size, next + 4)).firstOrNull { isSame(read[it].text[0], text[i]) } ?: continue
            out[i] = read[found]
            next = found + 1
            if (text[i] == '…') while (next < read.size && read[next].text == ".") next++
        }
        out.asList()
    }

    private fun isSame(read: Char, char: Char) = read == char || read + ('！' - '!') == char || read == '.' && char == '…'
}

/** Finds out which lines belong together and which comes first. */
object PageLayout {

    fun arrange(found: List<TextLine>, orientation: Orientation = Orientation.AUTO): Page {
        val vertical = when (orientation) {
            Orientation.AUTO -> found.isMostlyVertical()
            else -> orientation == Orientation.VERTICAL
        }
        if (found.isEmpty()) return Page("", isVertical = vertical)

        val placed = Paper(found).lay(found, vertical, isCertain = orientation != Orientation.AUTO)
        // The user's choice settles doubts. If all lines clearly run the other way, it is not meant for this page,
        // or the photo lies on its side.
        val long = placed.filter { it.length > it.size * 2 }
        val asChosen = long.filter { it.vertical == vertical }
        if (orientation != Orientation.AUTO && asChosen.sumOf { it.text.length } * 10 < long.sumOf { it.text.length }) return arrange(found)
        val furigana = placed.filter { small -> placed.any { small.isFuriganaOf(it) } }.toSet()
        val lines = joinPieces(placed - furigana).let { all -> all.map { it.sizedLike(it.lineBefore(all)) } }

        // Vertical text is laid out like horizontal text on a page that is turned by a quarter:
        // the first line is the one on the right, and the page's upper half is its left column.
        val blocks = lines.groupBy { it.vertical }.flatMap { (_, alike) ->
            val byLine = alike.associateBy { it.asLine() }
            ReadingOrder.groups(byLine.keys.toList()).map { group -> group.map { byLine.getValue(it) } }
        }
        val areas = blocks.associateBy { OcrBlock(listOf(it.area(vertical))) }
        val ordered = ReadingOrder.order(areas.keys.toList()).map { areas.getValue(it) }
        val text = LineJoiner.join(ordered.map { block -> OcrBlock(block.map { it.asLine() }, block[0].vertical) })
        return Page(text, ordered.flatten().flatMap { it.lines }, furigana.flatMap { it.lines }, vertical)
    }

    private fun List<TextLine>.isMostlyVertical(): Boolean =
        filter { !it.isShort }.sumOf { if (it.place.isVertical) it.characters.size else -it.characters.size } > 0

    /** The finder splits a line at a wide space or a change of size. */
    private fun joinPieces(lines: List<Flat>): List<Flat> {
        val out = ArrayList<Flat>()
        for (line in lines.sortedBy { it.start }) {
            val before = out.filter { it.isContinuedBy(line) && !isGutter(it, line, lines) }.minByOrNull { abs(line.start - it.end) }
            if (before == null) out += line else out[out.indexOf(before)] = before + line
        }
        return out
    }

    /** Whether the lines next to these two also end and begin here, and none goes on across the gap. */
    private fun isGutter(line: Flat, next: Flat, all: List<Flat>): Boolean {
        val middle = (line.end + next.start) / 2
        val size = min(line.size, next.size)
        // On squared paper, all characters end where the next ones begin.
        if (next.start - line.end < size * 0.25f) return false
        val near = all.filter {
            it !== line && it !== next && it.vertical == line.vertical && it.size in size * 0.7f..size * 1.4f &&
                abs((it.top + it.bottom) - (line.top + line.bottom)) / 2 < size * 5
        }
        if (near.any { it.start < middle - size && it.end > middle + size }) return false
        return near.any { abs(it.end - line.end) < size * 1.5f } && near.any { abs(it.start - next.start) < size * 1.5f }
    }

    private fun List<Flat>.area(vertical: Boolean): OcrLine {
        val boxes = map { it.box(vertical) }
        return OcrLine("", boxes.minOf { it.left }, boxes.minOf { it.top }, boxes.maxOf { it.right }, boxes.maxOf { it.bottom })
    }
}

/** A line on a page that has been laid flat: [start] and [end] along it, [top] and [bottom] across. */
private class Flat(
    val lines: List<TextLine>,
    val vertical: Boolean,
    val start: Float,
    val end: Float,
    val top: Float,
    val bottom: Float,
) {
    val size get() = bottom - top
    val length get() = end - start
    val text = lines.joinToString("") { it.text }

    fun asLine() = OcrLine(text, start.roundToInt(), top.roundToInt(), end.roundToInt(), bottom.roundToInt())

    /** The same place, for someone who reads this page's main text. */
    fun box(pageIsVertical: Boolean): OcrLine {
        val (left, right, up, down) = when {
            vertical == pageIsVertical -> listOf(start, end, top, bottom)
            // From x to the right and y down, to y and -x, or the other way round.
            pageIsVertical -> listOf(top, bottom, -end, -start)
            else -> listOf(-bottom, -top, start, end)
        }
        return OcrLine(text, left.roundToInt(), up.roundToInt(), right.roundToInt(), down.roundToInt())
    }

    /** Both as one line. Where they overlap, the same character may have been read twice. */
    operator fun plus(next: Flat): Flat {
        val twice = end - next.start > min(size, next.size) * 0.3f && text.last() == next.text.first()
        val lines = if (twice) lines + next.lines.first().without(1) + next.lines.drop(1) else lines + next.lines
        return Flat(lines, vertical, min(start, next.start), max(end, next.end), min(top, next.top), max(bottom, next.bottom))
    }

    /** Whether [next] is the rest of this line, with a gap of at most [widest] characters. */
    fun isContinuedBy(next: Flat, widest: Float = 0.9f): Boolean {
        if (vertical != next.vertical) return false
        val small = min(size, next.size)
        val large = max(size, next.size)
        if (abs((top + bottom) - (next.top + next.bottom)) / 2 > large * 0.35f) return false
        if (large > small * 1.6f && next.length > next.size * 1.6f) return false
        return next.start - end in -large * 0.9f..large * widest
    }

    /** For the last few characters of a paragraph, the line that they belong to. */
    fun lineBefore(all: List<Flat>): Flat? {
        if (text.length > 3 || text.last() !in "。！？」』") return null
        return all.filter { it.vertical == vertical && it.length > it.size * 4 && abs(it.start - start) < it.size * 2 && top - it.bottom in -it.size * 0.5f..it.size * 1.5f }
            .minByOrNull { abs(top - it.bottom) }
    }

    /** The finder leaves so much room around a few characters that they seem to be larger than the others. */
    fun sizedLike(line: Flat?): Flat {
        if (line == null || size !in line.size * 0.6f..line.size * 1.8f) return this
        val middle = (top + bottom) / 2
        return Flat(lines, vertical, start, end, middle - line.size / 2, middle + line.size / 2)
    }

    fun distanceTo(other: Flat): Float =
        max(0f, max(start - other.end, other.start - end)) + max(0f, max(top - other.bottom, other.top - bottom))

    /** Small kana right above a line, or to the right of a vertical one, next to its kanji. */
    fun isFuriganaOf(line: Flat): Boolean {
        if (line === this || vertical != line.vertical || size > line.size * 0.8f) return false
        val gap = line.top - bottom
        if (gap < -max(size * 0.7f, line.size * 0.3f) || gap > size * 0.6f) return false
        if (min(end, line.end) - max(start, line.start) < length * 0.6f) return false
        val isTiny = size < line.size * 0.62f
        // Tiny furigana can look like anything.
        if (isTiny && text.length <= 2) return true
        // But a full stop means that this is the end of a paragraph.
        if (!isTiny && text.last() in "。、！？」』…") return false
        val letters = text.filter { it.isLetter() }
        return letters.isNotEmpty() && letters.all { it.isHiragana() || it.isKatakana() } && line.hasKanji(start - size, end + size)
    }

    private fun hasKanji(from: Float, to: Float) = lines.any { line ->
        line.characters.any { it.text[0].isKanji() && start + it.at * length in from..to }
    }
}

/**
 * The page, straightened. In a photo taken from an angle, lines that are parallel on paper run
 * apart, so how much a place has to move depends on where it is.
 */
private class Paper(lines: List<TextLine>) {
    private val tilt: Float
    private val bending: Map<Boolean, Bending>

    init {
        val long = lines.map { it.place }.filter { it.length > it.thickness * 4 }
        var rest = long.sumOf { it.length.toDouble() } / 2
        tilt = long.sortedBy { it.tilt }.firstOrNull { rest -= it.length; rest <= 0 }?.tilt ?: 0f
        bending = listOf(false, true).associateWith { vertical ->
            Bending.of(long.filter { it.isVertical == vertical }.map { Bending.Sample(along(it, vertical), across(it, vertical), it.tilt - tilt, it.length) })
        }
    }

    private val Slab.tilt get() = if (isVertical) angle - (PI / 2).toFloat() else angle
    private fun x(place: Slab) = place.x * cos(tilt) + place.y * sin(tilt)
    private fun y(place: Slab) = place.y * cos(tilt) - place.x * sin(tilt)
    private fun along(place: Slab, vertical: Boolean) = if (vertical) y(place) else x(place)
    private fun across(place: Slab, vertical: Boolean) = if (vertical) -x(place) else y(place)

    private fun lay(line: TextLine, vertical: Boolean): Flat {
        val place = line.place
        val u = along(place, vertical)
        val v = across(place, vertical).let { it - bending.getValue(vertical).at(u, it) }
        val length = if (place.isVertical == vertical) place.length else place.thickness
        val size = if (place.isVertical == vertical) place.thickness else place.length
        return Flat(listOf(line), vertical, u - length / 2, u + length / 2, v - size / 2, v + size / 2)
    }

    fun lay(lines: List<TextLine>, mostlyVertical: Boolean, isCertain: Boolean): List<Flat> {
        val long = lines.filter { !it.isShort }.map { lay(it, it.place.isVertical) }
        val crossing = long.filter { if (isCertain) it.vertical != mostlyVertical && isInGrid(it, long) else isAcross(it, long) }.toSet()
        val certain = long - crossing
        val short = lines.filter { it.isShort } + crossing.flatMap { it.lines[0].apart() }
            .filter { one -> long.none { it !in crossing && it.lines[0].place.covers(one.place) && one.text in it.text } }
        return certain + short.map { line ->
            val either = listOf(true, false).associateWith { lay(line, it) }
            fun me(besides: Flat) = either.getValue(besides.vertical)
            val neighbour = certain.firstOrNull { me(it).isContinuedBy(it) || it.isContinuedBy(me(it)) }
                ?: certain.minByOrNull { me(it).distanceTo(it) }?.takeIf { me(it).distanceTo(it) < it.size * 3 }
            either.getValue(if (isCertain || neighbour == null) mostlyVertical else neighbour.vertical)
        }
    }

    /**
     * Where characters are as far apart in one direction as in the other, the finder can take the
     * first characters of some columns for a line. Then the columns go on from its characters.
     */
    private fun isAcross(line: Flat, all: List<Flat>): Boolean {
        val count = line.lines[0].characters.size
        if (count > 5) return false
        val others = all.filter { it.vertical != line.vertical && it.lines[0].characters.size > count && it.size in line.size * 0.7f..line.size * 1.4f }
        return others.isNotEmpty() && line.lines[0].apart().map { lay(it, !line.vertical) }.any { character ->
            others.any { character.isContinuedBy(it, 0.3f) || it.isContinuedBy(character, 0.3f) }
        }
    }

    /** Whether the characters also form lines the other way, which is the right one if the user says so. */
    private fun isInGrid(line: Flat, all: List<Flat>): Boolean {
        val others = all.filter { it !== line }.flatMap { if (it.vertical == line.vertical) it.lines[0].apart().map { one -> lay(one, !line.vertical) } else listOf(it) }
        val characters = line.lines[0].apart().map { lay(it, !line.vertical) }
        return characters.count { me -> others.any { me.isContinuedBy(it, 0.2f) || it.isContinuedBy(me, 0.2f) } } * 2 >= characters.size
    }
}

/** How far lines run off straight ones: a slope that changes evenly from place to place. */
private class Bending(private val u0: Float, private val v0: Float, private val all: Double, private val alongV: Double, private val alongU: Double) {
    class Sample(val u: Float, val v: Float, val slope: Float, val weight: Float)

    fun at(u: Float, v: Float): Float {
        val du = (u - u0).toDouble()
        return (du * (all + alongV * (v - v0) + alongU * du / 2)).toFloat()
    }

    companion object {
        private val NONE = Bending(0f, 0f, 0.0, 0.0, 0.0)

        /** The best fit, leaning towards an even slope when there is little to go by. */
        fun of(samples: List<Sample>): Bending {
            if (samples.size < 4) return NONE
            val total = samples.sumOf { it.weight.toDouble() }
            val u0 = samples.sumOf { it.u.toDouble() * it.weight } / total
            val v0 = samples.sumOf { it.v.toDouble() * it.weight } / total
            val mean = samples.sumOf { it.slope.toDouble() * it.weight } / total
            var uu = 0.0
            var vv = 0.0
            var uv = 0.0
            var us = 0.0
            var vs = 0.0
            for (sample in samples) {
                val u = sample.u - u0
                val v = sample.v - v0
                val slope = sample.slope - mean
                uu += u * u * sample.weight
                vv += v * v * sample.weight
                uv += u * v * sample.weight
                us += u * slope * sample.weight
                vs += v * slope * sample.weight
            }
            val calm = (uu + vv) * 0.02 + 1
            uu += calm
            vv += calm
            val determinant = uu * vv - uv * uv
            return Bending(u0.toFloat(), v0.toFloat(), mean, (vs * uu - us * uv) / determinant, (us * vv - vs * uv) / determinant)
        }
    }
}
