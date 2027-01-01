package io.github.erstinn.kamomemo.core.text

import kotlin.math.max
import kotlin.math.min

/** For recognisers that only find lines: puts them into blocks, and the blocks in the order one reads them. */
object ReadingOrder {

    fun blocks(lines: List<OcrLine>): List<OcrBlock> = order(groups(lines).map(::OcrBlock))

    /** Lines that follow each other in one column, in no particular order of the columns. */
    fun groups(lines: List<OcrLine>): List<List<OcrLine>> {
        val groups = mutableListOf<MutableList<OcrLine>>()
        for (line in lines.sortedBy { it.top }) {
            val above = groups.filter { continues(it.last(), line) }.minByOrNull { line.top - it.last().bottom }
            if (above != null) above += line else groups += mutableListOf(line)
        }
        return groups
    }

    /** On a page of vertical text, the blocks have to be turned by a quarter first, so that their lines run from left to right. */
    fun order(blocks: List<OcrBlock>, areVertical: Boolean = false): List<OcrBlock> = arrange(blocks.map(::Area), areVertical).map { it.block }

    private fun continues(above: OcrLine, line: OcrLine): Boolean {
        val size = min(above.height, line.height)
        if (max(above.height, line.height) > size * 1.5) return false
        val gap = line.top - above.bottom
        if (gap < -size * 0.5 || gap > size * 1.6) return false
        val shared = min(above.right, line.right) - max(above.left, line.left)
        return shared >= min(above.width, line.width) * 0.5
    }

    private class Area(val block: OcrBlock) {
        private val lines = block.lines
        val left = lines.minOf { it.left }
        val right = lines.maxOf { it.right }
        val top = lines.first().top
        val bottom = lines.maxOf { it.bottom }

        fun isAboveOrBelow(other: Area) = left < other.right && other.left < right
        fun isLeftOf(other: Area) = right <= other.left && top < other.bottom && other.top < bottom
    }

    /** Columns from left to right, each from top to bottom; whatever spans several columns separates them. */
    private fun arrange(areas: List<Area>, areVertical: Boolean): List<Area> {
        // In a chat, the answers are on the right, but they do not make a column: nothing is beside them.
        val beside = if (areVertical) emptyList() else areas.flatMap { a -> areas.filter { a.isLeftOf(it) }.map { a to it } }
        fun areColumns(left: Area, right: Area) = areVertical || left.top < right.bottom ||
            beside.any { (a, b) -> a.isAboveOrBelow(left) && b.isAboveOrBelow(right) }

        fun comesBefore(a: Area, b: Area): Boolean {
            if (a.isAboveOrBelow(b)) return a.top < b.top
            val isFirst = if (a.left < b.left) areColumns(a, b) else !areColumns(b, a)
            if (!isFirst) return false
            val between = min(a.bottom, b.bottom)..max(a.top, b.top)
            return areas.none { it !== a && it !== b && it.isAboveOrBelow(a) && it.isAboveOrBelow(b) && (it.top + it.bottom) / 2 in between }
        }

        val result = LinkedHashSet<Area>()
        val waiting = HashSet<Area>()
        fun visit(area: Area) {
            // Boxes that overlap in odd ways can ask to come before each other.
            if (area in result || !waiting.add(area)) return
            areas.filter { it !== area && comesBefore(it, area) }.forEach(::visit)
            result += area
        }
        areas.sortedWith(compareBy({ it.top }, { it.left })).forEach(::visit)
        return result.toList()
    }
}
