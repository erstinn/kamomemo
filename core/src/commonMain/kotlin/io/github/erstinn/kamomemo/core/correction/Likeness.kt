package io.github.erstinn.kamomemo.core.correction

import io.github.erstinn.kamomemo.core.text.isHiragana
import io.github.erstinn.kamomemo.core.text.toHiragana

/** In what way two characters can be mistaken for each other. */
internal enum class Likeness {
    /** They look the same in most typefaces, like 夕 and タ. Only the words around them tell which is meant. */
    TWINS,

    /** ば and ぱ. In small print, two dots and a ring are the same. */
    DOTS,

    /** The same kana, apart from the small marks: は and ば. */
    MARKS,

    /** Anything else, such as two kanji. */
    OTHER;

    companion object {
        private val twins: Map<Char, List<Char>> =
            "夕タ 口ロ 力カ 工エ 二ニ 一ー 八ハ 卜ト へヘ べベ ぺペ りリ 匕ヒ 又ヌ 厶ム 三ミ 才オ 千チ".split(' ')
                .flatMap { listOf(it[0] to it[1], it[1] to it[0]) }
                .groupBy({ it.first }, { it.second })

        /** Those with marks, and what they are without them. */
        private val marked =
            "かが きぎ くぐ けげ こご さざ しじ すず せぜ そぞ ただ ちぢ つづ てで とど はば ひび ふぶ へべ ほぼ はぱ ひぴ ふぷ へぺ ほぽ うゔ"
                .split(' ').associate { it[1] to it[0] }

        private const val DOTTED = "ばびぶべぼバビブベボ"
        private const val RINGED = "ぱぴぷぺぽパピプペポ"

        fun twinsOf(char: Char) = twins[char].orEmpty()

        /** The kana with a ring for one with two dots, and the other way round. */
        fun otherDots(char: Char): Char? = RINGED.getOrNull(DOTTED.indexOf(char)) ?: DOTTED.getOrNull(RINGED.indexOf(char))

        fun of(a: Char, b: Char) = when {
            b in twinsOf(a) -> TWINS
            b == otherDots(a) -> DOTS
            a.isHiragana() == b.isHiragana() && withoutMarks(a) == withoutMarks(b) -> MARKS
            else -> OTHER
        }

        private fun withoutMarks(char: Char) = char.toString().toHiragana()[0].let { marked[it] ?: it }
    }
}
