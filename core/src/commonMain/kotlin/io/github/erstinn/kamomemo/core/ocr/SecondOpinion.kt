package io.github.erstinn.kamomemo.core.ocr

import io.github.erstinn.kamomemo.core.text.isJapanese
import io.github.erstinn.kamomemo.core.text.twin
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min

/**
 * Asks a second network about a line in which the first one is unsure of a character.
 *
 * The first has learned books and newspapers, this one signs, packages and screens. Each is good where
 * the other is weak, and they rarely make the same mistake. So a character that both think possible is
 * better than one that only one of them believes in, and where they see nothing alike, there is usually
 * nothing to read.
 */
class SecondOpinion(characters: String, load: () -> Network) {

    /** A clear page never needs it. */
    private val network by lazy(load)

    /** The network answers with numbers. 0 is the gap between two characters. */
    private val characters = alphabet(characters)

    /** [line] is what the first network has read at [place]. */
    fun on(line: List<ReadCharacter>, source: PixelSource, place: Slab): List<ReadCharacter> {
        if (line.isNotEmpty() && line.all { it.sureness >= SURE }) return line
        return combined(line, read(Strip.pixels(source, place, HEIGHT)), place.length / place.thickness)
    }

    /** The network goes along the line in narrow slices and names what it sees in each of them. */
    private fun read(line: Pixels): List<ReadCharacter> {
        val width = max(line.width, NARROWEST)
        val padded = if (width == line.width) line else Pixels(width, HEIGHT, IntArray(width * HEIGHT) { i ->
            val x = i % width
            if (x < line.width) line.colors[i / width * line.width + x] else GREY
        })
        val (found, sureness) = network.run(padded.layers(redFirst = false) { value, _ -> value / 127.5f - 1 }, intArrayOf(1, 3, HEIGHT, width))
        val slices = found.size / GUESSES
        val out = ArrayList<ReadCharacter>()
        var start = 0
        while (start < slices) {
            var end = start + 1
            while (end < slices && found[end * GUESSES] == found[start * GUESSES]) end++
            if (found[start * GUESSES] != GAP) {
                // A character can be as wide as several slices. Where it is seen best counts.
                val best = (start until end).maxBy { sureness[it * GUESSES] } * GUESSES
                val guesses = (best until best + GUESSES).filter { found[it] != GAP }.map { Guess(characters[found[it].toInt() - 1], sureness[it]) }
                val at = (start + end) / 2f / slices * width / line.width
                out += ReadCharacter(guesses[0].text, min(1f, at), guesses[0].sureness, guesses.drop(1))
            }
            start = end
        }
        // Japanese has no spaces between words.
        return out.filterIndexed { i, one ->
            one.text.isNotBlank() || !(out.getOrNull(i - 1)?.text?.last().isJapanese() && out.getOrNull(i + 1)?.text?.first().isJapanese())
        }
    }

