package io.github.erstinn.kamomemo.core.ocr

import io.github.erstinn.kamomemo.core.text.isJapanese
import io.github.erstinn.kamomemo.core.text.isKatakana
import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

/** One character as it was read. */
data class ReadCharacter(
    val text: String,
    /** Where it is along the line, from 0 to 1. */
    val at: Float,
    /** From 0 to 1. */
    val sureness: Float,
    /** What else it could be, the likeliest first. */
    val others: List<Guess> = emptyList(),
)

data class Guess(val text: String, val sureness: Float)

/** The characters that a network knows, from the file that came with it. */
internal fun alphabet(characters: String): List<String> = buildList {
    var i = 0
    while (i < characters.length) {
        val size = if (characters[i].isHighSurrogate()) 2 else 1
        add(
            when (val character = characters.substring(i, i + size)) {
                // In Japan the backslash has always been printed as a yen sign.
                "\\", "￥" -> "¥"
                "〜" -> "～"
                else -> character
            },
        )
        i += size
    }
}

/** Reads single lines, horizontal and vertical ones alike. */
class LineReader(private val network: Network, characters: String) {

    /** The network answers with numbers. 0 is the end of the line. */
    private val characters = alphabet(characters)

    /**
     * [tightly] leaves out the empty paper at both ends. Around one or two characters it is as wide as they
     * are, and the network, which has only learned whole lines, begins to see things in it.
     */
    fun read(strip: Strip, tightly: Boolean = false): List<ReadCharacter> {
        val print = if (tightly) strip.printed() else 0 until strip.width
        val width = print.last + 1 - print.first
        val line = withLikelyEnd(readInDoubt(strip.part(print.first, print.last + 1)))
        // What has no room there was made up.
        if (line.sumOf { roomFor(it.text) } * Strip.HEIGHT > (width + Strip.HEIGHT / 4) * MARGIN) return emptyList()
        return line.map { it.copy(at = (print.first + it.at * width) / strip.width) }
    }

    /** How long a character is at least, compared with the size of the print. */
    private fun roomFor(character: String) = if (character.isBlank()) 0.0 else if (character[0].code < 0x80) 0.25 else 0.55

    /**
     * The line as it is, and if there is doubt about it, also in even light. The surer reading
     * counts. Other ways of cleaning a picture up did not help this network, or did harm.
     */
    private fun readInDoubt(strip: Strip): List<ReadCharacter> {
        val shaded = strip.unevenness > SHADED
        val first = readToTheEnd(if (shaded) strip.evenlyLit() else strip)
        if (sureness(first) >= DOUBTFUL) return first
        return better(first, readToTheEnd(if (shaded) strip else strip.evenlyLit()))
    }

    /**
     * The network has learned how sentences end. Where a line breaks off in the middle of a word, it now and
     * then stops one character too early. If there is print left, it looks at the end once more by itself.
     */
    private fun readToTheEnd(strip: Strip): List<ReadCharacter> {
        val line = readLong(strip)
        if (line.size < ENDING || sureness(line) < DOUBTFUL || strip.printed().last < line.last().at * strip.width + Strip.EM * 0.9f) return line
        val from = strip.gapNear((line[line.size - ENDING].at * strip.width - Strip.EM / 2).roundToInt())
        val end = look(strip.part(from, strip.width)).characters
        val known = line.takeLast(SAME).map { it.text }
        val rest = end.indices.lastOrNull { i -> end.drop(i).take(SAME).map { it.text } == known }?.let { end.drop(it + SAME) } ?: return line
        if (rest.size !in 1..2 || rest.any { it.sureness < SURE || !(it.text[0].isLetter() || it.text in "。、」") } || rest[0].text in STROKES) return line
        return line + rest.map { it.copy(at = (from + it.at * (strip.width - from)) / strip.width) }
    }

    /**
     * Where a sentence can end, the network now and then takes 。 for a ring or a dash, and … for a colon.
     * It is never quite sure of it. And in empty paper it sometimes sees a brace, which never ends a line.
     */
    private fun withLikelyEnd(line: List<ReadCharacter>): List<ReadCharacter> {
        val last = line.lastOrNull() ?: return line
        if (last.text == "{" && line.size > 1) return line.dropLast(1)
        val before = line.getOrNull(line.size - 2)?.text?.last()
        if (last.sureness > SURE || !before.isJapanese()) return line
        val likely = when {
            last.text in RINGS || last.text == "-" && !before.isKatakana() -> "。"
            last.text == ":" && last.others.any { it.text == "…" && it.sureness > POSSIBLE } -> "…"
            else -> return line
        }
        return line.dropLast(1) + last.copy(text = likely, others = listOf(Guess(last.text, last.sureness)) + last.others.filter { it.text != likely })
    }

