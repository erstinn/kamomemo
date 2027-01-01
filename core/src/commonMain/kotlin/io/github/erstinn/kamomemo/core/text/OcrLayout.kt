package io.github.erstinn.kamomemo.core.text

import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.roundToInt
import kotlin.math.sin

/** A piece of a line as the recogniser saw it, with its position in image pixels. */
data class OcrElement(val text: String, val left: Int, val right: Int)

/** One printed line. Bounds are in image pixels, with y growing downwards. */
data class OcrLine(
    val text: String,
    val left: Int,
    val top: Int,
    val right: Int,
    val bottom: Int,
) {
    val width get() = right - left
    val height get() = bottom - top

    companion object {
        /**
         * Builds a line from its elements. The recogniser sometimes puts a space in the middle of
         * a Japanese word; next to a Japanese character a space is only kept when there is a
         * visible gap on the page.
         */
        fun of(elements: List<OcrElement>, top: Int, bottom: Int): OcrLine {
            require(elements.isNotEmpty())
            val height = bottom - top
            val text = buildString {
                elements.forEachIndexed { i, element ->
                    if (i > 0) {
                        val previous = elements[i - 1]
                        val nextToJapanese = previous.text.lastOrNull().isJapanese() ||
                            element.text.firstOrNull().isJapanese()
                        if (!nextToJapanese || element.left - previous.right > height * 0.6) append(' ')
                    }
                    append(element.text)
                }
            }
            return OcrLine(text, elements.minOf { it.left }, top, elements.maxOf { it.right }, bottom)
        }
    }
}

/**
 * A block as grouped by the recogniser. Its lines are in reading order.
 *
 * The lines of a vertical block are given as if the page were turned: left and right are where a
 * line starts and ends, from top to bottom on the page, and top and bottom grow from right to left.
 */
data class OcrBlock(
    val lines: List<OcrLine>,
    val isVertical: Boolean = false,
    /** A cell of a table. Its text neither goes on elsewhere nor begins there. */
    val isCell: Boolean = false,
    /** One name that did not fit into a line. */
    val isOneName: Boolean = false,
)

/** An upright box in the text's own direction. */
data class OcrBox(val left: Int, val top: Int, val right: Int, val bottom: Int) {
    companion object {
        /**
         * The box around [corners], x and y in turn, after turning the page back by [degrees].
         * A photo is rarely quite straight, and a plain bounding box of a long tilted line would
         * overlap the lines above and below it.
         */
        fun of(corners: List<Pair<Int, Int>>, degrees: Double): OcrBox {
            val angle = -degrees * PI / 180
            val x = corners.map { (x, y) -> x * cos(angle) - y * sin(angle) }
            val y = corners.map { (x, y) -> x * sin(angle) + y * cos(angle) }
            return OcrBox(x.min().roundToInt(), y.min().roundToInt(), x.max().roundToInt(), y.max().roundToInt())
        }
    }
}
