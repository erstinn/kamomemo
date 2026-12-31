package io.github.erstinn.kamomemo.core.ocr

import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.cos
import kotlin.math.floor
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * One line of text, cut out of the picture and laid flat: one reads it from left to right, and it
 * is [HEIGHT] pixels high. The characters of a vertical line lie on their side, with their tops to
 * the left, because that is how the reading network learned them. Nothing else is ever turned.
 */
class Strip(val pixels: Pixels) {
    val width get() = pixels.width

    /** How much there is to see in each column, to find the gaps between characters. */
    private val ink: FloatArray by lazy {
        val raw = FloatArray(width) { x ->
            var sum = 0f
            var squares = 0f
            for (y in 0 until HEIGHT) {
                val light = Light.brightness(pixels.colors[y * width + x])
                sum += light
                squares += light * light
            }
            sqrt(max(0f, squares / HEIGHT - sum / HEIGHT * (sum / HEIGHT)))
        }
        FloatArray(width) { x -> (raw[max(0, x - 1)] + raw[x] * 2 + raw[min(width - 1, x + 1)]) / 4 }
    }

    /** The emptiest place near [x], which is where two characters meet. */
    fun gapNear(x: Int): Int {
        val reach = HEIGHT * 6 / 10
        return (max(1, x - reach)..min(width - 1, x + reach)).minByOrNull { ink[it] + abs(it - x) * 0.01f } ?: x
    }

    /** Whether something is printed between two places, compared with the line as a whole. */
    fun hasInk(from: Int, to: Int): Boolean {
        val range = max(0, from)..min(width - 1, to)
        if (range.isEmpty()) return false
        return range.sumOf { ink[it].toDouble() } / (range.last - range.first + 1) > ink.average() * 0.6
    }

    fun part(from: Int, to: Int) =
        if (from == 0 && to == width) this else Strip(PixelsSource(pixels).read(from, 0, to - from, HEIGHT))

    private val lit by lazy { Light.on(pixels, HEIGHT / 4) }

    /** How much brighter the paper is at the brightest place than at the darkest one. */
    val unevenness get() = lit.unevenness

    /** The line without the shadows on it. */
    fun evenlyLit() = Strip(lit.even(pixels))

    /**
     * The rows that the characters really fill. The finder is generous, above all with small print,
     * and characters that fill half of the height would be read at half the size.
     */
    private fun band(): IntRange {
        val edges = FloatArray(HEIGHT) { y ->
            var sum = 0f
            for (x in 2 until width) sum += abs(Light.brightness(pixels.colors[y * width + x]) - Light.brightness(pixels.colors[y * width + x - 2]))
            sum
        }
        val middle = (HEIGHT / 4 until HEIGHT * 3 / 4).maxBy { edges[it] }
        fun edge(step: Int): Int {
            var last = middle
            var y = middle
            while (y + step in 0 until HEIGHT && abs(y + step - last) <= 2) {
                y += step
                if (edges[y] > edges[middle] * 0.12f) last = y
            }
            return last
        }
        return edge(-1)..edge(1)
    }

    companion object {
        const val HEIGHT = 32

        /** Cuts out a line, and does it once more if there is much more paper than print. */
        fun fitted(picture: PixelSource, line: Slab): Pair<Slab, Strip> {
            val strip = cut(picture, line)
            if (line.length < line.thickness * 3) return line to strip
            val band = strip.band()
            val height = (band.last - band.first + 1) * MARGIN
            if (height > HEIGHT * WASTEFUL || height < HEIGHT * 0.4f) return line to strip
            val fitted = line.narrowed(((band.first + band.last + 1) / 2f / HEIGHT - 0.5f) * line.thickness, height / HEIGHT)
            return fitted to cut(picture, fitted)
        }

        private const val MARGIN = 1.3f
        private const val WASTEFUL = 0.75f

        fun cut(picture: PixelSource, line: Slab): Strip {
            val step = line.thickness / HEIGHT
            val width = max(4, (line.length / step).roundToInt())
            val c = cos(line.angle)
            val s = sin(line.angle)
            fun x(u: Float, v: Float) = line.x + u * c - v * s
            fun y(u: Float, v: Float) = line.y + u * s + v * c

            val bends = FloatArray(width) { line.bendAt((it + 0.5f) * step) }
            val reach = line.thickness / 2
            val edges = listOf(-line.length / 2, line.length / 2).flatMap { u ->
                listOf(bends.min() - reach, bends.max() + reach).map { v -> x(u, v) to y(u, v) }
            }
            val left = floor(edges.minOf { it.first } - 1).toInt().coerceIn(0, picture.width - 1)
            val top = floor(edges.minOf { it.second } - 1).toInt().coerceIn(0, picture.height - 1)
            val right = ceil(edges.maxOf { it.first } + 1).toInt().coerceIn(left + 1, picture.width)
            val bottom = ceil(edges.maxOf { it.second } + 1).toInt().coerceIn(top + 1, picture.height)
            val source = picture.read(left, top, right - left, bottom - top)

            // Average as many samples as there are pixels, so that thin strokes do not fall between them.
            val samples = ceil(step).toInt().coerceIn(1, 16)
            val out = IntArray(width * HEIGHT)
            for (row in 0 until HEIGHT) for (column in 0 until width) {
                var red = 0f
                var green = 0f
                var blue = 0f
                for (j in 0 until samples) for (i in 0 until samples) {
                    val u = (column + (i + 0.5f) / samples) * step - line.length / 2
                    val v = (row + (j + 0.5f) / samples) * step - reach + bends[column]
                    val px = (x(u, v) - left - 0.5f).coerceIn(0f, source.width - 1f)
                    val py = (y(u, v) - top - 0.5f).coerceIn(0f, source.height - 1f)
                    val x0 = px.toInt()
                    val y0 = py.toInt()
                    val fx = px - x0
                    val fy = py - y0
                    val at = y0 * source.width + x0
                    val dx = if (x0 + 1 < source.width) 1 else 0
                    val dy = if (y0 + 1 < source.height) source.width else 0
                    val a = source.colors[at]
                    val b = source.colors[at + dx]
                    val d = source.colors[at + dy]
                    val e = source.colors[at + dx + dy]
                    val wa = (1 - fx) * (1 - fy)
                    val wb = fx * (1 - fy)
                    val wd = (1 - fx) * fy
                    val we = fx * fy
                    red += (a shr 16 and 0xFF) * wa + (b shr 16 and 0xFF) * wb + (d shr 16 and 0xFF) * wd + (e shr 16 and 0xFF) * we
                    green += (a shr 8 and 0xFF) * wa + (b shr 8 and 0xFF) * wb + (d shr 8 and 0xFF) * wd + (e shr 8 and 0xFF) * we
                    blue += (a and 0xFF) * wa + (b and 0xFF) * wb + (d and 0xFF) * wd + (e and 0xFF) * we
                }
                val n = (samples * samples).toFloat()
                out[row * width + column] = color(red / n, green / n, blue / n)
            }
            return Strip(Pixels(width, HEIGHT, out))
        }
    }
}
