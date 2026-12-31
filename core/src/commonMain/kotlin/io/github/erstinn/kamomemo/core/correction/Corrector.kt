package io.github.erstinn.kamomemo.core.correction

import io.github.erstinn.kamomemo.core.dict.Dictionary
import io.github.erstinn.kamomemo.core.ocr.Page
import io.github.erstinn.kamomemo.core.ocr.ReadCharacter
import io.github.erstinn.kamomemo.core.text.hasKanji
import io.github.erstinn.kamomemo.core.text.isHiragana
import io.github.erstinn.kamomemo.core.text.isKanji
import io.github.erstinn.kamomemo.core.text.isKatakana
import io.github.erstinn.kamomemo.core.vocab.Tokenizer
import kotlin.math.max
import kotlin.math.min

/**
 * Finds characters that were taken for similar ones, such as the katakana タ in タ方, by the words
 * around them.
 *
 * It only ever puts one character in the place of one other that looks nearly the same. The
 * sentence has to be a good deal likelier that way, and there has to be a word that was not there
 * before. So a name, slang or a rare word stays as it was read. What the text recognition had
 * thought of besides, but which looks different, is only pointed out.
 *
 * These limits were set with sentences that the networks had read from pictures: of ten
 * corrections, about nine are right.
 */
class Corrector(private val tokenizer: Tokenizer, private val dictionary: Dictionary) {

    /** Those [corrections] that are sure enough are made in [text]. The others are only worth a look. */
    class Result(val text: String, val corrections: List<Correction>)

    fun correct(page: Page): Result = correct(page.text, page.characters)

    /** [read] is what the text recognition says about each place in the text. */
    fun correct(text: String, read: List<ReadCharacter?>): Result {
        val out = StringBuilder(text)
        val corrections = ArrayList<Correction>()
        for (part in PART.findAll(text)) {
            val doubts = part.range.flatMap { doubtsAbout(part.value, it - part.range.first, read.getOrNull(it)) }.toMutableList()
            var current = part.value
            fun best(isEnough: (Case) -> Boolean): Case? {
                val cost = tokenizer.cost(current)
                return doubts.map { Case(it, current, cost) }.filter(isEnough).maxByOrNull { it.gain }
            }
            while (doubts.isNotEmpty()) {
                // One at a time, because one can settle the next.
                val sure = best { it.isSure }
                val found = sure ?: best { it.isLikely } ?: break
                if (sure != null) current = sure.after
                corrections += found.doubt.places.map { Correction(part.range.first + it, found.doubt.read, found.doubt.other) }
                doubts.removeAll { doubt -> doubt.places.any { it in found.doubt.places } }
            }
            out.setRange(part.range.first, part.range.last + 1, current)
        }
        return Result(out.toString(), corrections.sortedBy { it.at })
    }

    /** [share] is how much the text recognition thought of the other character, compared with the one it chose. */
    private class Doubt(val places: List<Int>, val read: Char, val other: Char, val share: Float) {
        val likeness = Likeness.of(read, other)
    }

    private fun doubtsAbout(text: String, at: Int, read: ReadCharacter?): List<Doubt> {
        val char = text[at]
        if (!char.isWritten()) return emptyList()
        val twins = Likeness.twinsOf(char)
        val guesses = read?.others.orEmpty()
            .filter { it.text.length == 1 && it.text[0].isWritten() && it.text[0] != char }
            .associate { it.text[0] to it.sureness / read!!.sureness }
        val single = (twins.associateWith { 0f } + guesses).map { (other, share) -> Doubt(listOf(at), char, other, share) }
        // The same mistake can run through a whole word: コ一ヒ一.
        val repeated = twins.filter { it.isKatakana() }.mapNotNull { other ->
            val places = text.stretchAround(at) { it == char || it.isKatakana() }.filter { text[it] == char }
            if (places.size > 1 && places[0] == at) Doubt(places, char, other, 0f) else null
        }
        return single + repeated
    }

