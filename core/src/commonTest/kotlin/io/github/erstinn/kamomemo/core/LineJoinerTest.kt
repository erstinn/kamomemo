package io.github.erstinn.kamomemo.core

import io.github.erstinn.kamomemo.core.text.LineJoiner
import io.github.erstinn.kamomemo.core.text.OcrBlock
import io.github.erstinn.kamomemo.core.text.OcrElement
import io.github.erstinn.kamomemo.core.text.OcrLine
import kotlin.test.Test
import kotlin.test.assertEquals

class LineJoinerTest {
    private val size = 40

    /** Lays lines out like a page: 40 px characters, 60 px line pitch. */
    private fun block(vararg lines: String, left: Int = 100, top: Int = 100, height: Int = size, pitch: Int = height * 3 / 2) = OcrBlock(
        lines.mapIndexed { i, raw ->
            val text = raw.trimStart('　')
            val x = left + (raw.length - text.length) * height
            val y = top + i * pitch
            val width = text.sumOf { if (it.code < 128) height / 2 else height }
            OcrLine(text, x, y, x + width, y + height)
        },
    )

    @Test
    fun `rejoins a wrapped paragraph`() {
        val text = LineJoiner.join(
            listOf(
                block(
                    "来月から電気料金のお支払いは口座振",
                    "替をご利用いただけます。お申し込み",
                    "は窓口までお越しください。",
                ),
            ),
        )
        assertEquals("来月から電気料金のお支払いは口座振替をご利用いただけます。お申し込みは窓口までお越しください。", text)
    }

    @Test
    fun `keeps the break after a line that stops short`() {
        val text = LineJoiner.join(
            listOf(
                block(
                    "この商品は冷蔵庫で保存してください",
                    "開封後はお早めに",
                    "お召し上がりください賞味期限は箱の",
                    "底に記載しています",
                ),
            ),
        )
        // The second line ends in に, so it continues; the first and third reach the margin.
        assertEquals("この商品は冷蔵庫で保存してください開封後はお早めにお召し上がりください賞味期限は箱の底に記載しています", text)

        val signs = LineJoiner.join(listOf(block("本日の営業は終了しました", "入口は右側です", "駐車場はありません")))
        assertEquals("本日の営業は終了しました入口は右側です\n駐車場はありません", signs)
    }

    @Test
    fun `an indented line starts a new paragraph`() {
        val text = LineJoiner.join(
            listOf(
                block(
                    "　吾輩は猫である。名前はまだ無い。ど",
                    "こで生れたかとんと見当がつかぬ",
                    "　何でも薄暗いじめじめした所でニャー",
                    "ニャー泣いていた事だけは記憶している。",
                ),
            ),
        )
        assertEquals(
            "吾輩は猫である。名前はまだ無い。どこで生れたかとんと見当がつかぬ\n" +
                "何でも薄暗いじめじめした所でニャーニャー泣いていた事だけは記憶している。",
            text,
        )
    }

    @Test
    fun `menu items stay separate`() {
        assertEquals("アカウント設定\n通知\nログアウト", LineJoiner.join(listOf(block("アカウント設定", "通知", "ログアウト"))))
        val separateBlocks = listOf(block("プライバシー設定", top = 100), block("言語", top = 160), block("ヘルプ", top = 220))
        assertEquals("プライバシー設定\n言語\nヘルプ", LineJoiner.join(separateBlocks))
    }

    @Test
    fun `only the end of a sentence is joined across a wide gap`() {
        val menu = block("位置情報の設定", "バックアップと復元", "利用規約の確認", pitch = 95)
        assertEquals("位置情報の設定\nバックアップと復元\n利用規約の確認", LineJoiner.join(listOf(menu)))
        val sentence = block("コーヒーを一杯飲ん", "だ。", pitch = 95)
        assertEquals("コーヒーを一杯飲んだ。", LineJoiner.join(listOf(sentence)))
    }

