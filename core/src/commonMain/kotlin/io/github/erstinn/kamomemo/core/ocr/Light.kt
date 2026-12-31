package io.github.erstinn.kamomemo.core.ocr

import kotlin.math.max
import kotlin.math.min

/**
 * How brightly the paper is lit in each part of a picture, in squares of [cell] pixels. A square
 * has to be larger than a character, or together with its neighbours at least, to show any paper.
 */
class Light private constructor(private val cell: Int, private val columns: Int, private val rows: Int, private val paper: FloatArray) {

    /** How much brighter the brightest place is than a dark one. */
    val unevenness: Float
    val darkest: Float

    init {
        val sorted = paper.sorted()
        darkest = sorted[sorted.size / 20]
        unevenness = sorted.last() / max(8f, darkest)
    }

    /** The picture as if it were lit evenly: no shadows, and print in the dark as black as elsewhere. */
    fun even(picture: Pixels): Pixels {
        val out = IntArray(picture.width * picture.height)
        val shades = IntArray(256)
        for (y in 0 until picture.height) {
            val cy = ((y + 0.5f) / cell - 0.5f).coerceIn(0f, rows - 1f)
            val y0 = cy.toInt()
            val y1 = min(rows - 1, y0 + 1)
            for (x in 0 until picture.width) {
                val cx = ((x + 0.5f) / cell - 0.5f).coerceIn(0f, columns - 1f)
                val x0 = cx.toInt()
                val x1 = min(columns - 1, x0 + 1)
                val upper = paper[y0 * columns + x0] * (1 - (cx - x0)) + paper[y0 * columns + x1] * (cx - x0)
                val lower = paper[y1 * columns + x0] * (1 - (cx - x0)) + paper[y1 * columns + x1] * (cx - x0)
                val factor = PAPER / max(8f, upper * (1 - (cy - y0)) + lower * (cy - y0))
                val color = picture.colors[y * picture.width + x]
                val even = color((color shr 16 and 0xFF) * factor, (color shr 8 and 0xFF) * factor, (color and 0xFF) * factor)
                out[y * picture.width + x] = even
                shades[brightness(even).toInt()]++
            }
        }
        var rest = out.size / 100
        val black = shades.indices.first { rest -= shades[it]; rest <= 0 }
        val stretch = PAPER / max(60f, PAPER - black)
        if (stretch > 1.05f) for (i in out.indices) {
            fun wide(value: Int) = PAPER - (PAPER - value) * stretch
            out[i] = color(wide(out[i] shr 16 and 0xFF), wide(out[i] shr 8 and 0xFF), wide(out[i] and 0xFF))
        }
        return Pixels(picture.width, picture.height, out)
    }

    companion object {
        private const val PAPER = 235f

        fun on(picture: Pixels, cell: Int): Light {
            val columns = (picture.width + cell - 1) / cell
            val rows = (picture.height + cell - 1) / cell
            val brightest = FloatArray(columns * rows)
            for (y in 0 until picture.height) for (x in 0 until picture.width) {
                val i = y / cell * columns + x / cell
                brightest[i] = max(brightest[i], brightness(picture.colors[y * picture.width + x]))
            }
            // A square can be all ink, so its neighbours have a say.
            fun around(i: Int, of: FloatArray, start: Float, join: (Float, Float) -> Float): Float {
                var result = start
                for (y in max(0, i / columns - 1)..min(rows - 1, i / columns + 1)) {
                    for (x in max(0, i % columns - 1)..min(columns - 1, i % columns + 1)) result = join(result, of[y * columns + x])
                }
                return result
            }
            val wide = FloatArray(brightest.size) { around(it, brightest, 0f, ::max) }
            val count = FloatArray(brightest.size) { 1f }
            val smooth = FloatArray(brightest.size) { around(it, wide, 0f, Float::plus) / around(it, count, 0f, Float::plus) }
            return Light(cell, columns, rows, smooth)
        }

        fun brightness(color: Int) = ((color shr 16 and 0xFF) * 3 + (color shr 8 and 0xFF) * 6 + (color and 0xFF)) / 10f
    }
}
