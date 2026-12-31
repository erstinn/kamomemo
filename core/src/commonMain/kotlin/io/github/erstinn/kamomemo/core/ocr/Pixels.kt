package io.github.erstinn.kamomemo.core.ocr

import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min

/** A picture in memory, row by row, as 0xRRGGBB. The highest byte means nothing. */
class Pixels(val width: Int, val height: Int, val colors: IntArray) {
    init {
        require(colors.size >= width * height)
    }
}

/** A picture that is read piece by piece, so that a large photo is never in memory a second time. */
interface PixelSource {
    val width: Int
    val height: Int

    /** The part of the picture with its corner at [left], [top]. It must lie within the picture. */
    fun read(left: Int, top: Int, width: Int, height: Int): Pixels

    /**
     * For a picture too large to be held in memory: all of it, but smaller. [read] then has to
     * unpack the picture from its file each time, which takes a while.
     */
    val overview: PixelSource? get() = null
}

/**
 * Cameras store photos the way the sensor lies in the phone, with a note on how to turn them.
 * This reads such a [stored] picture as if it were upright: mirrored first if need be, and then
 * turned to the right by [quarters] quarter turns.
 */
class UprightSource(private val stored: PixelSource, private val quarters: Int, private val mirrored: Boolean) : PixelSource {
    private val lies = quarters % 2 == 1
    override val width get() = if (lies) stored.height else stored.width
    override val height get() = if (lies) stored.width else stored.height
    override val overview get() = stored.overview?.let { UprightSource(it, quarters, mirrored) }

    override fun read(left: Int, top: Int, width: Int, height: Int): Pixels {
        if (quarters == 0 && !mirrored) return stored.read(left, top, width, height)
        val (x0, y0) = placeOf(left, top)
        val (x1, y1) = placeOf(left + width - 1, top + height - 1)
        val fromX = min(x0, x1)
        val fromY = min(y0, y1)
        val part = stored.read(fromX, fromY, abs(x1 - x0) + 1, abs(y1 - y0) + 1)
        val out = IntArray(width * height)
        // How far one step to the right and one step down are among the stored pixels.
        val (rightX, rightY) = stepOf(1, 0)
        val (downX, downY) = stepOf(0, 1)
        val start = (y0 - fromY) * part.width + x0 - fromX
        val right = rightY * part.width + rightX
        val down = downY * part.width + downX
        for (y in 0 until height) {
            var i = start + y * down
            for (x in 0 until width) {
                out[y * width + x] = part.colors[i]
                i += right
            }
        }
        return Pixels(width, height, out)
    }

    private fun placeOf(x: Int, y: Int): Pair<Int, Int> {
        val (sx, sy) = when (quarters) {
            0 -> x to y
            1 -> y to stored.height - 1 - x
            2 -> stored.width - 1 - x to stored.height - 1 - y
            else -> stored.width - 1 - y to x
        }
        return (if (mirrored) stored.width - 1 - sx else sx) to sy
    }

    private fun stepOf(x: Int, y: Int): Pair<Int, Int> {
        val (ax, ay) = placeOf(0, 0)
        val (bx, by) = placeOf(x, y)
        return bx - ax to by - ay
    }
}

/** The whole picture in another size. Each new pixel is the average of the ones it stands for. */
fun PixelSource.resized(newWidth: Int, newHeight: Int): Pixels = resized(0, 0, width, height, newWidth, newHeight)

/** The same for a part of the picture. */
fun PixelSource.resized(left: Int, top: Int, width: Int, height: Int, newWidth: Int, newHeight: Int): Pixels {
    val columns = Shares.of(width, newWidth)
    val rows = Shares.of(height, newHeight)
    val out = IntArray(newWidth * newHeight)
    val sums = FloatArray(newWidth * 3)
    val row = FloatArray(newWidth * 3)
    var strip = read(left, top, width, min(STRIP, height))
    var stripTop = 0
    var inRow = -1
    for (y in 0 until newHeight) {
        sums.fill(0f)
        for (k in 0 until rows.count(y)) {
            val source = rows.first(y) + k
            if (source >= stripTop + strip.height) {
                // The next new row may need the last old one again.
                stripTop = max(rows.first(y), source - 1)
                strip = read(left, top + stripTop, width, min(STRIP, height - stripTop))
            }
            if (source != inRow) {
                squeeze(strip.colors, (source - stripTop) * strip.width, columns, row)
                inRow = source
            }
            val weight = rows.weight(y, k)
            for (i in row.indices) sums[i] += row[i] * weight
        }
        for (x in 0 until newWidth) {
            out[y * newWidth + x] = color(sums[x * 3], sums[x * 3 + 1], sums[x * 3 + 2])
        }
    }
    return Pixels(newWidth, newHeight, out)
}

