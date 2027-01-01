package io.github.erstinn.kamomemo.core.text

import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min

/**
 * Finds the tables on a page: forms, receipts, menus, lists of words and what they mean. One reads them row by
 * row, but columns of running text one after the other.
 *
 * Cells of one row have only each other next to them. Two columns belong together if most of their cells do,
 * and rows of nothing but sentences are no table.
 */
object Tables {

    /** What is written in one cell of a table. */
    interface Entry {
        val lines: List<OcrLine>

        /** Whether it is one name that did not fit into a line. */
        val isOneName: Boolean
    }

    /** The cells of each table, in the order in which one reads them. [groups] are lines that follow each other in one column. */
    fun find(groups: List<List<OcrLine>>): List<List<Entry>> {
        val whole = groups.map { cells(it, groups) }
        val single = whole.map { column -> column.flatMap { it.takenApart(whole.flatten()) } }
        val cells = single.flatMap { withWholeNames(it, single.flatten()) }.sortedBy { it.top }
        val next = cells.associateWith { cell -> nearest(cell, cells.filter { it.left > cell.right - cell.size / 2 }.sortedBy { it.left }) }
        val before = cells.associateWith { cell -> nearest(cell, cells.filter { it.right < cell.left + cell.size / 2 }.sortedByDescending { it.right }) }
        val pairs = cells.mapNotNull { cell -> next.getValue(cell).singleOrNull()?.takeIf { before.getValue(it).singleOrNull() === cell }?.let { Row(mutableListOf(cell, it)) } }
        val alone = listOf(0, 1).map { side -> cells - pairs.map { it.cells[side] }.toSet() }
        val columns = stacked(pairs, cells).filter { areColumns(it, alone) }
        val partners = columns.flatten().associate { it.cells[0] to it.cells[1] }

        val rows = (partners.keys - partners.values.toSet()).map { Row(generateSequence(it, partners::get).toMutableList()) }
        val tables = stacked(rows, cells).filter(::isTable)
        val used = tables.flatten().flatMap { it.cells }.toMutableSet()
        return tables.map { table ->
            // Cells that are alone in their row, or next to several ones.
            val left = table.minOf { it.left }
            val right = table.maxOf { it.right }
            for (cell in cells) if (cell !in used && (cell.left + cell.right) / 2 in left..right && cell.middle in table.first().top..table.last().bottom) {
                used += cell
                val row = table.firstOrNull { row -> row.cells.any { it.isBeside(cell) } }
                if (row != null) row.cells += cell else table.add(table.indexOfFirst { it.top > cell.middle }.let { if (it < 0) table.size else it }, Row(mutableListOf(cell)))
            }
            table.flatMap { row -> row.cells.sortedBy { it.left } }
        }
    }

    /**
     * In a narrow column a name goes on in the next line: バック, アップ. The first line fills the column then, and
     * the second one has nothing of its own next to it.
     */
    private fun withWholeNames(column: List<Cell>, all: List<Cell>): List<Cell> {
        val names = column.filter { it.isLabel }
        if (names.size < 3) return column
        val widest = names.maxOf { it.right - it.left }
        fun beside(cell: Cell) = all.filter { it !in column && it.isBeside(cell, 0.2) }
        val out = ArrayList<Cell>()
        for (cell in column) {
            val above = out.lastOrNull()
            val goesOn = above != null && above.isLabel && cell.isLabel && cell.top - above.bottom < cell.size * 0.9 &&
                above.lines.last().width > widest - cell.size * 0.9 && !LineJoiner.startsNewItem(cell.text) &&
                beside(above).let { it.isNotEmpty() && it.containsAll(beside(cell)) }
            if (goesOn) out[out.lastIndex] = Cell(above.lines + cell.lines, isOneName = true) else out += cell
        }
        return out
    }

    private fun cells(group: List<OcrLine>, all: List<List<OcrLine>>): List<Cell> {
        // Often only the longer texts next to it show how far apart lines are.
        val usual = all.filter { it.size > 1 && it.first().top < group.last().bottom && it.last().bottom > group.first().top && it[0].height in group[0].height * 3 / 4..group[0].height * 5 / 4 }
            .filter { lines -> lines.count { it.width > it.height * SENTENCE } * 2 > lines.size }
            .minOfOrNull { lines -> lines.zipWithNext { a, b -> b.top - a.bottom }.sorted().let { it[it.size / 4] } } ?: 0
        val out = ArrayList<Cell>()
        for (paragraph in LineJoiner.paragraphs(group)) {
            var lines = mutableListOf(paragraph.first())
            for ((line, next) in paragraph.zipWithNext()) {
                // Between two cells there is more room than within one.
                if (next.top - line.bottom > usual + line.height * 0.4) {
                    out += Cell(lines)
                    lines = mutableListOf()
                }
                lines += next
            }
            out += Cell(lines)
        }
        return out
    }

