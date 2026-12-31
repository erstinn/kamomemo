package io.github.erstinn.kamomemo.core

import io.github.erstinn.kamomemo.core.text.SentenceSplitter
import io.github.erstinn.kamomemo.core.vocab.VocabAnalyzer
import io.github.erstinn.kamomemo.core.vocab.VocabFilter
import io.github.erstinn.kamomemo.core.vocab.VocabWord
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** Runs the tokenizer and the shipped dictionary over real sentences. */
class VocabAnalyzerTest {
    private fun words(text: String, vararg splits: String): List<VocabWord> =
        analyzer.analyze(SentenceSplitter.split(text), splits.toSet())

    private fun forms(text: String, vararg splits: String) = words(text, *splits).map { it.form }

    private fun word(text: String, form: String) = words(text).single { it.form == form }

    @Test
    fun `bank notice`() = assertEquals(
        listOf("来月", "電気料金", "支払い", "口座振替", "利用", "いただける"),
        forms("来月から電気料金のお支払いは口座振替をご利用いただけます。"),
    )

    @Test
    fun `drops particles and auxiliaries and pronouns and numbers and punctuation`() = assertEquals(
        listOf("毎日", "図書館", "本", "読む"),
        forms("彼女は毎日、図書館で三冊の本を読んでいます。"),
    )

    @Test
    fun `counters go with their number`() = assertEquals(
        listOf("薬", "食後", "服用"),
        forms("この薬は食後に１日３回服用してください。"),
    )

    @Test
    fun `suru after a noun is not a word of its own`() =
        assertEquals(listOf("同意"), forms("これに同意する"))

    @Test
    fun `verbs and adjectives are shown in dictionary form with its reading`() {
        val words = words("学校へ行ったが、手紙が来なくて寂しかった。").associate { it.form to it.reading }
        assertEquals("いく", words["行く"])
        assertEquals("くる", words["来る"])
        assertEquals("さびしい", words["寂しい"])
    }

    @Test
    fun `potential forms lead back to the plain verb`() {
        val word = word("二十四時間以内に振り込めない場合は、手数料が発生します。", "振り込む")
        assertEquals("ふりこむ", word.reading)
        assertTrue("v5m" in word.senses.first().partOfSpeech)
    }

    @Test
    fun `words in kana have no separate reading`() = assertNull(word("データが消えた。", "データ").reading)

    @Test
    fun `each word is listed once whatever its spelling`() {
        assertEquals(listOf("ネコ", "かわいい", "飼う"), forms("ネコはかわいい。ねこを飼った。猫を飼う。"))
        assertEquals(1, words("出来ることをする。できることをする。").size)
    }

    @Test
    fun `a word belongs to the first sentence that uses it`() {
        val words = words("本日は休業です。\n明日は営業します。\n本日の営業は終了しました。").associate { it.form to it.sentenceIndex }
        assertEquals(mapOf("本日" to 0, "休業" to 0, "明日" to 1, "営業" to 1, "終了" to 2), words)
    }

    @Test
    fun `merges nouns into the longest compound in the dictionary`() {
        val transfer = word("口座振替の手続き", "口座振替")
        assertEquals(listOf("口座", "振替"), transfer.parts)
        assertEquals("こうざふりかえ", transfer.reading)
        assertEquals(listOf("個人情報保護方針"), forms("個人情報保護方針"))
        assertEquals(listOf("再起動"), forms("再起動する"))
        assertEquals(listOf("感染症対策", "徹底"), forms("感染症対策を徹底する"))
    }

    @Test
    fun `nouns that form no dictionary word stay apart`() =
        assertEquals(listOf("定期", "総会"), forms("第3回定期総会"))

    @Test
    fun `nouns on both sides of a particle are not merged`() =
        assertEquals(listOf("口座", "振替"), forms("口座の振替"))

    @Test
    fun `a compound can be split`() {
        val parts = words("口座振替の手続き", "口座振替").take(2)
        assertEquals(listOf("口座", "振替"), parts.map { it.form })
        assertEquals(listOf("こうざ", "ふりかえ"), parts.map { it.reading })
        assertTrue(parts.all { it.splitFrom == "口座振替" })
    }

    @Test
    fun `splitting a long compound can leave a shorter one which splits again`() {
        val once = words("感染症対策", "感染症対策")
        assertEquals(listOf("感染症", "対策"), once.map { it.form })
        val twice = words("感染症対策", "感染症対策", "感染症")
        assertEquals(listOf("感染", "症", "対策"), twice.map { it.form })
        assertTrue(twice.all { it.splitFrom != null })
    }

    @Test
    fun `splitting one compound leaves its neighbours alone`() =
        assertEquals(listOf("電気", "料金", "口座振替"), forms("電気料金の口座振替", "電気料金"))

    @Test
    fun `conjugation tells homographs apart`() {
        assertTrue(word("公園に猫がいる。", "いる").senses.first().glosses.first().startsWith("to be (of animate"))
        assertTrue(word("許可がいります。", "いる").senses.first().glosses.first().startsWith("to be needed"))
    }

    @Test
    fun `an ambiguous reading keeps the other candidates`() {
        val readings = word("ドアが開いた。", "開く").entries.map { it.kana.first().text }
        assertTrue(readings.containsAll(listOf("あく", "ひらく")), readings.toString())
    }

    @Test
    fun `a word without an entry is still shown`() {
        val name = word("田中さんはスマホを忘れたらしい。", "田中")
        assertEquals("たなか", name.reading)
        assertTrue(name.entries.isEmpty())
    }

    @Test
    fun `latin text and stray kana are not words`() =
        assertEquals(emptyList<String>(), forms("https://example.jp ABC 123 ぬ ・・・"))

    @Test
    fun `half-width katakana is understood`() = assertEquals(listOf("データ通信"), forms("ﾃﾞｰﾀ通信"))

    @Test
    fun `level filter hides easier words and keeps unlisted ones`() {
        val all = words("学校で契約の口座振替を確認した。")
        fun shown(filter: VocabFilter) = all.filter(filter::accepts).map { it.form }

        assertEquals(listOf("学校", "契約", "口座振替", "確認"), shown(VocabFilter()))
        assertEquals(5, all.first { it.form == "学校" }.jlpt)
        assertFalse("学校" in shown(VocabFilter(level = 4)))
        assertNull(all.first { it.form == "口座振替" }.jlpt)
        assertTrue("口座振替" in shown(VocabFilter(level = 1)))
        assertFalse("口座振替" in shown(VocabFilter(level = 1, showUnlisted = false)))
    }

    @Test
    fun `known words are hidden in every spelling`() {
        val known = VocabFilter(knownKeys = setOf(word("猫がいる", "猫").key))
        assertTrue(words("ネコとねこ").none(known::accepts))
    }

    @Test
    fun `parts of a split compound are shown whatever their level`() {
        val parts = words("電気料金", "電気料金")
        assertEquals(listOf("電気", "料金"), parts.filter(VocabFilter(level = 1)::accepts).map { it.form })
        assertEquals(listOf("料金"), parts.filter(VocabFilter(knownKeys = setOf(parts[0].key))::accepts).map { it.form })
    }

    private companion object {
        val analyzer = VocabAnalyzer(TestData.dictionary, TestData.tokenizer)
    }
}
