package io.github.erstinn.kamomemo.core

import io.github.erstinn.kamomemo.core.ocr.PageLayout
import io.github.erstinn.kamomemo.core.ocr.ReadCharacter
import io.github.erstinn.kamomemo.core.ocr.Slab
import io.github.erstinn.kamomemo.core.ocr.TextLine
import io.github.erstinn.kamomemo.core.text.OcrLine
import io.github.erstinn.kamomemo.core.text.ReadingOrder
import io.github.erstinn.kamomemo.core.text.Tables
import kotlin.random.Random
import kotlin.test.Test
import kotlin.test.assertEquals

class TablesTest {
    private fun width(text: String, size: Int) = text.sumOf { if (it.code < 0x80) size / 2 else size }

    private fun row(text: String, left: Int, top: Int, size: Int = 40, startsAtRule: Boolean = false): TextLine {
        val width = width(text, size).toFloat()
        return TextLine(Slab(left + width / 2, top + size / 2f, width, size.toFloat(), 0f), text.mapIndexed { i, c -> ReadCharacter(c.toString(), (i + 0.5f) / text.length, 0.99f) }, startsAtRule)
    }

    /** A cell that ends at [right], as prices do. */
    private fun price(text: String, right: Int, top: Int) = row(text, right - width(text, 40), top)

    private fun read(vararg lines: TextLine) = PageLayout.arrange(lines.toList().asReversed()).text

    @Test
    fun `a form is read line by line and its sentences stay whole`() = assertEquals(
        "保存方法\n直射日光と高温多湿を避けて保存し、開封後はお早めにお召し上がりください。\n内容量\n二百五十グラム\n製造者\n北海道札幌市中央区の食品工業株式会社です。\nお問い合わせ先\n平日の午前九時から午後五時まで受け付けています。",
        read(
            row("保存方法", 100, 130), row("直射日光と高温多湿を避けて保存し、", 460, 100), row("開封後はお早めにお召し上がりくださ", 460, 160), row("い。", 460, 220),
            row("内容量", 100, 320), row("二百五十グラム", 460, 320),
            row("製造者", 100, 450), row("北海道札幌市中央区の食品工業株式会", 460, 420), row("社です。", 460, 480),
            row("お問い合わせ先", 100, 610), row("平日の午前九時から午後五時まで受け", 460, 580), row("付けています。", 460, 640),
        ),
    )

    @Test
    fun `on a receipt the price comes after what it is for`() = assertEquals(
        "牛乳\n¥198\n食パン\n¥1,250\n冷凍うどん\n¥88\n小計\n¥1,536\n合計\n¥1,658",
        read(
            row("牛乳", 100, 100), price("¥198", 800, 100), row("食パン", 100, 170), price("¥1,250", 800, 170), row("冷凍うどん", 100, 240), price("¥88", 800, 240),
            // The totals begin further to the right.
            row("小計", 300, 340), price("¥1,536", 800, 340), row("合計", 300, 410), price("¥1,658", 800, 410),
        ),
    )

    @Test
    fun `a list of words is read word by word`() = assertEquals(
        "学校\nがっこう\nschool\n約束\nやくそく\npromise\n曇り\nくもり\ncloudy\n眠い\nねむい\nsleepy",
        read(
            row("学校", 100, 100), row("がっこう", 300, 102), row("school", 600, 100), row("約束", 100, 160), row("やくそく", 300, 160), row("promise", 600, 161),
            row("曇り", 100, 220), row("くもり", 300, 221), row("cloudy", 600, 220), row("眠い", 100, 280), row("ねむい", 300, 280), row("sleepy", 600, 282),
        ),
    )

    @Test
    fun `a name that goes on in the next line is one name`() = assertEquals(
        "輸送\n自転車は車道の左側を走るのが原則です。\nバックアップ\n運営者は、保守点検のため、予告のうえで提供を一時中断します。\n第三木曜\n入口は右手の階段を上がった所です。\n店主\n朝は早い。",
        read(
            row("輸送", 100, 100), row("自転車は車道の左側を走るのが原則です。", 300, 100),
            row("バック", 100, 200), row("運営者は、保守点検のため、予告のうえで", 300, 200), row("アップ", 100, 260), row("提供を一時中断します。", 300, 260),
            // The text next to it has only one line.
            row("第三木", 100, 360), row("入口は右手の階段を上がった所です。", 300, 360), row("曜", 100, 420),
            row("店主", 100, 520), row("朝は早い。", 300, 520),
        ),
    )

    @Test
    fun `answers that are numbered across are read across`() = assertEquals(
        "1.走る\n2.歩く\n3.泳ぐ\n4.飛ぶ",
        read(row("1. 走る", 100, 100), row("2. 歩く", 500, 100), row("3. 泳ぐ", 100, 170), row("4. 飛ぶ", 500, 170)),
    )

