package io.github.erstinn.kamomemo.core

import io.github.erstinn.kamomemo.core.ocr.Orientation
import io.github.erstinn.kamomemo.core.ocr.PageLayout
import io.github.erstinn.kamomemo.core.ocr.ReadCharacter
import io.github.erstinn.kamomemo.core.ocr.Slab
import io.github.erstinn.kamomemo.core.ocr.TextLine
import io.github.erstinn.kamomemo.core.text.SentenceSplitter
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin
import kotlin.random.Random
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class PageLayoutTest {
    private val quarter = (PI / 2).toFloat()

    private fun line(text: String, x: Float, y: Float, size: Int, angle: Float) = TextLine(
        Slab(x, y, text.length * size.toFloat(), size.toFloat(), angle),
        text.mapIndexed { i, c -> ReadCharacter(c.toString(), (i + 0.5f) / text.length, 0.99f) },
    )

    /** A horizontal line that begins at [left]. */
    private fun row(text: String, left: Int, top: Int, size: Int = 40) =
        line(text, left + text.length * size / 2f, top + size / 2f, size, 0f)

    /** A vertical line that begins at [top]. */
    private fun column(text: String, left: Int, top: Int, size: Int = 40) =
        line(text, left + size / 2f, top + text.length * size / 2f, size, quarter)

    /** The same page, photographed askew. */
    private fun List<TextLine>.turned(angle: Float) = map {
        val place = it.place
        val x = place.x * cos(angle) - place.y * sin(angle)
        val y = place.x * sin(angle) + place.y * cos(angle)
        TextLine(Slab(x, y, place.length, place.thickness, place.angle + angle), it.characters)
    }

    private fun read(vararg lines: TextLine, orientation: Orientation = Orientation.AUTO) =
        PageLayout.arrange(lines.toList().asReversed(), orientation)

    private val novel = arrayOf(
        column("吾輩は猫である。名前はまだ無い。どこで", 600, 100),
        column("生れたかとんと見当がつかぬ。何でも薄暗", 530, 100),
        column("いじめじめした所で泣いていた事だけは記", 460, 100),
        column("憶している。", 390, 100),
    )
    private val novelText = "吾輩は猫である。名前はまだ無い。どこで生れたかとんと見当がつかぬ。何でも薄暗いじめじめした所で泣いていた事だけは記憶している。"

    @Test
    fun `vertical text is read from right to left`() {
        val page = read(*novel)
        assertTrue(page.isVertical)
        assertEquals(novelText, page.text)
        assertEquals(novel.map { it.text }, page.lines.map { it.text })
    }

    @Test
    fun `it does not matter that the photo is askew`() {
        for (angle in listOf(-0.12f, 0.12f)) assertEquals(novelText, PageLayout.arrange(novel.toList().turned(angle)).text)
    }

    @Test
    fun `horizontal text is read from top to bottom`() {
        val page = read(
            row("来月から電気料金のお支払いは口座振替を", 80, 100),
            row("ご利用いただけます。お申し込みは窓口ま", 80, 160),
            row("でお越しください。", 80, 220),
        )
        assertFalse(page.isVertical)
        assertEquals("来月から電気料金のお支払いは口座振替をご利用いただけます。お申し込みは窓口までお越しください。", page.text)
    }

    @Test
    fun `the upper half of a novel's page comes before the lower one`() {
        val page = read(
            column("雨が降り出したので、私は駅前の古い", 600, 100), column("喫茶店に入った。窓際の席に座ると、", 540, 100), column("店主が静かに水を置いた。", 480, 100),
            column("しばらくして、見覚えのある男が入っ", 600, 900), column("てきた。彼は私に気づかないまま、奥", 540, 900), column("の席に腰を下ろした。", 480, 900),
        )
        assertEquals(
            "雨が降り出したので、私は駅前の古い喫茶店に入った。窓際の席に座ると、店主が静かに水を置いた。\n" +
                "しばらくして、見覚えのある男が入ってきた。彼は私に気づかないまま、奥の席に腰を下ろした。",
            page.text,
        )
    }

    @Test
    fun `the upper one of two speech bubbles comes first`() {
        assertEquals("もう遅い\nどこへ行く", read(column("もう遅い", 200, 100), column("どこへ行く", 600, 600)).text)
    }

    @Test
    fun `a speech bubble is one sentence and bubbles stay apart`() {
        val page = read(
            column("お前が", 800, 100), column("犯人だった", 750, 100), column("とは！", 700, 100),
            column("違うんだ！", 300, 400), column("話を聞いて", 250, 400), column("くれ", 200, 400),
        )
        assertEquals(listOf("お前が犯人だったとは！", "違うんだ！", "話を聞いてくれ"), SentenceSplitter.split(page.text))
    }

    @Test
    fun `furigana are not part of the text`() {
        val down = read(*novel, column("わがはい", 645, 92, size = 20), column("けんとう", 575, 460, size = 20))
        assertEquals(novelText, down.text)
        assertEquals(setOf("わがはい", "けんとう"), down.furigana.map { it.text }.toSet())

        val across = read(row("ふりこみ", 80, 76, size = 20), row("振込の手数料はお客様のご負担となります。", 80, 100))
        assertEquals("振込の手数料はお客様のご負担となります。", across.text)
        assertEquals(listOf("ふりこみ"), across.furigana.map { it.text })
    }

    @Test
    fun `a column of kana beside kanji with furigana belongs to the text`() {
        fun box(text: String, left: Int, top: Int, width: Int, height: Int) =
            TextLine(Slab(left + width / 2f, top + height / 2f, height.toFloat(), width.toFloat(), quarter), column(text, 0, 0).characters)
        // In a speech bubble. The box around 無理 takes in its furigana, so it is much wider than the one around もう.
        assertEquals("もう無理…", read(box("もう", 727, 604, 35, 90), box("無理…", 661, 598, 61, 142)).text)
        // Furigana stay furigana when they are spread out over their kanji.
        val spread = read(box("だめ", 743, 610, 20, 54), box("駄目だ", 700, 604, 44, 112))
        assertEquals("駄目だ", spread.text)
        assertEquals(listOf("だめ"), spread.furigana.map { it.text })
    }

    @Test
    fun `the end of a paragraph is not taken for furigana`() {
        val page = read(
            column("来月から電気料金のお支払いは口座振替をご", 620, 100), column("利用ください。", 555, 100, size = 31),
            column("二十四時間以内に振り込めない場合は、手数", 500, 100), column("料が発生します。", 440, 100),
        )
        assertEquals("来月から電気料金のお支払いは口座振替をご利用ください。\n二十四時間以内に振り込めない場合は、手数料が発生します。", page.text)
        assertTrue(page.furigana.isEmpty())
    }

    @Test
    fun `the last characters of a sentence belong to it even if the box around them is larger`() {
        val end = TextLine(Slab(120f, 180f, 80f, 62f, 0f), listOf(ReadCharacter("す", 0.25f, 0.99f), ReadCharacter("。", 0.75f, 0.99f)))
        val page = read(row("生じた損害について、一切の責任を負わないものとしま", 80, 100), end, row("支払期日の翌日から年十四・六パーセントとします。", 80, 240))
        assertEquals("生じた損害について、一切の責任を負わないものとします。\n支払期日の翌日から年十四・六パーセントとします。", page.text)
    }

    @Test
    fun `a horizontal heading and vertical text on one page`() {
        val page = read(row("駅前の古い喫茶店", 300, 0, size = 60), *novel)
        assertTrue(page.isVertical)
        assertEquals("駅前の古い喫茶店\n$novelText", page.text)
    }

    @Test
    fun `columns next to each other are not mixed up`() {
        val page = read(
            row("左の段の一行目はここまで続き", 0, 100), row("右の段の一行目はここまで続き", 640, 100),
            row("左の段の二行目で終わります。", 0, 160), row("右の段の二行目で終わります。", 640, 160),
        )
        assertEquals("左の段の一行目はここまで続き左の段の二行目で終わります。\n右の段の一行目はここまで続き右の段の二行目で終わります。", page.text)
    }

    @Test
    fun `boxes in a grid are read row by row and columns are not`() {
        fun page(haveBorders: Boolean) = listOf(
            row("年末の休館", 100, 100), row("年末は三日間お休みします。", 100, 150),
            row("駐車場", 800, 100), row("車は裏の空き地にどうぞ。", 800, 150),
            row("落とし物", 100, 250), row("財布は受付にあります。", 100, 300),
            row("喫茶室", 800, 250), row("今月は改装中です。", 800, 300),
        ).map { TextLine(it.place, it.characters, startsAtRule = haveBorders) }
        val (first, second, third, fourth) = page(true).chunked(2) { (title, text) -> title.text + "\n" + text.text }
        assertEquals(listOf(first, second, third, fourth).joinToString("\n"), PageLayout.arrange(page(haveBorders = true)).text)
        assertEquals(listOf(first, third, second, fourth).joinToString("\n"), PageLayout.arrange(page(haveBorders = false)).text)
    }

    @Test
    fun `small print does not decide how a page is read`() {
        val notes = Array(4) { row("注意：この欄の数字は昨年度のものです。", 700, 700 + it * 40, size = 14) }
        assertTrue(read(*novel, *notes).isVertical)
    }

    @Test
    fun `a line that was found in two pieces is one line`() {
        val page = read(row("注文番号", 80, 100), row("を控えておいてください。", 80 + 4 * 40 + 20, 102))
        assertEquals("注文番号を控えておいてください。", page.text)
    }

    @Test
    fun `the direction can be given`() {
        // Four by four characters, equally far apart both ways, as on squared paper.
        val rows = arrayOf(row("春夏秋冬", 0, 0), row("東西南北", 0, 40), row("上下左右", 0, 80), row("大中小人", 0, 120))
        assertEquals("春夏秋冬\n東西南北\n上下左右\n大中小人", read(*rows, orientation = Orientation.HORIZONTAL).text)
        val down = read(*rows, orientation = Orientation.VERTICAL)
        assertTrue(down.isVertical)
        assertEquals("冬北右人\n秋南左小\n夏西下中\n春東上大", down.text)

        // The network likes to see spaces. They are no characters of a column.
        val spaced = rows.map { TextLine(it.place, it.characters.take(2) + ReadCharacter(" ", 0.5f, 0.99f) + it.characters.drop(2)) }
        assertEquals(down.text, read(*spaced.toTypedArray(), orientation = Orientation.VERTICAL).text)
    }

    @Test
    fun `a direction that does not fit the page changes nothing`() {
        assertEquals(novelText, read(*novel, orientation = Orientation.HORIZONTAL).text)
        val notice = arrayOf(row("来月から電気料金のお支払いは口座振替を", 80, 100), row("ご利用いただけます。", 80, 160))
        assertEquals("来月から電気料金のお支払いは口座振替をご利用いただけます。", read(*notice, orientation = Orientation.VERTICAL).text)
    }

    @Test
    fun `a gap that one can see on the page stays`() {
        val wide = TextLine(Slab(400f, 20f, 800f, 40f, 0f), listOf("氏" to 0.025f, "名" to 0.075f, "山" to 0.2f, "田" to 0.25f, "様" to 0.3f, "宛" to 0.35f).map { (text, at) -> ReadCharacter(text, at, 0.99f) })
        assertEquals("氏名 山田様宛", read(wide).text)
    }

    @Test
    fun `each place in the text knows its character`() {
        val page = read(row("え...本当?", 0, 0), row("はい。", 0, 200))
        assertEquals("え…本当？\nはい。", page.text)
        assertEquals(listOf("え", ".", "本", "当", "?", null, "は", "い", "。"), page.characters.map { it?.text })
    }

    @Test
    fun `no page is too odd`() {
        val random = Random(1)
        val signs = "春かなカナーー一二。、」「!?.-a1 ".map { it.toString() } + "𠮟"
        repeat(3000) {
            val lines = List(random.nextInt(1, 25)) {
                val characters = List(random.nextInt(1, 12)) { signs.random(random) }.let { all -> all.mapIndexed { i, text -> ReadCharacter(text, (i + 0.5f) / all.size, 0.9f) } }
                val size = random.nextInt(4, 80).toFloat()
                val angle = random.nextInt(2) * quarter + random.nextFloat() - 0.5f
                TextLine(Slab(random.nextFloat() * 900, random.nextFloat() * 900, characters.size * size * (0.5f + random.nextFloat()), size, angle), characters)
            }.filter { line -> line.text.any { it.isLetterOrDigit() } }
            for (orientation in Orientation.entries) {
                val page = PageLayout.arrange(lines, orientation)
                assertEquals(page.text.length, page.characters.size)
                SentenceSplitter.split(page.text)
            }
        }
    }

    @Test
    fun `an empty page has no text`() {
        assertEquals("", read().text)
        assertTrue(read(orientation = Orientation.VERTICAL).isVertical)
    }
}
