package io.github.erstinn.kamomemo.core.vocab

import com.atilika.kuromoji.ipadic.Token
import com.atilika.kuromoji.ipadic.Tokenizer
import io.github.erstinn.kamomemo.core.dict.Dictionary
import io.github.erstinn.kamomemo.core.text.hasKanji
import io.github.erstinn.kamomemo.core.text.isHiragana
import io.github.erstinn.kamomemo.core.text.isJapanese
import io.github.erstinn.kamomemo.core.text.isKana
import io.github.erstinn.kamomemo.core.text.toHiragana
import io.github.erstinn.kamomemo.core.text.widenHalfWidthKatakana

/** Finds the words worth noting in a list of sentences. Loads the IPADIC model when created. */
class VocabAnalyzer(private val dictionary: Dictionary) {
    private val tokenizer = Tokenizer()
    private val matcher = EntryMatcher(dictionary)

    /**
     * Every word in the order it first appears, each once. Use [VocabFilter] to hide some.
     *
     * [splits] holds the compounds that must not be merged.
     */
    fun analyze(sentences: List<String>, splits: Set<String> = emptySet()): List<VocabWord> {
        val words = LinkedHashMap<String, VocabWord>()
        sentences.forEachIndexed { index, sentence ->
            for (word in analyzeSentence(sentence.widenHalfWidthKatakana(), index, splits)) {
                val existing = words[word.key]
                // A split must stay visible as one, so that it can be undone.
                if (existing == null) words[word.key] = word
                else if (existing.splitFrom == null && word.splitFrom != null) {
                    words[word.key] = existing.copy(splitFrom = word.splitFrom)
                }
            }
        }
        return words.values.toList()
    }

    private fun analyzeSentence(sentence: String, index: Int, splits: Set<String>): List<VocabWord> {
        val tokens = tokenizer.tokenize(sentence)
        val words = mutableListOf<VocabWord>()
        var i = 0
        var inNumber = false
        while (i < tokens.size) {
            val token = tokens[i]
            // 3 + 冊 + 目: a counter belongs to its number.
            inNumber = token.isNumber() || token.isNumberPrefix() || inNumber && token.isNounSuffix()
            if (inNumber) {
                i++
                continue
            }
            if (!token.isCompoundPart()) {
                simpleWord(token, index)?.let(words::add)
                i++
                continue
            }
            var end = i + 1
            while (end < tokens.size && tokens[end].isCompoundPart()) end++
            words += nounRun(tokens.subList(i, end), index, splits)
            i = end
        }
        return words
    }

    /** Merges the longest stretches of a run of nouns that the dictionary knows as one word. */
    private fun nounRun(run: List<Token>, index: Int, splits: Set<String>): List<VocabWord> {
        val words = mutableListOf<VocabWord>()
        var start = 0
        var splitEnd = 0
        var splitFrom: String? = null
        while (start < run.size) {
            if (start >= splitEnd) {
                splitEnd = (run.size downTo start + 2).firstOrNull { run.surface(start, it) in splits } ?: start
                splitFrom = if (splitEnd > start) run.surface(start, splitEnd) else null
            }
            val longest = if (splitFrom != null) splitEnd else run.size
            val end = (longest downTo start + 2).firstOrNull { end ->
                val compound = run.surface(start, end)
                compound !in splits && isCompoundInDictionary(compound)
            }
            if (end != null) {
                words += compound(run.subList(start, end), index).copy(splitFrom = splitFrom)
                start = end
            } else {
                val word = if (splitFrom != null) word(run[start], index) else simpleWord(run[start], index)
                word?.let { words += it.copy(splitFrom = splitFrom) }
                start++
            }
        }
        return words
    }

    private fun List<Token>.surface(start: Int, end: Int) = subList(start, end).joinToString("") { it.surface }

    /** Kana-only matches are mostly accidents, such as two particles read as nouns. */
    private fun isCompoundInDictionary(text: String) = !text.all { it.isHiragana() } && dictionary.lookup(text).isNotEmpty()