    /** What speaks for one other character in a sentence. */
    private inner class Case(val doubt: Doubt, private val before: String, cost: Int) {
        private val at = doubt.places[0]
        val after = doubt.places.fold(before) { text, place -> text.replaceRange(place, place + 1, doubt.other.toString()) }
        val gain = cost - tokenizer.cost(after)

        val isSure get() = when (doubt.likeness) {
            Likeness.TWINS -> gain > GOOD && (isNewWord || isDoubtful && isBetterPlaced) || isClear
            Likeness.MARKS -> gain > GOOD && isDoubtful && isNewWord || isClear
            Likeness.OTHER -> false
        }
        val isLikely get() = gain > GOOD && doubt.share > 0.03f && isNewWord

        /** The text recognition was not sure either. */
        private val isDoubtful get() = doubt.share > 0.1f
        private val isClear get() = gain > LARGE && doubt.share > 0.3f && isWord
        private val isWord by lazy { isWordAt(after, at) }
        private val isNewWord by lazy { isWord && !isWordAt(before, at) }
        private val isBetterPlaced get() = isOutOfPlace(before, at) && !isOutOfPlace(after, at)
    }

    /** Katakana keep to themselves: one alone among other characters is as odd as another one among katakana. */
    private fun isOutOfPlace(text: String, at: Int): Boolean {
        val before = text.getOrNull(at - 1)
        // すごーい
        if (text[at] == 'ー' && before.isHiragana()) return false
        return text[at].isKatakana() != (before.isKatakana() || text.getOrNull(at + 1).isKatakana())
    }

    /** Whether the character belongs to a word. One character by itself always is one, so that counts for nothing. */
    private fun isWordAt(text: String, at: Int): Boolean {
        if (text[at].isKatakana()) return isMadeOfWords(text.substring(text.stretchAround(at) { it.isKatakana() }))
        for (start in max(0, at - LONGEST + 2)..at) {
            for (end in max(at + 1, start + 2)..min(text.length, start + LONGEST)) {
                if (!text[end - 1].isWritten()) break
                if (isWord(text.substring(start, end))) return true
            }
        }
        return false
    }

    /** Katakana words are often joined together. */
    private fun isMadeOfWords(text: String): Boolean {
        val reached = BooleanArray(text.length + 1).also { it[0] = true }
        for (start in text.indices) {
            if (!reached[start]) continue
            for (end in start + 2..text.length) if (!reached[end] && isWord(text.substring(start, end))) reached[end] = true
        }
        return reached.last()
    }

    /** The tokenizer's list has names and inflected forms, JMdict has rarer words. */
    private fun isWord(text: String) = tokenizer.isWord(text) || isInDictionary(text)

    /** きょう is in the dictionary too, but it is usually written 今日. Such spellings would allow nearly anything. */
    private fun isInDictionary(word: String) = dictionary.lookup(word).any { entry ->
        if (word.hasKanji()) return@any entry.kanji.any { it.text == word && !it.searchOnly }
        val isUsual = entry.kanji.isEmpty() || word.all { it.isKatakana() } || "uk" in entry.senses.first().misc
        isUsual && entry.kana.any { it.text == word && !it.searchOnly }
    }

    private companion object {
        /** See [Tokenizer.cost]. */
        const val GOOD = 2000
        const val LARGE = 5000

        /** The longest word to look for. */
        const val LONGEST = 10

        val PART = Regex("""[^。、！？\n]+[。、！？]?""")

        fun Char.isWritten() = isHiragana() || isKatakana() || isKanji()

        inline fun String.stretchAround(at: Int, belongs: (Char) -> Boolean): IntRange {
            var start = at
            while (start > 0 && belongs(this[start - 1])) start--
            var end = at
            while (end + 1 < length && belongs(this[end + 1])) end++
            return start..end
        }
    }
}