    @Test
    fun `columns of sentences and of list items are no table`() {
        assertEquals(
            "朝は霧が深くて何も見えなかった。昼にはすっかり晴れて、海まで歩いて行った。\n夕方になると風が出てきたので、早めに宿へ戻った。夜は星がよく見えた。",
            read(
                row("朝は霧が深くて何も見えなかっ", 100, 100), row("夕方になると風が出てきたので", 760, 100), row("た。昼にはすっかり晴れて、海", 100, 160),
                row("、早めに宿へ戻った。夜は星が", 760, 160), row("まで歩いて行った。", 100, 220), row("よく見えた。", 760, 220),
            ),
        )
        assertEquals(
            "1. 春の山\n2. 夏の海\n3. 秋の空\n4. 冬の川\n5. 朝の市\n6. 昼の駅\n7. 夜の港\n8. 雨の町",
            read(
                row("1. 春の山", 100, 100), row("5. 朝の市", 600, 100), row("2. 夏の海", 100, 160), row("6. 昼の駅", 600, 160),
                row("3. 秋の空", 100, 220), row("7. 夜の港", 600, 220), row("4. 冬の川", 100, 280), row("8. 雨の町", 600, 280),
            ),
        )
    }

    @Test
    fun `a text beside a table with narrow rows is no part of it`() = assertEquals(
        "この年度に医師の診察を受けた者は、前の年度より少しだけ増えている。しかし、大きな病気が早く見つかったので、薬の代金は減った。\n" +
            "内科\n885\n外科\n108\n眼科\n112\n歯科\n596\n皮膚\n138\n鼻科\n183",
        read(
            row("この年度に医師の診察を受けた者", 100, 100), row("は、前の年度より少しだけ増えて", 100, 154), row("いる。しかし、大きな病気が早く", 100, 208), row("見つかったので、薬の代金は減っ", 100, 262), row("た。", 100, 316),
            row("内科", 900, 96, 48), row("885", 1200, 96, 48), row("外科", 900, 140, 48), row("108", 1200, 140, 48), row("眼科", 900, 184, 48), row("112", 1200, 184, 48),
            row("歯科", 900, 228, 48), row("596", 1200, 228, 48), row("皮膚", 900, 272, 48), row("138", 1200, 272, 48), row("鼻科", 900, 316, 48), row("183", 1200, 316, 48),
        ),
    )

    @Test
    fun `texts on two sides of a rule are not one line`() {
        val left = row("注文番号", 100, 100)
        assertEquals("注文番号を控えてください", read(left, row("を控えてください", 280, 100)))
        assertEquals("注文番号\nを控えてください", read(left, row("を控えてください", 280, 100, startsAtRule = true)))
    }

    @Test
    fun `cells that begin below each other are not one line either`() = assertEquals(
        "明細は次のとおりです。\n送料\n五百円\n手数料\n三百円\n合計\n八百円",
        read(
            row("明細は次のとおりです。", 100, 20),
            row("送料", 100, 100), row("五百円", 240, 100), row("手数料", 100, 160), row("三百円", 240, 160), row("合計", 100, 220), row("八百円", 240, 220),
        ),
    )

    @Test
    fun `the name of a chapter above two columns and the page number below them stay there`() = assertEquals(
        "第三章 海辺の町\n朝は霧が深くて何も見えなかった。\n夕方になると風が出てきたので宿へ戻った。\n128",
        read(
            row("第三章 海辺の町", 1000, 0, size = 32),
            row("朝は霧が深くて何も見えなかっ", 100, 100), row("た。", 100, 160), row("夕方になると風が出てきたので", 760, 100), row("宿へ戻った。", 760, 160),
            row("128", 100, 280, size = 32),
        ),
    )

    @Test
    fun `no cell is lost or comes twice`() {
        val random = Random(1)
        repeat(2000) {
            val lines = ArrayList<OcrLine>()
            val columns = random.nextInt(1, 5)
            for (y in 0 until random.nextInt(1, 9)) for (x in 0 until columns) repeat(random.nextInt(0, 3)) { i ->
                val left = x * 400 + random.nextInt(60)
                val top = y * random.nextInt(120, 150) + i * 45
                lines += OcrLine("${if (random.nextInt(4) == 0) "${lines.size % 9 + 1}. " else ""}${"春夏秋冬の山と川".take(random.nextInt(1, 8))}${lines.size}", left, top, left + random.nextInt(40, 380), top + 40)
            }
            val found = Tables.find(ReadingOrder.groups(lines)).flatten().flatMap { it.lines }
            assertEquals(found.size, found.toSet().size)
            assertEquals(emptySet(), found.toSet() - lines.toSet())
        }
    }
}