    /**
     * The network can take in about 30 characters, so a longer line is read in overlapping pieces. If that
     * is not enough, it takes one closer look. With a pattern that is no text, more would never end well.
     */
    private fun readLong(strip: Strip): List<ReadCharacter> {
        val longest = LONGEST * Strip.HEIGHT
        val overlap = OVERLAP * Strip.HEIGHT
        if (strip.width > longest) return readIn(ceil((strip.width - overlap) / (longest - overlap)).toInt(), strip, ::readLong)
        val seen = look(strip)
        if (strip.width < Strip.HEIGHT * 4 || !(seen.isCutOff || skipsSomething(strip, seen.characters))) return seen.characters
        val closer = readIn(2, strip) { look(it).characters }
        return if (closer.sumOf { it.sureness.toDouble() } > seen.characters.sumOf { it.sureness.toDouble() }) closer else seen.characters
    }

    /**
     * Now and then the network jumps over part of a line and goes on as if nothing were missing.
     * Then there is print between two characters that nobody read.
     */
    private fun skipsSomething(strip: Strip, line: List<ReadCharacter>): Boolean {
        var end = 0f
        for (at in line.filter { it.text.isNotBlank() }.map { it.at * strip.width } + (strip.width + Strip.HEIGHT / 2f)) {
            val start = at - Strip.HEIGHT / 2f
            if (start - end > Strip.HEIGHT * 1.1f && strip.hasInk((end + Strip.HEIGHT / 4f).roundToInt(), (start - Strip.HEIGHT / 4f).roundToInt())) return true
            end = max(end, at + Strip.HEIGHT / 2f)
        }
        return false
    }

    private fun readIn(pieces: Int, strip: Strip, read: (Strip) -> List<ReadCharacter>): List<ReadCharacter> {
        val overlap = min(OVERLAP * Strip.HEIGHT, strip.width * 0.3f)
        val step = (strip.width - overlap) / pieces
        var line = emptyList<ReadCharacter>()
        for (i in 0 until pieces) {
            // Never start in the middle of a character: the network would make something up.
            val left = if (i == 0) 0 else strip.gapNear((i * step).roundToInt())
            val right = if (i == pieces - 1) strip.width else strip.gapNear(((i + 1) * step + overlap).roundToInt())
            val next = read(strip.part(left, right)).map { it.copy(at = (left + it.at * (right - left)) / strip.width) }
            line = if (i == 0) next else joined(line, next, strip.gapNear((i * step + overlap / 2).roundToInt()).toFloat() / strip.width, Strip.HEIGHT * 0.6f / strip.width)
        }
        return line
    }

    /** Goes over from one piece to the next at a character that both have read, as near to [cut] as possible. */
    private fun joined(line: List<ReadCharacter>, next: List<ReadCharacter>, cut: Float, near: Float): List<ReadCharacter> {
        var best: Pair<Int, Int>? = null
        var distance = Float.MAX_VALUE
        for (i in line.indices) for (j in next.indices) {
            if (line[i].text != next[j].text || line[i].text.isBlank() || abs(line[i].at - next[j].at) > near) continue
            val here = abs((line[i].at + next[j].at) / 2 - cut)
            if (here < distance) {
                distance = here
                best = i to j
            }
        }
        val (i, j) = best ?: return line.filter { it.at < cut } + next.filter { it.at >= cut }
        return line.take(i + 1) + next.drop(j + 1)
    }

    /** How much sense the beginning of a line makes as it is, and how much it would turned around. */
    fun senseBothWays(strip: Strip): Pair<Double, Double> {
        val start = strip.part(0, min(strip.width, (LONGEST * Strip.HEIGHT).toInt()))
        return sense(look(start).characters) to sense(look(start.turnedAround()).characters)
    }

    private class Look(val characters: List<ReadCharacter>, val isCutOff: Boolean)

    private fun look(strip: Strip): Look {
        val input = PixelsSource(strip.pixels).resized(WIDTH, HEIGHT).layers(redFirst = true) { value, _ -> value / 127.5f - 1 }
        val (found, sureness, looked) = network.run(input, intArrayOf(1, 3, HEIGHT, WIDTH))
        val steps = found.size / GUESSES
        val count = (0 until steps).firstOrNull { found[it * GUESSES] == END } ?: steps
        val places = places(looked, count)
        val line = List(count) { i ->
            val guesses = (i * GUESSES until (i + 1) * GUESSES).filter { found[it] != END }.map { Guess(characters[found[it].toInt() - 1], sureness[it]) }
            ReadCharacter(guesses[0].text, places[i], guesses[0].sureness, guesses.drop(1))
        }
        return Look(withoutStrays(line, strip), isCutOff = count == steps)
    }

