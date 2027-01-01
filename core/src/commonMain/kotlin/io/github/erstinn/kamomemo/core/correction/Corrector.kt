package io.github.erstinn.kamomemo.core.correction

import io.github.erstinn.kamomemo.core.dict.Dictionary
import io.github.erstinn.kamomemo.core.ocr.Page
import io.github.erstinn.kamomemo.core.ocr.ReadCharacter
import io.github.erstinn.kamomemo.core.text.hasKanji
import io.github.erstinn.kamomemo.core.text.isHiragana
import io.github.erstinn.kamomemo.core.text.isKanji
import io.github.erstinn.kamomemo.core.text.isKatakana
import io.github.erstinn.kamomemo.core.text.twin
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
            doubts += doubtsAboutDots(part.value) { read.getOrNull(part.range.first + it) }
            var current = part.value
            for (change in capitalsIn(current) { read.getOrNull(part.range.first + it) }) {
                current = current.with(change)
                corrections += Correction(part.range.first + change.at, change.read, change.other)
            }
            fun best(isEnough: (Case) -> Boolean): Case? {
                val cost = tokenizer.cost(current)
                return doubts.map { Case(it, current, cost) }.filter(isEnough).maxByOrNull { it.gain }
            }
            while (doubts.isNotEmpty()) {
                // One at a time, because one can settle the next.
                val sure = best { it.isSure }
                val found = sure ?: best { it.isLikely } ?: break
                if (sure != null) current = sure.after
                corrections += found.doubt.changes.map { Correction(part.range.first + it.at, it.read, it.other) }
                doubts.removeAll { doubt -> doubt.changes.any { it.at in found.doubt.places } }
            }
            out.setRange(part.range.first, part.range.last + 1, current)
        }
        return Result(out.toString(), corrections.sortedBy { it.at })
    }

    private class Change(val at: Int, val read: Char, val other: Char)

    /** [share] is how much the text recognition thought of the other characters, compared with those it chose. */
    private class Doubt(val changes: List<Change>, val share: Float) {
        val places = changes.map { it.at }
        val likeness = Likeness.of(changes[0].read, changes[0].other)
    }

    private fun shareOf(other: Char, read: ReadCharacter?) = read?.others?.firstOrNull { it.text == "$other" }?.let { it.sureness / read.sureness } ?: 0f

    private fun doubtsAbout(text: String, at: Int, read: ReadCharacter?): List<Doubt> {
        val char = text[at]
        if (!char.isWritten()) return emptyList()
        val twins = listOfNotNull(char.twin())
        val guesses = read?.others.orEmpty()
            .filter { it.text.length == 1 && it.text[0].isWritten() && it.text[0] != char }
            .associate { it.text[0] to it.sureness / read!!.sureness }
        val single = (twins.associateWith { 0f } + guesses).map { (other, share) -> Doubt(listOf(Change(at, char, other)), share) }
        // The same mistake can run through a whole word: コ一ヒ一.
        val repeated = twins.filter { it.isKatakana() }.mapNotNull { other ->
            val places = text.stretchAround(at) { it == char || it.isKatakana() }.filter { text[it] == char }
            if (places.size > 1 && places[0] == at) Doubt(places.map { Change(it, char, other) }, 0f) else null
        }
        return single + repeated
    }

    /** Several of them in one word: プラックポックス. */
    private fun doubtsAboutDots(text: String, read: (Int) -> ReadCharacter?): List<Doubt> = KATAKANA.findAll(text).toList().flatMap { word ->
        val changes = word.range.mapNotNull { at ->
            val other = Likeness.otherDots(text[at])
            if (other != null && shareOf(other, read(at)) > SLIGHT) Change(at, text[at], other) else null
        }
        if (changes.size !in 2..4) return@flatMap emptyList()
        (1 until (1 shl changes.size)).map { chosen -> changes.filterIndexed { i, _ -> chosen shr i and 1 == 1 } }
            .filter { it.size > 1 }
            .map { some -> Doubt(some, some.minOf { shareOf(it.other, read(it.at)) }) }
    }

    /** AI and Al look the same in most typefaces. Next to Fe or Cu, it is aluminium. */
    private fun capitalsIn(text: String, read: (Int) -> ReadCharacter?): List<Change> {
        val words = LATIN.findAll(text).toList()
        if (words.any { it.value.length == 2 && it.value[0].isUpperCase() && it.value[1].isLowerCase() && it.value != "Al" }) return emptyList()
        return words.filter { word -> word.value.any { it.isUpperCase() } && word.value.all { it.isUpperCase() || it == 'l' } }
            .flatMap { word -> word.range.filter { text[it] == 'l' && shareOf('I', read(it)) > DOUBTFUL } }
            .map { Change(it, 'l', 'I') }
    }

    private fun String.with(change: Change) = replaceRange(change.at, change.at + 1, change.other.toString())

    /** What speaks for one other character in a sentence. */
    private inner class Case(val doubt: Doubt, private val before: String, cost: Int) {
        private val at = doubt.places[0]
        val after = doubt.changes.fold(before) { text, change -> text.with(change) }
        val gain = cost - tokenizer.cost(after)

        val isSure get() = when (doubt.likeness) {
            Likeness.TWINS -> gain > GOOD && (isNewWord || isDoubtful && isBetterPlaced) || isClear || isDoubtful && isNewLongWord
            Likeness.DOTS -> gain > GOOD && (isDoubtful || doubt.share > SLIGHT && isLongKatakana) && isNewWord || isClear
            Likeness.MARKS -> gain > GOOD && isDoubtful && isNewWord || isClear
            Likeness.OTHER -> false
        }
        val isLikely get() = gain > GOOD && doubt.share > 0.03f && isNewWord

        /** The text recognition was not sure either. */
        private val isDoubtful get() = doubt.share > DOUBTFUL
        private val isClear get() = gain > LARGE && doubt.share > 0.3f && isNoShorterWord
        private val isLongKatakana get() = before[at].isKatakana() && before.stretchAround(at) { it.isKatakana() }.count() > 3
        private val word by lazy { wordAt(after, at) }
        private val isNewWord by lazy { word > 0 && wordAt(before, at) == 0 }

        /** To the tokenizer らーめん is nonsense, but JMdict has it. */
        private val isNewLongWord get() = word >= LONG && isNewWord
        private val isNoShorterWord by lazy { word > 0 && word >= wordAt(before, at) }
        private val isBetterPlaced get() = isOutOfPlace(before, at) && !isOutOfPlace(after, at)
    }

    /** Katakana keep to themselves: one alone among other characters is as odd as another one among katakana. */
    private fun isOutOfPlace(text: String, at: Int): Boolean {
        val before = text.getOrNull(at - 1)
        // すごーい
        if (text[at] == 'ー' && before.isHiragana()) return false
        return text[at].isKatakana() != (before.isKatakana() || text.getOrNull(at + 1).isKatakana())
    }

    /** The length of the longest word around the character. One character by itself always is one, so that counts for nothing. */
    private fun wordAt(text: String, at: Int): Int {
        // ハンバーグ as a whole, not just バー. But ピリ辛 is a word as well.
        val whole = if (text[at].isKatakana()) text.stretchAround(at) { it.isKatakana() } else at..at
        var longest = if (text[at].isKatakana() && isMadeOfWords(text.substring(whole))) whole.count() else 0
        for (start in max(0, at - LONGEST + 2)..whole.first) {
            for (end in max(whole.last + 1, start + max(2, longest + 1))..min(text.length, start + LONGEST)) {
                if (!text.substring(start, end).all { it.isWritten() }) break
                if (isWord(text.substring(start, end))) longest = end - start
            }
        }
        // らーめん is a word, but among hiragana there is always something like ねー to be found.
        return if (longest < LONG && whole.all { text[it] == 'ー' }) 0 else longest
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

        const val DOUBTFUL = 0.1f

        /** Between two dots and a ring, even that much means that they were hard to see. */
        const val SLIGHT = 0.003f

        /** The longest word to look for, and what does not come about by chance. */
        const val LONGEST = 10
        const val LONG = 4

        val KATAKANA = Regex("[ァ-ヴー]{4,}")
        val LATIN = Regex("[A-Za-z0-9]+")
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
