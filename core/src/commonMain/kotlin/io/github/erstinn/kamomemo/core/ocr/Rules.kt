package io.github.erstinn.kamomemo.core.ocr

import kotlin.math.abs
import kotlin.math.floor
import kotlin.math.max
import kotlin.math.min

/** Finds the ruled lines of tables and the edges of boxes, which keep one text apart from the next. */
internal object Rules {

    /**
     * Where rules cross a line of text, or stand up to one character before or behind it, measured from its
     * start. [strip] is the line, cut out of the [picture].
     */
    fun across(picture: PixelSource, line: Slab, strip: Strip): List<Float> {
        val step = line.thickness / Strip.HEIGHT
        val least = contrast(strip.pixels)
        fun around(from: Float) = seenIn(Strip.cut(picture, line.between(from, from + line.thickness + EDGE * step)).pixels, least).map { from + (it + 0.5f) * step }
        val seen = around(-line.thickness) + seenIn(strip.pixels, least).map { (it + 0.5f) * step } + around(line.length - EDGE * step)
        val rules = (seen.filter { goesOn(picture, line, it, listOf(0f, -0.5f, 0.5f)) } + ending(picture, line, strip.pixels, least)).sorted()
            .fold(emptyList<Float>()) { all, at -> if (all.isEmpty() || at - all.last() > SIDE * 2 * step) all + at else all }
        // On squared paper, every character has a box of its own.
        val pitches = rules.zipWithNext { a, b -> (b - a) / line.thickness }.sorted()
        val isSquared = pitches.size > (if (line.isShort) 0 else 1) && pitches[pitches.size / 2] in SQUARE
        return if (isSquared) emptyList() else rules
    }

    /** A rule goes on above the line or below it. The stroke of a character does not. [sides] is how far up or down to look. */
    private fun goesOn(picture: PixelSource, line: Slab, at: Float, sides: List<Float>, kinds: List<Kind> = Kind.entries): Boolean {
        val tall = line.between(at - line.thickness, at + line.thickness).grownBy(0f, line.thickness)
        return sides.any { across ->
            val around = Strip.cut(picture, tall.narrowed(across * line.thickness, 1f))
            seenIn(around.pixels, kinds = kinds).any { abs(it + 0.5f - around.width / 2f) < CLOSE }
        }
    }

    /**
     * The rule between two tiers of a page or two columns of a table ends with the print of the outermost line,
     * and there is some room around that. It has to have the color of the print, because in even columns the gaps
     * between the characters go on from line to line.
     */
    private fun ending(picture: PixelSource, line: Slab, strip: Pixels, least: Int): List<Float> {
        val light = strip.colors.map { Light.brightness(it) }.sorted()
        val ink = listOf(if (light.average() < light[light.size / 2]) Kind.DARKER else Kind.BRIGHTER)
        return listOf(UPPER to -1f, LOWER to 1f).flatMap { (rows, side) ->
            seenIn(strip, least, rows, ink).map { (it + 0.5f) * line.thickness / Strip.HEIGHT }.filter { goesOn(picture, line, it, listOf(side), ink) }
        }
    }

    /** By how much a rule has to be darker or brighter than what is next to it. */
    private fun contrast(strip: Pixels): Int {
        val counts = IntArray(256)
        strip.colors.forEach { counts[Light.brightness(it).toInt()]++ }
        fun level(share: Float): Int {
            var rest = strip.colors.size * share
            return counts.indices.first { rest -= counts[it]; rest < 0 }
        }
        return max(FAINT, (level(0.97f) - level(0.03f)) / 8)
    }

    /** What a rule or an edge is like, compared with what is to the left and to the right of it. */
    private enum class Kind { DARKER, BRIGHTER, RISING, FALLING }

    /** The columns of a strip where there is a rule or an edge all the way down, or in those [rows], one bit for each. */
    private fun seenIn(strip: Pixels, least: Int = contrast(strip), rows: Int = ALL, kinds: List<Kind> = Kind.entries): List<Int> {
        val width = strip.width
        val light = IntArray(width * Strip.HEIGHT) { Light.brightness(strip.colors[it]).toInt() }
        // For every kind and column one bit per row.
        val bits = List(Kind.entries.size) { IntArray(width) }
        for (y in 0 until Strip.HEIGHT) for (x in SIDE until width - SIDE) {
            val here = light[y * width + x]
            val left = light[y * width + x - SIDE]
            val right = light[y * width + x + SIDE]
            fun put(kind: Kind) { bits[kind.ordinal][x] = bits[kind.ordinal][x] or (1 shl y) }
            if (min(left, right) - here >= least) put(Kind.DARKER)
            if (here - max(left, right) >= least) put(Kind.BRIGHTER)
            if (right - left >= least) put(Kind.RISING)
            if (left - right >= least) put(Kind.FALLING)
        }
        val slants = if (kinds.size == 1) SLANTS + BETWEEN else SLANTS
        val seen = (LEANING until width - LEANING).filter { x -> kinds.any { goesDown(bits[it.ordinal], x, rows, slants) } }

        // One rule is seen in several columns next to each other.
        val out = ArrayList<Int>()
        var first = 0
        for (i in seen.indices) if (i == seen.lastIndex || seen[i + 1] - seen[i] > SIDE * 2) {
            out += (seen[first] + seen[i]) / 2
            first = i + 1
        }
        return out
    }

    private fun goesDown(seen: IntArray, x: Int, rows: Int, slants: List<IntArray>): Boolean {
        val enough = rows.countOneBits() - 2
        var near = 0
        for (dx in -LEANING..LEANING) near = near or seen[x + dx]
        if ((near and rows).countOneBits() < enough) return false
        return slants.any { slant ->
            var through = 0
            for (dx in -LEANING..LEANING) through = through or (seen[x + dx] and slant[dx + LEANING])
            (through and rows).countOneBits() >= enough
        }
    }

    private const val FAINT = 8
    private const val SIDE = 3

    /** How far the ends of a strip have to overlap, because nothing is seen right at an edge. */
    private const val EDGE = 14
    private const val CLOSE = 4

    /** Rows of a strip: every one, and without the last or the first quarter. */
    private const val ALL = -1 ushr (Int.SIZE_BITS - Strip.HEIGHT)
    private const val UPPER = ALL ushr Strip.HEIGHT / 4
    private const val LOWER = ALL and (ALL shl Strip.HEIGHT / 4)
    private val SQUARE = 0.75f..1.4f

    /** In a photo, a rule is rarely quite at right angles to the text. For every slant, the rows that it has in each column. */
    private const val LEANING = 5
    private val SLANTS = slants(0.5f)

    /** The same half a column further on. With them, the stem of a 4 would pass for the edge of a box. */
    private val BETWEEN = slants(0f)

    private fun slants(offset: Float) = (-LEANING..LEANING).map { slant ->
        IntArray(LEANING * 2 + 1).also { rows ->
            for (y in 0 until Strip.HEIGHT) {
                val dx = floor(slant * (y - (Strip.HEIGHT - 1) / 2f) / Strip.HEIGHT + offset).toInt()
                rows[dx + LEANING] = rows[dx + LEANING] or (1 shl y)
            }
        }
    }
}
