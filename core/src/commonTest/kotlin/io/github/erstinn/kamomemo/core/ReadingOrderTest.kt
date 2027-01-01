package io.github.erstinn.kamomemo.core

import io.github.erstinn.kamomemo.core.text.LineJoiner
import io.github.erstinn.kamomemo.core.text.OcrLine
import io.github.erstinn.kamomemo.core.text.ReadingOrder
import kotlin.test.Test
import kotlin.test.assertEquals

class ReadingOrderTest {
    /** Characters are 40 pixels wide and high. */
    private fun line(text: String, left: Int, top: Int, size: Int = 40) =
        OcrLine(text, left, top, left + text.length * size, top + size)

    private fun read(vararg lines: OcrLine) = ReadingOrder.blocks(lines.toList()).map { block -> block.lines.map { it.text } }

    @Test
    fun `lines of one paragraph make one block`() {
        val lines = listOf(
            line("来月から電気料金のお支払いは口座振替を", 80, 100),
            line("ご利用いただけます。お申し込みは窓口ま", 80, 160),
            line("でお越しください。", 80, 220),
        )
        assertEquals(1, ReadingOrder.blocks(lines.shuffled()).size)
        assertEquals("来月から電気料金のお支払いは口座振替をご利用いただけます。お申し込みは窓口までお越しください。", LineJoiner.join(ReadingOrder.blocks(lines)))
    }

    @Test
    fun `columns are read one after the other`() = assertEquals(
        listOf(listOf("左の一行目です", "左の二行目です"), listOf("左の次の段落"), listOf("右の一行目です", "右の二行目です"), listOf("右の次の段落")),
        read(
            line("左の一行目です", 0, 100), line("右の一行目です", 400, 98),
            line("左の二行目です", 0, 150), line("右の二行目です", 400, 151),
            line("左の次の段落", 0, 300), line("右の次の段落", 400, 298),
        ),
    )

    @Test
    fun `a heading above and a note below the columns stay there`() = assertEquals(
        listOf(listOf("大きな見出しがここにある"), listOf("左の本文"), listOf("右の本文"), listOf("全体についての注意書きが下にあります")),
        read(
            line("大きな見出しがここにある", 0, 0, size = 65),
            line("右の本文", 400, 118), line("左の本文", 0, 120),
            line("全体についての注意書きが下にあります", 0, 300),
        ),
    )

    @Test
    fun `the answers in a chat come after what they answer`() = assertEquals(
        listOf(listOf("今どこにいる？"), listOf("本屋の二階だよ"), listOf("雑誌でも読んで", "待ってて"), listOf("わかった、急がなくていいよ")),
        read(
            line("今どこにいる？", 80, 100),
            // To the right of everything that the other one says.
            line("本屋の二階だよ", 700, 240),
            line("雑誌でも読んで", 80, 380), line("待ってて", 80, 440),
            line("わかった、急がなくていいよ", 460, 580),
        ),
    )

    @Test
    fun `nothing gives nothing`() = assertEquals(emptyList(), read())
}
