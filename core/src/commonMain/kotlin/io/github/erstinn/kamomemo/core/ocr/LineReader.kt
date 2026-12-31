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

/** Reads single lines, horizontal and vertical ones alike. */
class LineReader(private val network: Network, characters: String) {

    /** The network answers with numbers. 0 is the end of the line. */
    private val characters: List<String> = buildList {
        var i = 0
        while (i < characters.length) {
            val size = if (characters[i].isHighSurrogate()) 2 else 1
            add(characters.substring(i, i + size))
            i += size
        }
    }

    /**
     * The line as it is, and if there is doubt about it, also in even light. The surer reading
     * counts. Other ways of cleaning a picture up did not help this network, or did harm.
     */
    fun read(strip: Strip): List<ReadCharacter> = withFullStop(readInDoubt(strip))

    private fun readInDoubt(strip: Strip): List<ReadCharacter> {
        val shaded = strip.unevenness > SHADED
        val first = readLong(if (shaded) strip.evenlyLit() else strip)
        if (sureness(first) >= DOUBTFUL) return first
        val second = readLong(if (shaded) strip else strip.evenlyLit())
        return if (sureness(second) > sureness(first)) second else first
    }

    /** Where a sentence can end, the network now and then takes 。 for a ring or a dash. It is never quite sure of it. */
    private fun withFullStop(line: List<ReadCharacter>): List<ReadCharacter> {
        val last = line.lastOrNull() ?: return line
        val before = line.getOrNull(line.size - 2)?.text?.last()
        val looksLikeIt = last.text in RINGS && before.isJapanese() || last.text == "-" && before.isJapanese() && !before.isKatakana()
        if (!looksLikeIt || last.sureness > SURE) return line
        return line.dropLast(1) + last.copy(text = "。", others = listOf(Guess(last.text, last.sureness)) + last.others)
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
        return Look(withoutStrayMarks(line, strip.width), isCutOff = count == steps)
    }

    /** In the empty paper at either end the network sometimes sees a dash, right next to the real character. */
    private fun withoutStrayMarks(line: List<ReadCharacter>, width: Int): List<ReadCharacter> {
        fun isStray(mark: ReadCharacter, neighbour: ReadCharacter) =
            mark.text in MARKS && neighbour.text !in MARKS && abs(mark.at - neighbour.at) * width < Strip.HEIGHT * 0.35f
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
        private const val SURE = 0.95f
        private const val LONGEST = 24f
        private const val OVERLAP = 3f
        private val RINGS = setOf("0", "o", "O", "○", "〇")
        private val MARKS = setOf("-", "‐", "–", "―", "─", "・", "'", "`", "|")

        /** How many different letters were surely read. Nonsense can be sure as well, but then repeats itself. */
        fun sense(line: List<ReadCharacter>): Double = line.filter { it.text[0].isLetterOrDigit() }.groupBy { it.text }.values
            .sumOf { same -> same.maxOf { it.sureness }.toDouble().let { it * it } }

        /** The average over a line. */
        fun sureness(line: List<ReadCharacter>): Float =
            if (line.isEmpty()) 0f else line.sumOf { it.sureness.toDouble() }.toFloat() / line.size
    }
}