private fun squeeze(colors: IntArray, start: Int, columns: Shares, row: FloatArray) {
    for (x in 0 until columns.size) {
        var red = 0f
        var green = 0f
        var blue = 0f
        val from = start + columns.first(x)
        for (k in 0 until columns.count(x)) {
            val color = colors[from + k]
            val weight = columns.weight(x, k)
            red += (color shr 16 and 0xFF) * weight
            green += (color shr 8 and 0xFF) * weight
            blue += (color and 0xFF) * weight
        }
        row[x * 3] = red
        row[x * 3 + 1] = green
        row[x * 3 + 2] = blue
    }
}

internal fun color(red: Float, green: Float, blue: Float) =
    ((red + 0.5f).toInt().coerceIn(0, 255) shl 16) or
        ((green + 0.5f).toInt().coerceIn(0, 255) shl 8) or
        (blue + 0.5f).toInt().coerceIn(0, 255)

/** Which old pixels make up each new one along one side, and how much each of them counts. */
private class Shares(val size: Int, private val firsts: IntArray, private val most: Int, private val counts: IntArray, private val weights: FloatArray) {
    fun first(i: Int) = firsts[i]
    fun count(i: Int) = counts[i]
    fun weight(i: Int, k: Int) = weights[i * most + k]

    companion object {
        fun of(old: Int, new: Int): Shares {
            val step = old.toFloat() / new
            val most = if (step <= 1f) 2 else step.toInt() + 3
            val firsts = IntArray(new)
            val counts = IntArray(new)
            val weights = FloatArray(new * most)
            for (i in 0 until new) {
                if (step <= 1f) {
                    // Larger than before: between the two nearest pixels.
                    val at = ((i + 0.5f) * step - 0.5f).coerceIn(0f, old - 1f)
                    firsts[i] = min(at.toInt(), max(0, old - 2))
                    counts[i] = min(2, old)
                    val second = if (old > 1) at - firsts[i] else 0f
                    weights[i * most] = 1 - second
                    weights[i * most + 1] = second
                } else {
                    val from = i * step
                    val to = min(old.toFloat(), from + step)
                    firsts[i] = from.toInt()
                    var k = 0
                    while (firsts[i] + k < old && firsts[i] + k < to - 1e-3f) {
                        val pixel = firsts[i] + k
                        weights[i * most + k] = (min(to, pixel + 1f) - max(from, pixel.toFloat())) / (to - from)
                        k++
                    }
                    counts[i] = k
                }
            }
            return Shares(new, firsts, most, counts, weights)
        }
    }
}

/** Each pixel becomes the average of the ones around it, the nearest counting most. Takes off noise. */
fun Pixels.smooth(): Pixels {
    fun pass(from: IntArray, step: Int, position: (Int) -> Int, size: Int) = IntArray(width * height) { i ->
        var red = 0
        var green = 0
        var blue = 0
        val at = position(i)
        for (k in -2..2) {
            val color = from[i + (at + k).coerceIn(0, size - 1).minus(at) * step]
            val weight = BELL[k + 2]
            red += (color shr 16 and 0xFF) * weight
            green += (color shr 8 and 0xFF) * weight
            blue += (color and 0xFF) * weight
        }
        (red shr 6 shl 16) or (green shr 6 shl 8) or (blue shr 6)
    }
    val across = pass(colors, 1, { it % width }, width)
    return Pixels(width, height, pass(across, width, { it / width }, height))
}

/** For pictures that are already in memory. */
class PixelsSource(private val pixels: Pixels) : PixelSource {
    override val width get() = pixels.width
    override val height get() = pixels.height

    override fun read(left: Int, top: Int, width: Int, height: Int): Pixels {
        if (left == 0 && width == pixels.width && top == 0 && height == pixels.height) return pixels
        val out = IntArray(width * height)
        for (y in 0 until height) {
            val from = (top + y) * pixels.width + left
            pixels.colors.copyInto(out, y * width, from, from + width)
        }
        return Pixels(width, height, out)
    }
}

private const val STRIP = 64
private val BELL = intArrayOf(8, 15, 18, 15, 8)
