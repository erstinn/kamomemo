package io.github.erstinn.kamomemo.core.ocr

import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.math.sin

/**
 * Finds the lines of text in a picture, horizontal, vertical or tilted.
 *
 * The network paints a map of the picture that is bright along the middle of each line. Each
 * bright patch becomes one line. Pictures with small print are looked at a second time, larger and
 * in overlapping tiles; the tiles' maps are put together before anything is made of them, so no
 * line is cut or found twice.
 */
class LineFinder(private val network: Network) {

    /** [onTile] is called before each tile, and may throw to stop. */
    fun find(picture: PixelSource, onTile: () -> Unit = {}): List<Slab> {
        val longest = max(picture.width, picture.height)
        val scale = min(1f, FIRST_LOOK.toFloat() / longest)
        val lines = find(picture, scale, onTile)
        val small = lines.filter { it.thickness * scale < SMALL_PRINT && !it.isFurigana(lines) }
        if (small.size < max(FEW, lines.size / 8)) return lines
        val closer = minOf(LARGEST, COMFORTABLE / small.map { it.thickness }.average().toFloat(), CLOSEST_LOOK.toFloat() / longest)
        return if (closer < scale * 1.2f) lines else together(lines, find(picture, closer, onTile))
    }

    /** They are always small, and nobody misses them. */
    private fun Slab.isFurigana(lines: List<Slab>) =
        lines.any { it.thickness > thickness * 1.5f && it.length > length && it.sized(it.length, it.thickness + thickness * 2).covers(this) }

    /**
     * From far away, several lines of small print can look like one thick line. From close by, large letters
     * fall apart, and the numbers in a table seem to form columns. So of all the lines that were found in one
     * place the longest counts, unless it is really several lines next to each other.
     */
    private fun together(first: List<Slab>, closer: List<Slab>): List<Slab> {
        val found = first.filter { !it.isMadeOf(closer) }.map { it to it.length * 1.15f } + closer.filter { !it.isMadeOf(first) }.map { it to it.length }
        val out = ArrayList<Slab>()
        for ((line, _) in found.sortedByDescending { it.second }) if (line.shareWithin(out) < 0.5f) out += line
        return out
    }

    /** Whether there are lines in this one's place that are thinner or run across it. */
    private fun Slab.isMadeOf(others: List<Slab>): Boolean {
        val parts = others.filter { (it.thickness < thickness * 0.65f || it.length > it.thickness * 1.25f && abs(cos(it.angle - angle)) < 0.5f) && covers(it) }
        return parts.size > 1 && shareWithin(parts) > 0.25f
    }

    private fun find(picture: PixelSource, scale: Float, onTile: () -> Unit): List<Slab> {
        val width = max(1, (picture.width * scale).roundToInt())
        val height = max(1, (picture.height * scale).roundToInt())
        val map = LineMap(width, height)
        for (y in tiles(height)) for (x in tiles(width)) {
            onTile()
            look(picture, map, x, y, scale)
        }
        return map.lines().map { it.times(1 / scale) }
    }

    private fun tiles(size: Int): List<IntRange> {
        if (size <= TILE) return listOf(0 until size)
        val count = ceil((size - OVERLAP).toFloat() / (TILE - OVERLAP)).toInt()
        val step = (size - TILE).toFloat() / (count - 1)
        return List(count) { (it * step).roundToInt().let { from -> from until from + TILE } }
    }

    private fun look(picture: PixelSource, map: LineMap, x: IntRange, y: IntRange, scale: Float) {
        val left = (x.first / scale).toInt()
        val top = (y.first / scale).toInt()
        val right = min(picture.width, ceil((x.last + 1) / scale).toInt())
        val bottom = min(picture.height, ceil((y.last + 1) / scale).toInt())
        // The network halves its picture five times over.
        val width = max(1, ((x.last - x.first + 1) / 32f).roundToInt()) * 32
        val height = max(1, ((y.last - y.first + 1) / 32f).roundToInt()) * 32
        var tile = picture.resized(left, top, right - left, bottom - top, width, height)
        // In the dark, noise hides the lines from the network. By day it does better without help.
        if (Light.on(tile, LIGHT_CELL).darkest < DIM) tile = tile.smooth().let { Light.on(it, LIGHT_CELL).even(it) }
        val seen = network.run(tile.layers(redFirst = false) { value, layer -> (value / 255f - MEAN[layer]) / SPREAD[layer] }, intArrayOf(1, 3, height, width))[0]
        map.add(seen, width, height, x, y)
    }