    @Test
    fun `the text of a cell neither goes on in the next one nor began before it`() {
        val above = block("この製品は直射日光を避けて冷暗所に", "保存しておくことをお勧めいたします", top = 100)
        val below = block("開封したあとは必ず冷蔵庫に入れてか", "らお早めに", top = 220)
        val first = "この製品は直射日光を避けて冷暗所に保存しておくことをお勧めいたします"
        val second = "開封したあとは必ず冷蔵庫に入れてからお早めに"
        assertEquals(first + second, LineJoiner.join(listOf(above, below)))
        assertEquals("$first\n$second", LineJoiner.join(listOf(above.copy(isCell = true), below.copy(isCell = true))))
        assertEquals("$first\n$second", LineJoiner.join(listOf(above.copy(isCell = true), below)))
    }

    @Test
    fun `whoever answers begins a new line`() {
        val text = LineJoiner.join(listOf(block("「どこまで行っても同じ道が続いてい」", "「だから地図を持って行こうと言った」", "　二人は顔を見合わせて笑いながら歩い", "た。")))
        assertEquals("「どこまで行っても同じ道が続いてい」\n「だから地図を持って行こうと言った」\n二人は顔を見合わせて笑いながら歩いた。", text)
    }

    @Test
    fun `numbered and bulleted lists stay separate`() {
        val text = LineJoiner.join(
            listOf(block("1. 本人確認書類を用意してください", "2. 申込書に必要事項を記入します", "・印鑑も必要になります")),
        )
        assertEquals("1. 本人確認書類を用意してください\n2. 申込書に必要事項を記入します\n・印鑑も必要になります", text)
    }

    @Test
    fun `a heading is not glued to the text below it`() {
        val text = LineJoiner.join(
            listOf(
                block("重要なお知らせがあります", height = 80, top = 100),
                block("システムの点検のため、下記の日程で", "サービスを停止します。", top = 200),
            ),
        )
        assertEquals("重要なお知らせがあります\nシステムの点検のため、下記の日程でサービスを停止します。", text)
    }

    @Test
    fun `a paragraph cut into two blocks is rejoined`() {
        val text = LineJoiner.join(
            listOf(
                block("このアプリケーションは個人情報を収", "集することがありますので、利用規約", top = 100),
                block("をよくお読みください。", top = 220),
            ),
        )
        assertEquals("このアプリケーションは個人情報を収集することがありますので、利用規約をよくお読みください。", text)
    }

    @Test
    fun `blocks side by side are not joined`() {
        val text = LineJoiner.join(
            listOf(block("普通預金口座をお持ちのお客様", left = 100), block("定期預金", left = 100 + 16 * size)),
        )
        assertEquals("普通預金口座をお持ちのお客様\n定期預金", text)
    }

    @Test
    fun `latin words keep their space and lose their hyphen`() {
        val space = block("このページではAndroid", "Studioの使い方です")
        assertEquals("このページではAndroid Studioの使い方です", LineJoiner.join(listOf(space)))
        val hyphen = block("このページではAndro-", "idの使い方です")
        assertEquals("このページではAndroidの使い方です", LineJoiner.join(listOf(hyphen)))
    }

    @Test
    fun `half-width katakana is widened`() {
        assertEquals("データ通信", LineJoiner.join(listOf(block("ﾃﾞｰﾀ通信"))))
    }

    @Test
    fun `nothing recognised gives empty text`() {
        assertEquals("", LineJoiner.join(emptyList()))
        assertEquals("", LineJoiner.join(listOf(block(" "))))
    }

    @Test
    fun `spurious spaces inside a word are dropped but visible gaps are kept`() {
        val tight = listOf(OcrElement("口座", 0, 80), OcrElement("振替", 84, 164), OcrElement("3", 168, 190), OcrElement("月", 192, 232))
        assertEquals("口座振替3月", OcrLine.of(tight, 0, 40).text)
        val gap = listOf(OcrElement("氏名", 0, 80), OcrElement("山田", 140, 220))
        assertEquals("氏名 山田", OcrLine.of(gap, 0, 40).text)
        val latin = listOf(OcrElement("Hello", 0, 80), OcrElement("world", 86, 170))
        assertEquals("Hello world", OcrLine.of(latin, 0, 40).text)
    }
}
