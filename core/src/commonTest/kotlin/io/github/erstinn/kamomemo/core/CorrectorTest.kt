package io.github.erstinn.kamomemo.core

import io.github.erstinn.kamomemo.core.correction.Correction
import io.github.erstinn.kamomemo.core.correction.Corrector
import io.github.erstinn.kamomemo.core.correction.asText
import io.github.erstinn.kamomemo.core.correction.correctionsIn
import io.github.erstinn.kamomemo.core.correction.movedWith
import io.github.erstinn.kamomemo.core.ocr.Guess
import io.github.erstinn.kamomemo.core.ocr.ReadCharacter
import kotlin.random.Random
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class CorrectorTest {
    private val corrector by lazy { Corrector(TestData.tokenizer, TestData.dictionary) }

    /** The network was sure of all characters, except that some could also be [others]. */
    private fun correct(text: String, vararg others: Pair<Int, Guess>) =
        corrector.correct(text, text.mapIndexed { i, c -> ReadCharacter(c.toString(), 0f, 0.8f, others.filter { it.first == i }.map { it.second }) })

    @Test
    fun `look-alikes become what makes a word`() {
        val misread = mapOf(
            // Katakana for kanji.
            "タ方に家に帰る。" to "夕方に家に帰る。",
            "駅の入ロで待つ。" to "駅の入口で待つ。",
            "エ場で働いている。" to "工場で働いている。",
            "ニ階に上がる。" to "二階に上がる。",
            "もうー度言ってください。" to "もう一度言ってください。",
            "駅へー人で行った。" to "駅へ一人で行った。",
            // Kanji for katakana.
            "夕クシーを呼ぶ。" to "タクシーを呼ぶ。",
            "口シア語を習う。" to "ロシア語を習う。",
            "力メラを買った。" to "カメラを買った。",
            "工レベーターに乗る。" to "エレベーターに乗る。",
            "テレビの二ュースを見る。" to "テレビのニュースを見る。",
            "コ一ヒ一を飲む。" to "コーヒーを飲む。",
            "リ一ダ一が決める。" to "リーダーが決める。",
            // Hiragana and katakana.
            "ヘやを片付ける。" to "へやを片付ける。",
            "とリあえず座る。" to "とりあえず座る。",
        )
        for ((read, printed) in misread) {
            val result = correct(read)
            assertEquals(printed, result.text)
            assertEquals(read, result.corrections.fold(result.text) { text, correction -> correction.toggledIn(text) }, "What was read can be had back")
        }
    }

    @Test
    fun `correct text is left alone`() {
        val texts = listOf(
            // The look-alikes themselves, as they should be.
            "夕方、タクシーで口コミの店へ行った。", "一カ月に二回、カナダの工場から部品が届く。", "力士はカレーを二杯食べた。",
            "ロの字とコの字に机を並べる。", "ア、イ、ウ、エ、オの順に答えなさい。", "三人でミカンを八つ食べた。",
            // Names, slang and words that no dictionary has.
            "田口さんとタロさんはカラオケに行った。", "ぴえんな気持ちでエモい写真を撮った。", "ポケモンGOのニャースをゲットだぜ！",
            "マジ卍って言ってた。", "すごーい、めっちゃうまい！", "ググったらすぐ出てきた。",
        )
        for (text in texts) {
            val result = correct(text)
            assertEquals(text, result.text)
            assertTrue(result.corrections.isEmpty(), text)
        }
    }

    @Test
    fun `small marks and single characters need the network's own doubt`() {
        assertEquals("昼にハンバーグを食べた。", correct("昼にハンバークを食べた。", 6 to Guess("グ", 0.3f)).text)
        assertEquals("昼にハンバークを食べた。", correct("昼にハンバークを食べた。").text)
        assertEquals("学校へ行く。", correct("学校ヘ行く。", 2 to Guess("へ", 0.2f)).text)
        assertEquals("学校ヘ行く。", correct("学校ヘ行く。").text)
    }

    @Test
    fun `a long word is one even if only JMdict has it`() {
        assertEquals("塩らーめん", correct("塩ら一めん", 2 to Guess("ー", 0.3f)).text)
        // The network had no doubt, or the word is so short that it means nothing.
        assertEquals("塩ら一めん", correct("塩ら一めん").text)
        assertEquals("それは一つ", correct("それは一つ", 3 to Guess("ー", 0.3f)).text)
    }

    @Test
    fun `for two dots or a ring a little doubt is enough`() {
        assertEquals("バイアスがある。", correct("パイアスがある。", 0 to Guess("バ", 0.01f)).text)
        assertEquals("ブラックボックスになる。", correct("プラックポックスになる。", 0 to Guess("ブ", 0.005f), 4 to Guess("ボ", 0.2f)).text)
        // Without any, it is a name. And a missing mark is easier to see.
        assertEquals("パイアスがある。", correct("パイアスがある。").text)
        assertEquals("ガノンが来た。", correct("ガノンが来た。", 0 to Guess("カ", 0.02f)).text)
        assertEquals("ピリ辛のコーン", correct("ピリ辛のコーン", 0 to Guess("ビ", 0.5f)).text)
    }

    @Test
    fun `AI is not aluminium`() {
        assertEquals("生成AIの課題", correct("生成Alの課題", 3 to Guess("I", 0.3f)).text)
        assertEquals("AIとITの話", correct("AlとlTの話", 1 to Guess("I", 0.3f), 3 to Guess("I", 0.6f)).text)
        assertEquals("AlとFeを混ぜる。", correct("AlとFeを混ぜる。", 1 to Guess("I", 0.3f)).text)
        assertEquals("Alice in Wonderland", correct("Alice in Wonderland", 1 to Guess("I", 0.3f)).text)
        assertEquals("生成Alの課題", correct("生成Alの課題").text)
    }

    @Test
    fun `characters that do not look alike are only pointed out`() {
        val result = correct("本の返却は気送営による。", 7 to Guess("管", 0.3f))
        assertEquals("本の返却は気送営による。", result.text)
        assertEquals(listOf(Correction(7, '営', '管')), result.corrections)
    }

    @Test
    fun `every sentence of a page is looked at`() {
        val result = correct("タ方に帰る。\n「入ロはどこ？」と聞く。")
        assertEquals("夕方に帰る。\n「入口はどこ？」と聞く。", result.text)
        assertEquals(listOf(0, 9), result.corrections.map { it.at })
    }

    @Test
    fun `the text that was read can always be had back`() {
        val random = Random(1)
        val signs = "夕タ口ロ力カ工エ二ニ一ー八ハへヘべベりリ人入日曰てマは方に家車場学校。、\n aア"
        var made = 0
        repeat(400) {
            val read = List(random.nextInt(1, 40)) { signs.random(random) }.joinToString("")
            val others = List(random.nextInt(8)) { random.nextInt(read.length) to Guess(signs.random(random).toString(), random.nextFloat() * 0.8f) }
            val result = correct(read, *others.toTypedArray())
            val (inText, pointedOut) = result.corrections.partition { it.isMadeIn(result.text) }
            assertEquals(read, inText.fold(result.text) { text, correction -> correction.toggledIn(text) })
            assertTrue(pointedOut.all { read[it.at] == it.read && result.text[it.at] == it.read })
            assertEquals(result.corrections.size, result.corrections.distinctBy { it.at }.size)
            assertEquals(result.corrections, correctionsIn(result.corrections.asText()))
            made += inText.size
        }
        assertTrue(made > 50, "Only $made corrections")
    }

    @Test
    fun `corrections can be swapped and stored`() {
        val correction = Correction(1, 'ロ', '口')
        assertEquals("入ロ", correction.toggledIn("入口"))
        assertEquals("入口", correction.toggledIn("入ロ"))
        val both = listOf(correction, Correction(120, '\'', '゛'))
        assertEquals(both, correctionsIn(both.asText()))
        assertEquals(emptyList(), correctionsIn(emptyList<Correction>().asText()))
    }

    @Test
    fun `corrections stay with their characters when the text is edited`() {
        val corrections = listOf(Correction(1, 'ロ', '口'), Correction(5, 'タ', '夕'))
        fun moved(after: String) = corrections.movedWith("入口から、夕方", after).map { it.at }
        assertEquals(listOf(3, 7), moved("駅の入口から、夕方"))
        assertEquals(listOf(1, 3), moved("入口、夕方"))
        assertEquals(listOf(1, 5), moved("入口から、夕方に"))
        assertEquals(listOf(5), moved("出ロから、夕方"))
        assertEquals(emptyList(), moved(""))
    }
}
