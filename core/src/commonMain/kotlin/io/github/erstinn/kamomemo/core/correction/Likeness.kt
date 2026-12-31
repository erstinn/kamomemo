package io.github.erstinn.kamomemo.core.correction

import io.github.erstinn.kamomemo.core.text.isHiragana
import io.github.erstinn.kamomemo.core.text.isKanji
import io.github.erstinn.kamomemo.core.text.toHiragana

/** In what way two characters can be mistaken for each other. */
internal enum class Likeness {
    /** They look the same in most typefaces, like 夕 and タ. Only the words around them tell which is meant. */
    TWINS,

    /** The same kana, apart from the small marks: は, ば and ぱ. */
    MARKS,

    /** The same kana, large and small. */
    SIZE,

    /** Two kanji. There are thousands, and many are words by themselves. */
    KANJI,

    /** Kana and something else. */
    KANA;

    companion object {
        private val twins: Map<Char, List<Char>> =
            "夕タ 口ロ 力カ 工エ 二ニ 一ー 八ハ 卜ト へヘ べベ ぺペ りリ 匕ヒ 又ヌ 厶ム 三ミ 才オ 千チ".split(' ')
                .flatMap { listOf(it[0] to it[1], it[1] to it[0]) }
                .groupBy({ it.first }, { it.second })

        private val marked = pairs("かが きぎ くぐ けげ こご さざ しじ すず せぜ そぞ ただ ちぢ つづ てで とど はば ひび ふぶ へべ ほぼ はぱ ひぴ ふぷ へぺ ほぽ うゔ")
        private val small = pairs("あぁ いぃ うぅ えぇ おぉ つっ やゃ ゆゅ よょ わゎ かゕ けゖ")

        /** The second of each two, with the first one. */
        private fun pairs(text: String) = text.split(' ').associate { it[1] to it[0] }

        fun twinsOf(char: Char) = twins[char].orEmpty()

        fun of(a: Char, b: Char): Likeness {
            if (b in twinsOf(a)) return TWINS
            if (a.isKanji() && b.isKanji()) return KANJI
            if (a.isHiragana() != b.isHiragana()) return KANA
            val x = a.toString().toHiragana()[0]
            val y = b.toString().toHiragana()[0]
            return when {
                (marked[x] ?: x) == (marked[y] ?: y) -> MARKS
                (small[x] ?: x) == (small[y] ?: y) -> SIZE
                else -> KANA
            }
        }
    }
}
