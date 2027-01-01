package io.github.erstinn.kamomemo.core.ocr

import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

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
        val rules = seen.sorted().fold(emptyList<Float>()) { all, at -> if (all.isEmpty() || at - all.last() > SIDE * 2 * step) all + at else all }
            .filter { goesOn(picture, line, it) }
        // On squared paper, every character has a box of its own.
        val pitches = rules.zipWithNext { a, b -> (b - a) / line.thickness }.sorted()
        val isSquared = pitches.size > (if (line.isShort) 0 else 1) && pitches[pitches.size / 2] in SQUARE
        return if (isSquared) emptyList() else rules
    }

    /** A rule goes on above the line or below it. The stroke of a character does not. */
    private fun goesOn(picture: PixelSource, line: Slab, at: Float): Boolean {
        val tall = line.between(at - line.thickness, at + line.thickness).grownBy(0f, line.thickness)
        return listOf(0f, -0.5f, 0.5f).any { across ->
            val around = Strip.cut(picture, tall.narrowed(across * line.thickness, 1f))
            seenIn(around.pixels).any { abs(it + 0.5f - around.width / 2f) < CLOSE }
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

    /** The columns of a strip where there is a rule or an edge all the way down. */
    fun seenIn(strip: Pixels, least: Int = contrast(strip)): List<Int> {
        val width = strip.width
        val light = IntArray(width * Strip.HEIGHT) { Light.brightness(strip.colors[it]).toInt() }
        // For every column one bit per row: whether it is darker there than on both of its sides, brighter
        // than both, or between a dark and a bright one.
        val darker = IntArray(width)
        val brighter = IntArray(width)
        val rising = IntArray(width)
        val falling = IntArray(width)
        for (y in 0 until Strip.HEIGHT) for (x in SIDE until width - SIDE) {
            val here = light[y * width + x]
            val left = light[y * width + x - SIDE]
            val right = light[y * width + x + SIDE]
            val bit = 1 shl y
            if (min(left, right) - here >= least) darker[x] = darker[x] or bit
            if (here - max(left, right) >= least) brighter[x] = brighter[x] or bit
            if (right - left >= least) rising[x] = rising[x] or bit
            if (left - right >= least) falling[x] = falling[x] or bit
        }
        val seen = (LEANING until width - LEANING).filter { x -> listOf(darker, brighter, rising, falling).any { goesDown(it, x) } }

        // One rule is seen in several columns next to each other.
        val out = ArrayList<Int>()
        var first = 0
        for (i in seen.indices) if (i == seen.lastIndex || seen[i + 1] - seen[i] > SIDE * 2) {
            out += (seen[first] + seen[i]) / 2
            first = i + 1
        }
        return out
    }

    private fun goesDown(rows: IntArray, x: Int): Boolean {
        var near = 0
        for (dx in -LEANING..LEANING) near = near or rows[x + dx]
        if (near.countOneBits() < ENOUGH) return false
        return SLANTS.any { slant ->
            var through = 0
            for (dx in -LEANING..LEANING) through = through or (rows[x + dx] and slant[dx + LEANING])
            through.countOneBits() >= ENOUGH
        }
    }

    private const val FAINT = 8
    private const val SIDE = 3

    /** How far the ends of a strip have to overlap, because nothing is seen right at an edge. */
    private const val EDGE = 14
    private const val CLOSE = 4
    private const val ENOUGH = Strip.HEIGHT - 2
    private val SQUARE = 0.75f..1.4f

    /** In a photo, a rule is rarely quite at right angles to the text. For every slant, the rows that it has in each column. */
    private const val LEANING = 5
    private val SLANTS = (-LEANING..LEANING).map { slant ->
        IntArray(LEANING * 2 + 1).also { rows ->
            for (y in 0 until Strip.HEIGHT) {
                val dx = (slant * (y - (Strip.HEIGHT - 1) / 2f) / Strip.HEIGHT).roundToInt()
                rows[dx + LEANING] = rows[dx + LEANING] or (1 shl y)
            }
        }
    }
}
