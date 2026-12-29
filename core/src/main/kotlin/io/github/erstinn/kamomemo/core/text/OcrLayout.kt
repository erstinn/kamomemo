package io.github.erstinn.kamomemo.core.text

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

/** A block as grouped by the recogniser. Its lines are in reading order. */
data class OcrBlock(val lines: List<OcrLine>)