    private companion object {
        const val FIRST_LOOK = 1280
        const val CLOSEST_LOOK = 2560

        /** Nothing is gained by blowing up a picture further. */
        const val LARGEST = 2f
        const val TILE = 1280
        const val OVERLAP = 160
        const val LIGHT_CELL = 32
        const val DIM = 90f
        const val SMALL_PRINT = 18f
        const val COMFORTABLE = 27f

        /** So many lines of small print are worth a second look. */
        const val FEW = 4
        val MEAN = floatArrayOf(0.485f, 0.456f, 0.406f)
        val SPREAD = floatArrayOf(0.229f, 0.224f, 0.225f)
    }
}

/** How much each spot looks like the middle of a line, from 0 to 255. */
internal class LineMap(private val width: Int, private val height: Int) {
    private val values = ByteArray(width * height)

    /** Puts in what was seen in one tile. Where tiles overlap, the surer one counts. */
    fun add(seen: FloatArray, seenWidth: Int, seenHeight: Int, x: IntRange, y: IntRange) {
        val across = (x.last - x.first + 1).toFloat()
        val down = (y.last - y.first + 1).toFloat()
        for (row in y) {
            val from = min(seenHeight - 1, ((row - y.first + 0.5f) * seenHeight / down).toInt()) * seenWidth
            for (column in x) {
                val value = (seen[from + min(seenWidth - 1, ((column - x.first + 0.5f) * seenWidth / across).toInt())] * 255).toInt()
                val i = row * width + column
                if (value > at(i)) values[i] = value.toByte()
            }
        }
    }

    private fun at(i: Int) = values[i].toInt() and 0xFF

    /** Turns each bright patch into a line. Uses up the map. */
    fun lines(): List<Slab> {
        val patches = values.indices.mapNotNull { start -> if (at(start) > BRIGHT) patch(start) else null }
        // A single character can fit best into a box that is turned by 45°. The longer lines know better.
        val long = patches.filter { it.isSure }.map { it.box }.filter { it.length > it.thickness * 3 }
        val usual = long.sortedBy { it.angle.tilt() }.let { sorted ->
            var rest = sorted.sumOf { it.length.toDouble() } / 2
            sorted.firstOrNull { rest -= it.length; rest <= 0 }?.angle?.tilt() ?: 0f
        }
        val out = ArrayList<Slab>()
        for (patch in patches.sortedByDescending { it.box.length }) {
            if (patch.box.length > patch.box.thickness * 3) {
                if (patch.isSure) out += patch.box.grown()
                continue
            }
            val near = long.filter { line -> line.length > patch.box.length }
                .minByOrNull { line -> distance(line, patch.box) }
                ?.takeIf { distance(it, patch.box) < it.thickness * 8 }
            val box = patch.hull.box(near?.angle?.tilt() ?: usual).grown()
            // The last word of a paragraph, alone on its line, shows badly. It is as large as the rest.
            val size = near?.grown()?.thickness?.takeIf { distance(near, box) in it * 0.7f..it * 2f }
            when {
                !patch.isSure -> if (size != null && out.none { it.covers(box) }) out += box.sized(size, size)
                size != null && box.thickness in size * 0.75f..size * 1.6f -> out += box.sized(box.length, if (box.isVertical == near.isVertical) size else box.thickness)
                else -> out += box
            }
        }
        return out
    }

