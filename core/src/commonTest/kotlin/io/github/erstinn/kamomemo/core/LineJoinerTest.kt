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
        // The second line ends in に, so it continues; the third reaches the margin. The first does too, but it is a sentence.
        assertEquals("この商品は冷蔵庫で保存してください\n開封後はお早めにお召し上がりください賞味期限は箱の底に記載しています", text)

        val signs = LineJoiner.join(listOf(block("本日の営業は終了しました", "入口は右側です", "駐車場はありません")))
        assertEquals("本日の営業は終了しました\n入口は右側です\n駐車場はありません", signs)
    }

    @Test
    fun `a few words can follow a polite ending`() {
        val text = LineJoiner.join(listOf(block("こちらの券は全線でご利用になれます", "ので、なくさないようにお持ちくださ", "い。")))
        assertEquals("こちらの券は全線でご利用になれますので、なくさないようにお持ちください。", text)
    }

    @Test
    fun `the lines on a package stay separate but not its sentences`() {
        val label = block("原材料名商品上面に記載", "保存方法直射日光を避け、", "涼しいところで保存してく", "ださい。", "消費期限二十一日二十時頃", "製造者", "株式会社鴨川惣菜京都工場", "京都市左京区下鴨泉川町七")
        assertEquals(
            "原材料名商品上面に記載\n保存方法直射日光を避け、涼しいところで保存してください。\n消費期限二十一日二十時頃\n製造者\n株式会社鴨川惣菜京都工場\n京都市左京区下鴨泉川町七",
            LineJoiner.join(listOf(label)),
        )
        val box = block("創業五十周年記念", "売上の一部が基金", "に寄付されます。")
        assertEquals("創業五十周年記念\n売上の一部が基金に寄付されます。", LineJoiner.join(listOf(box)))
    }

    @Test
    fun `a full line that ends with a bracket is a whole entry`() {
        val hours = block("営業時間午前十時より午後七時半（昼休みを除く）", "定休日毎週水曜日および第三木曜日（祝日は営業）")
        assertEquals("営業時間午前十時より午後七時半（昼休みを除く）\n定休日毎週水曜日および第三木曜日（祝日は営業）", LineJoiner.join(listOf(hours)))
        val wrapped = block("東京都が運営する美術館と博物館の入場料金割引制度", "利用者数の推移")
        assertEquals("東京都が運営する美術館と博物館の入場料金割引制度利用者数の推移", LineJoiner.join(listOf(wrapped)))
    }

    @Test
    fun `narrow columns of running text are joined and narrow menus are not`() {
        val news = arrayOf("来月十日から駅前", "の商店街で秋祭り", "が開かれ、屋台が", "三十軒並ぶ。期間", "中は終日車両通行", "止めとなる。")
        val menu = arrayOf("味噌拉麺大盛", "醤油拉麺並盛", "塩拉麺半炒飯", "餃子定食日替", "冷し中華五目")
        // A long text may have fewer commas.
        val long = "市立図書館では来月から新しい貸出機械を使い利用者証をかざすだけで手続きが終わるようになるという。".repeat(4)
        for (isVertical in listOf(false, true)) {
            assertEquals(long, LineJoiner.join(listOf(block(*long.chunked(10).toTypedArray()).copy(isVertical = isVertical))))
            assertEquals(news.joinToString(""), LineJoiner.join(listOf(block(*news).copy(isVertical = isVertical))))
            assertEquals(menu.joinToString("\n"), LineJoiner.join(listOf(block(*menu).copy(isVertical = isVertical))))
        }
    }

    @Test
    fun `a line that ends on a particle goes on even where there is room`() {
        assertEquals("こちらの料理は一階の和食フロアでお召し上がり頂けます", LineJoiner.join(listOf(block("こちらの料理は一階の", "和食フロアでお召し上がり頂けます"))))
        assertEquals("触れないで下さい", LineJoiner.join(listOf(block("触れないで", "下さい"))))
        // But もの is a noun: things.
        assertEquals("なまもの\nビン類", LineJoiner.join(listOf(block("なまもの", "ビン類"))))
    }

    @Test
    fun `a name and its translation are two lines`() {
        assertEquals("神戸北野美術館\nKOBE KITANO MUSEUM", LineJoiner.join(listOf(block("神戸北野美術館", "KOBE KITANO MUSEUM"))))
        val sign = block("Please do not enter this area without permission", "許可なく立ち入らないようにしてください")
        assertEquals("Please do not enter this area without permission\n許可なく立ち入らないようにしてください", LineJoiner.join(listOf(sign)))
        assertEquals("詳しくはwww.example.com", LineJoiner.join(listOf(block("詳しくは", "www.example.com"))))
    }

    @Test
    fun `english goes on with a small letter`() {
        assertEquals("Please ask the staff about other trains.", LineJoiner.join(listOf(block("Please ask the staff", "about other trains."))))
        assertEquals("Marunouchi Line Normal operation\nHibiya Line Not on schedule", LineJoiner.join(listOf(block("Marunouchi Line Normal operation", "Hibiya Line Not on schedule"))))
        assertEquals("TEL:03-1234-5678\nwww.example.com", LineJoiner.join(listOf(block("TEL:03-1234-5678", "www.example.com"))))
    }

    @Test
    fun `the text of a list goes on below itself and not below its mark`() {
        val list = block("・相手方が大学や研究機関などの場", "　合には費用の三割を控除すること", "・相手方がその他の場合には二割")
        assertEquals("・相手方が大学や研究機関などの場合には費用の三割を控除すること\n・相手方がその他の場合には二割", LineJoiner.join(listOf(list)))
    }

    @Test
    fun `a wider gap than usual separates paragraphs`() {
        val heading = block("週末に作りたい鶏肉と大根の煮物", pitch = 60)
        val recipe = block("大根は皮をむいて半月切りにして", "鶏肉は一口大に切ってから鍋に入", "れて中火で煮ること。", top = 180)
        assertEquals(
            "週末に作りたい鶏肉と大根の煮物\n大根は皮をむいて半月切りにして鶏肉は一口大に切ってから鍋に入れて中火で煮ること。",
            LineJoiner.join(listOf(OcrBlock(heading.lines + recipe.lines))),
        )
        val close = block("大根は皮をむいて半月切りにして", "鶏肉は一口大に切ってから鍋に入", "れて中火で煮ること。", top = 160)
        assertEquals((heading.lines + close.lines).joinToString("") { it.text }, LineJoiner.join(listOf(OcrBlock(heading.lines + close.lines))))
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
        val above = block("この製品は直射日光を避けて冷暗所に", "保存しておけば長持ちしますけれども", top = 100)
        val below = block("開封したあとは必ず冷蔵庫に入れてか", "らお早めに", top = 220)
        val first = "この製品は直射日光を避けて冷暗所に保存しておけば長持ちしますけれども"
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
    fun `a speech bubble with commas is still no newspaper`() {
        val bubble = block("そんな、", "まさか", "あの人が", "犯人だったなんて、", "信じられない").copy(isVertical = true)
        assertEquals("そんな、まさかあの人が犯人だったなんて、信じられない", LineJoiner.join(listOf(bubble)))
    }

    @Test
    fun `two blocks are judged by the lines of both`() {
        val above = block("この装置は個人情報を収集", "することがあり、利用規約", top = 100)
        val below = block("全文をよくお読みになり、", "同意の上お使いください。", top = 220)
        assertEquals("この装置は個人情報を収集することがあり、利用規約全文をよくお読みになり、同意の上お使いください。", LineJoiner.join(listOf(above, below)))
        val recipe = block("大根は皮をむいて半月切りにして", "鶏肉は一口大に切ってから鍋に入", "れて中火で煮ることをすすめる", top = 100)
        val broth = block("出汁は前の日に取っておいてから", "冷ましておくこと。", top = 300)
        assertEquals("大根は皮をむいて半月切りにして鶏肉は一口大に切ってから鍋に入れて中火で煮ることをすすめる\n出汁は前の日に取っておいてから冷ましておくこと。", LineJoiner.join(listOf(recipe, broth)))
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