    /**
     * In the empty paper at either end the network sometimes sees a dash, right next to the real character.
     * In a blurred photo it can be any character, but then it is not sure of it.
     */
    private fun withoutStrays(line: List<ReadCharacter>, strip: Strip): List<ReadCharacter> {
        fun isStray(one: ReadCharacter, neighbour: ReadCharacter): Boolean {
            if (abs(one.at - neighbour.at) * strip.width > Strip.HEIGHT * 0.35f) return false
            if (one.text in MARKS) return neighbour.text !in MARKS
            if (one.sureness > UNSURE || neighbour.sureness < DOUBTFUL) return false
            // Dots come in rows, and digits stand close together.
            if (one.text == neighbour.text && one.text in "….・" || one.text[0].isDigit() && neighbour.text[0].isDigit()) return false
            val print = strip.printed()
            val reach = Strip.EM / (if (neighbour.text[0].code < 0x80) 4 else 2) + PAPER
            return if (one.at < neighbour.at) print.first > neighbour.at * strip.width - reach else print.last < neighbour.at * strip.width + reach
        }
        var out = line
        if (out.size > 1 && isStray(out[0], out[1])) out = out.drop(1)
        if (out.size > 1 && isStray(out[out.size - 1], out[out.size - 2])) out = out.dropLast(1)
        return out
    }

    /**
     * Where each character is, from what the network looked at while naming it. It also glances at
     * both ends of the line all the time, so the brightest spot alone would mislead. Characters
     * come one after another, which settles the doubtful ones.
     */
    private fun places(looked: FloatArray, count: Int): FloatArray {
        fun seen(i: Int, column: Int): Float {
            val value = looked[i * COLUMNS + column]
            val inner = if (column == 0) 1 else if (column == COLUMNS - 1) COLUMNS - 2 else return value
            return min(value, looked[i * COLUMNS + inner])
        }
        // The best way through all characters that never goes back.
        val best = Array(count) { FloatArray(COLUMNS) }
        val from = Array(count) { IntArray(COLUMNS) }
        for (i in 0 until count) {
            var reach = 0
            for (column in 0 until COLUMNS) {
                if (i > 0 && best[i - 1][column] > best[i - 1][reach]) reach = column
                from[i][column] = reach
                val here = seen(i, column) + (seen(i, max(0, column - 1)) + seen(i, min(COLUMNS - 1, column + 1))) / 2
                best[i][column] = here + if (i > 0) best[i - 1][reach] else 0f
            }
        }
        val out = FloatArray(count)
        var column = if (count == 0) 0 else best[count - 1].let { last -> last.indices.maxBy { last[it] } }
        for (i in count - 1 downTo 0) {
            var sum = 1e-6f
            var weighted = sum * (column + 0.5f)
            for (k in max(0, column - 2)..min(COLUMNS - 1, column + 2)) {
                sum += seen(i, k)
                weighted += seen(i, k) * (k + 0.5f)
            }
            out[i] = weighted / sum / COLUMNS
            column = from[i][column]
        }
        return out
    }

    companion object {
        private const val WIDTH = 256
        private const val HEIGHT = 24
        private const val GUESSES = 5
        private const val END = 0f
        private const val COLUMNS = 32
        private const val SHADED = 1.5f
        private const val DOUBTFUL = 0.9f
        private const val UNSURE = 0.75f
        private const val PAPER = 5f
        private const val SURE = 0.95f
        private const val POSSIBLE = 0.05f
        private const val THERE = 0.65f
        private const val LONGEST = 24f
        private const val OVERLAP = 3f
        private const val MARGIN = 1.3

        /** How many characters at the end of a line are read again, and how many of them have to be the same. */
        private const val ENDING = 6
        private const val SAME = 3
        private val RINGS = setOf("0", "o", "O", "○", "〇")
        private val MARKS = setOf("-", "‐", "–", "―", "─", "・", "'", "`", "|")

        /** What the edge of a box looks like. */
        private val STROKES = setOf("一", "ー", "l", "I", "丨")

        /** How many different letters were surely read. Nonsense can be sure as well, but then repeats itself. */
        fun sense(line: List<ReadCharacter>): Double = line.filter { it.text[0].isLetterOrDigit() }.groupBy { it.text }.values
            .sumOf { same -> same.maxOf { it.sureness }.toDouble().let { it * it } }

        /**
         * The surer one of two readings. One that only leaves something out, like the ¥ in front of a price, is
         * always surer on average, but better only if it was doubtful that there is anything.
         */
        fun better(first: List<ReadCharacter>, second: List<ReadCharacter>): List<ReadCharacter> {
            fun isSame(a: ReadCharacter, b: ReadCharacter) = a.text == b.text || a.text in ".," && b.text in ".,"
            val start = first.zip(second).takeWhile { (a, b) -> isSame(a, b) }.size
            val end = first.asReversed().zip(second.asReversed()).takeWhile { (a, b) -> isSame(a, b) }.size
            val leftOut = if (second.size < first.size && start + end >= second.size) first.subList(start, start + first.size - second.size) else emptyList()
            return if (sureness(second) > sureness(first) && leftOut.none { it.sureness > THERE }) second else first
        }

        /** The average over a line. */
        fun sureness(line: List<ReadCharacter>): Float =
            if (line.isEmpty()) 0f else line.sumOf { it.sureness.toDouble() }.toFloat() / line.size
    }
}