    private fun distance(line: Slab, box: Slab): Float {
        val dx = box.x - line.x
        val dy = box.y - line.y
        val along = abs(dx * cos(line.angle) + dy * sin(line.angle))
        val across = abs(dy * cos(line.angle) - dx * sin(line.angle))
        return max(0f, along - line.length / 2) + across
    }

    private class Patch(val hull: Hull, val box: Slab, val isSure: Boolean)

    /** The pixels of the patch at hand. It grows when a patch is larger than any before. */
    private var stack = IntArray(1 shl 14)

    private fun patch(start: Int): Patch? {
        // Collects the patch at the front of the stack while working through it.
        var size = 1
        var next = 0
        var sum = 0L
        stack[0] = start
        sum += at(start)
        values[start] = 0
        while (next < size) {
            val i = stack[next++]
            val column = i % width
            for (dy in -width..width step width) {
                val row = i + dy
                if (row < 0 || row >= values.size) continue
                for (dx in -1..1) {
                    if (column + dx !in 0 until width) continue
                    val j = row + dx
                    if (at(j) <= BRIGHT) continue
                    sum += at(j)
                    values[j] = 0
                    if (size == stack.size) stack = stack.copyOf(size * 2)
                    stack[size++] = j
                }
            }
        }
        if (size < 6) return null
        val firsts = HashMap<Int, IntArray>()
        for (k in 0 until size) {
            val x = stack[k] % width
            val ends = firsts.getOrPut(stack[k] / width) { intArrayOf(x, x) }
            ends[0] = min(ends[0], x)
            ends[1] = max(ends[1], x)
        }
        val hull = Hull.of(
            firsts.flatMap { (y, ends) ->
                listOf(ends[0].toFloat() to y.toFloat(), ends[1] + 1f to y.toFloat(), ends[0].toFloat() to y + 1f, ends[1] + 1f to y + 1f)
            },
        )
        val box = hull.box()
        val isSure = sum >= SURE.toLong() * size && box.thickness >= 3
        return Patch(hull, if (box.length > box.thickness * 5) straightened(box, stack, size) else box, isSure)
    }

    /** Follows a line on a curved page: a box around all of it would take in parts of its neighbours. */
    private fun straightened(box: Slab, pixels: IntArray, size: Int): Slab {
        val steps = 12
        val tops = FloatArray(steps) { Float.MAX_VALUE }
        val bottoms = FloatArray(steps) { -Float.MAX_VALUE }
        val c = cos(box.angle)
        val s = sin(box.angle)
        for (k in 0 until size) {
            val dx = pixels[k] % width + 0.5f - box.x
            val dy = pixels[k] / width + 0.5f - box.y
            val step = ((dx * c + dy * s) / box.length * steps + steps / 2f).toInt().coerceIn(0, steps - 1)
            val across = dy * c - dx * s
            tops[step] = min(tops[step], across)
            bottoms[step] = max(bottoms[step], across)
        }
        if ((0 until steps).any { tops[it] > bottoms[it] }) return box
        val thickness = (0 until steps).map { bottoms[it] - tops[it] }.sorted()[steps * 2 / 3] + 1
        if (box.thickness < thickness * 1.35f) return box
        val middle = FloatArray(steps) { (tops[it] + bottoms[it]) / 2 }
        val bend = FloatArray(steps) { (middle[max(0, it - 1)] + middle[it] + middle[min(steps - 1, it + 1)]) / 3 }
        return Slab(box.x, box.y, box.length, thickness, box.angle, bend)
    }

    private companion object {
        const val BRIGHT = 76      // 0.3
        const val SURE = 127       // 0.5

        /** The network marks only the middle of a line. This gives the characters their full height. */
        fun Slab.grown(): Slab {
            val more = length * thickness * 1.6f / (length + thickness)
            return grownBy(more + (thickness + more) * 0.3f, more)
        }

        fun Float.tilt(): Float {
            val quarter = (PI / 2).toFloat()
            return if (this > quarter / 2) this - quarter else this
        }
    }
}