    /** From the [others] in order of their distance, those next to a cell that no nearer one hides. */
    private fun nearest(cell: Cell, others: List<Cell>): List<Cell> {
        val seen = ArrayList<Cell>()
        for (other in others) if (other !== cell && other.isBeside(cell) && seen.none { it.isBeside(other, 0.25) }) seen += other
        return seen
    }

    /** Rows below each other. */
    private fun stacked(rows: List<Row>, cells: List<Cell>): List<MutableList<Row>> {
        val out = ArrayList<MutableList<Row>>()
        for (row in rows.sortedBy { it.top }) {
            val above = out.filter { row.continues(it.last(), cells) }.minByOrNull { row.top - it.last().bottom }
            if (above != null) above += row else out += mutableListOf(row)
        }
        return out
    }

    /** Whether most cells in two columns have a partner in the other one. The names and numbers right above and below them count too. */
    private fun areColumns(pairs: List<Row>, alone: List<List<Cell>>) = listOf(0, 1).all { side ->
        val column = pairs.map { it.cells[side] }
        val others = alone[side].filter { cell -> column.count(cell::isAboveOrBelow) * 2 > column.size }
        fun beyond(from: Cell, others: List<Cell>): Int {
            var last = from
            return others.takeWhile { cell ->
                val isNear = cell.isLabel && max(cell.top - last.bottom, last.top - cell.bottom) < cell.size * GAP
                last = cell
                isNear
            }.size
        }
        val without = others.count { it.middle in column.first().top..column.last().bottom } +
            beyond(column.first(), others.filter { it.middle < column.first().top }.asReversed()) + beyond(column.last(), others.filter { it.middle > column.last().bottom })
        without <= pairs.size * 2 / 3
    }

    private fun isTable(rows: List<Row>): Boolean {
        val numbers = rows.flatMap { row -> row.cells.map { cell -> NUMBER.find(cell.text)?.value?.toInt() } }
        // Answers to choose from.
        if (rows.size > 1 && numbers[0] != null && numbers.indices.all { numbers[it] == numbers[0]!! + it }) return true
        if (rows.size < 3 || rows.count { row -> row.cells.count { LineJoiner.startsNewItem(it.text) } > 1 } * 2 > rows.size) return false
        return rows.count { row -> row.cells.any { it.isLabel } } >= rows.size * 0.7
    }

    private class Row(val cells: MutableList<Cell>) {
        val top = cells.minOf { it.top }
        val bottom = cells.maxOf { it.bottom }
        val left = cells.minOf { it.left }
        val right = cells.maxOf { it.right }

        /** Whether at least two of the cells are below cells of the row [above]. */
        fun continues(above: Row, all: List<Cell>): Boolean {
            val size = min(cells[0].size, above.cells[0].size)
            if (top - above.bottom > size * GAP || top < above.top) return false
            val shared = min(cells.count { cell -> above.cells.any(cell::isAboveOrBelow) }, above.cells.count { cell -> cells.any(cell::isAboveOrBelow) })
            if (shared < 2 && !isTotalOf(above)) return false
            return all.none { it.middle in above.bottom..top && it.left < max(above.left, left) + size && it.right > min(above.right, right) - size }
        }

        /** On a receipt 小計 and 合計 begin further to the right than the goods, but the prices end below each other. */
        private fun isTotalOf(above: Row) =
            listOf(this, above).all { row -> row.cells.size == 2 && row.cells.all { it.isLabel } && row.cells[1].text.any { it.isDigit() } } && abs(right - above.right) < cells[1].size / 2
    }

    private class Cell(override val lines: List<OcrLine>, override val isOneName: Boolean = false) : Entry {
        val left = lines.minOf { it.left }
        val right = lines.maxOf { it.right }
        val top = lines.first().top
        val bottom = lines.last().bottom
        val middle = (top + bottom) / 2
        val size = lines.first().height
        val text = lines.joinToString("") { it.text }

        /** A name or a number, or a few words. */
        val isLabel = isOneName || lines.size <= 2 && right - left < size * (if (lines.size == 1) 12 else 6) && !LineJoiner.endsSentence(text) && text[0] !in "「『"

        fun isBeside(other: Cell, share: Double = 0.5) = min(bottom, other.bottom) - max(top, other.top) >= min(bottom - top, other.bottom - other.top) * share
        fun isAboveOrBelow(other: Cell) = min(right, other.right) - max(left, other.left) > min(size, other.size) / 4

        /** Names that fill their column look like one wrapped line, but each has its own cell next to it. */
        fun takenApart(all: List<Cell>): List<Cell> {
            if (lines.size < 2) return listOf(this)
            val single = lines.map { Cell(listOf(it)) }
            val are = single.all { line -> line.isLabel && all.any { it !== this && it.isLabel && abs(it.middle - line.middle) < size * 0.35 } }
            return if (are) single else listOf(this)
        }
    }

    /** The most room between two rows, compared with the size of the print. */
    private const val GAP = 3

    /** How many characters long most lines of a text are. */
    private const val SENTENCE = 6
    private val NUMBER = Regex("""(?<=^\D?)\d{1,2}(?!\d)""")
}