    internal companion object {
        private const val HEIGHT = 48
        private const val NARROWEST = 160
        private const val GREY = 0x808080
        private const val GUESSES = 6
        private const val GAP = 0f
        private const val SURE = 0.9f
        private const val CLEAR = 0.85f
        private const val NONSENSE = 0.5f
        private const val LIKELY = 0.5f
        private const val FEW = 2

        /** The share of the characters that are alike by chance. */
        private const val CHANCE = 0.2f

        /** What a character still counts that one of the networks did not think of. */
        private const val UNLIKELY = 0.02f

        /** One reading out of two. [length] is that of the line, compared with its thickness. */
        fun combined(read: List<ReadCharacter>, second: List<ReadCharacter>, length: Float): List<ReadCharacter> {
            val first = if (repeatsItself(read) && !repeatsItself(second)) emptyList() else read
            val surer = if (LineReader.sureness(second) > LineReader.sureness(first)) second else first
            val sureness = LineReader.sureness(surer)
            if (sureness < NONSENSE) return emptyList()
            val pairs = paired(first, second, length)
            val alike = pairs.count { (a, b) -> a != null && b != null && shape(a.text) == shape(b.text) }
            if (alike <= max(first.size, second.size) * CHANCE) return if (sureness < CLEAR) emptyList() else surer
            // To both of them, three circles in a drawing look like an 8.
            if (pairs.size <= FEW && min(LineReader.sureness(first), LineReader.sureness(second)) < NONSENSE) return emptyList()
            return pairs.mapNotNull { (a, b) ->
                when {
                    a != null && b != null -> both(a, b)
                    // One of them has seen nothing here.
                    a != null -> a.takeIf { it.sureness > if (surer === first) LIKELY else SURE }
                    else -> b?.takeIf { it.sureness > if (surer === second) LIKELY else SURE }
                }
            }
        }

        /** Where there is nothing to read, the first network can name the same digit or stroke again and again. */
        private fun repeatsItself(line: List<ReadCharacter>) = line.windowed(MANY)
            .any { run -> run.all { it.text == run[0].text } && run[0].text[0].let { it < '\u0080' && it !in MAY_REPEAT } }

        /**
         * What a character is if both are right to doubt what they doubt. The first one has learned far
         * more Japanese, so the second has no say in which of two twins is meant.
         */
        private fun both(a: ReadCharacter, b: ReadCharacter): ReadCharacter {
            fun ReadCharacter.guesses() = listOf(Guess(text, sureness)) + others
            fun ReadCharacter.chance(isMeant: (String) -> Boolean) = max(UNLIKELY, guesses().firstOrNull { isMeant(it.text) }?.sureness ?: 0f)
            val guesses = (a.guesses() + b.guesses()).distinctBy { plain(it.text) }
                .map { one -> Guess(one.text, a.chance { plain(it) == plain(one.text) } * b.chance { shape(it) == shape(one.text) }) }
                .sortedByDescending { it.sureness }
            val all = guesses.sumOf { it.sureness.toDouble() }.toFloat()
            return ReadCharacter(guesses[0].text, a.at, guesses[0].sureness / all, guesses.drop(1).take(GUESSES).map { Guess(it.text, it.sureness / all) })
        }

        /** Which characters of the two readings stand in the same place. */
        private fun paired(first: List<ReadCharacter>, second: List<ReadCharacter>, length: Float): List<Pair<ReadCharacter?, ReadCharacter?>> {
            fun different(a: ReadCharacter, b: ReadCharacter) =
                (if (shape(a.text) == shape(b.text)) 0f else 1f) + min(2f, abs(a.at - b.at) * length) / 2
            // The cheapest way to get through both, from the end to the start.
            val cost = Array(first.size + 1) { i -> FloatArray(second.size + 1) { j -> (first.size - i + second.size - j) * ALONE } }
            for (i in first.indices.reversed()) for (j in second.indices.reversed())
                cost[i][j] = minOf(cost[i + 1][j + 1] + different(first[i], second[j]), cost[i + 1][j] + ALONE, cost[i][j + 1] + ALONE)
            val out = ArrayList<Pair<ReadCharacter?, ReadCharacter?>>()
            var i = 0
            var j = 0
            while (i < first.size || j < second.size) {
                val a = first.getOrNull(i)
                val b = second.getOrNull(j)
                when {
                    a != null && b != null && cost[i][j] == cost[i + 1][j + 1] + different(a, b) -> { out += a to b; i++; j++ }
                    a != null && (b == null || cost[i][j] == cost[i + 1][j] + ALONE) -> { out += a to null; i++ }
                    else -> { out += null to b; j++ }
                }
            }
            return out
        }

        private const val ALONE = 0.8f
        private const val MANY = 5
        private const val MAY_REPEAT = ".-~=_*!?w"

        /** The same for characters that are only told apart by the words around them, such as っ and ツ or 一 and ー. */
        private fun shape(text: String): Char {
            val large = LARGE.getOrElse(SMALL.indexOf(text[0])) { text[0] }
            return plain(minOf(large, large.twin() ?: large).toString())
        }

        private const val SMALL = "ぁぃぅぇぉっゃゅょゎァィゥェォッャュョヮヵヶ"
        private const val LARGE = "あいうえおつやゆよわアイウエオツヤユヨワカケ"

        /** Many signs have a narrow and a wide form or look the same as another, and each network has learned its own. */
        private fun plain(text: String): Char = when (val c = text[0]) {
            in '！'..'～' -> c - 0xFEE0
            '〜' -> '~'
            '、' -> ','
            '。' -> '.'
            'ー', '‐', '‑', '–', '—', '―', '─', '−' -> '-'
            '“', '”', '〝', '〟' -> '"'
            '‘', '’', '´', '`' -> '\''
            else -> c
        }
    }
}