    private fun compound(parts: List<Token>, index: Int): VocabWord {
        val form = parts.joinToString("") { it.surface }
        val reading = parts.joinToString("") { it.kanaReading() ?: "" }
        return matcher.word(form, reading, WordClass.NOUN, index).copy(parts = parts.map { it.surface })
    }

    private fun simpleWord(token: Token, index: Int): VocabWord? {
        if (!token.isWorthNoting()) return null
        val word = word(token, index) ?: return null
        // Without an entry, a scrap of kana is a recognition error rather than a word.
        if (word.entries.isEmpty() && (word.form.length == 1 || word.form.all { it.isHiragana() })) return null
        return word
    }

    private fun word(token: Token, index: Int): VocabWord? {
        if (token.surface.none { it.isJapanese() }) return null
        val base = token.baseForm.takeUnless { it == "*" } ?: token.surface
        val reading = if (token.conjugationType.startsWith("カ変")) "くる" else token.kanaReading()
        return matcher.word(base, reading, token.wordClass(), index)
    }

    private fun Token.kanaReading(): String? = when {
        surface.isKana() -> surface.toHiragana()
        reading == "*" -> null
        else -> reading.toHiragana()
    }

    private fun Token.wordClass() = when (partOfSpeechLevel1) {
        "動詞" -> when {
            conjugationType.startsWith("一段") -> WordClass.ICHIDAN
            conjugationType.startsWith("五段") -> WordClass.GODAN
            else -> WordClass.OTHER_VERB
        }
        "形容詞" -> WordClass.ADJECTIVE
        "副詞" -> WordClass.ADVERB
        "名詞" -> WordClass.NOUN
        else -> WordClass.OTHER
    }

    private fun Token.isNumber() = partOfSpeechLevel1 == "名詞" && partOfSpeechLevel2 == "数"

    private fun Token.isNumberPrefix() = partOfSpeechLevel1 == "接頭詞" && partOfSpeechLevel2 == "数接続"

    private fun Token.isNounSuffix() = partOfSpeechLevel1 == "名詞" && partOfSpeechLevel2 == "接尾"

    private fun Token.isCompoundPart(): Boolean {
        if (surface.none { it.isJapanese() && it.isLetter() }) return false
        return when (partOfSpeechLevel1) {
            "名詞" -> partOfSpeechLevel2 in COMPOUND_NOUNS || isNounSuffix() && partOfSpeechLevel3 !in GRAMMATICAL_SUFFIXES
            // 再 + 起動, but not the polite お and ご.
            "接頭詞" -> surface.hasKanji() && surface != "御"
            else -> false
        }
    }

    private fun Token.isWorthNoting(): Boolean = when (partOfSpeechLevel1) {
        "名詞" -> when (partOfSpeechLevel2) {
            "代名詞", "数", "非自立", "特殊", "動詞非自立的" -> false
            "接尾" -> partOfSpeechLevel3 !in GRAMMATICAL_SUFFIXES && surface.hasKanji()
            else -> true
        }
        "接頭詞" -> surface.hasKanji() && surface != "御"
        // する after a noun only turns it into a verb.
        "動詞" -> partOfSpeechLevel2 == "自立" && baseForm != "する"
        "形容詞" -> partOfSpeechLevel2 == "自立" && baseForm != "ない"
        "副詞", "接続詞", "感動詞" -> true
        // この and その point at things like pronouns do; 大きな and あらゆる are words.
        "連体詞" -> !DEMONSTRATIVE.matches(surface)
        else -> false
    }

    private companion object {
        val COMPOUND_NOUNS = setOf("一般", "サ変接続", "形容動詞語幹", "副詞可能", "固有名詞", "ナイ形容詞語幹")
        val GRAMMATICAL_SUFFIXES = setOf("人名", "助数詞", "助動詞語幹", "特殊")
        val DEMONSTRATIVE = Regex("[こそあど](の|んな|ういう|うした|ういった)")
    }
}
