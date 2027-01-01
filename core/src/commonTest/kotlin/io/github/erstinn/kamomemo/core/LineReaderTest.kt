package io.github.erstinn.kamomemo.core

import io.github.erstinn.kamomemo.core.ocr.LineReader
import io.github.erstinn.kamomemo.core.ocr.Network
import io.github.erstinn.kamomemo.core.ocr.Pixels
import io.github.erstinn.kamomemo.core.ocr.ReadCharacter
import io.github.erstinn.kamomemo.core.ocr.Strip
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class LineReaderTest {
    private val characters = "。0〇o-今日はいい天気ですデータ1:…{\\"

    /** What comes out when the network says [text] and is not quite sure of the last character, which could also be [other]. */
    private fun read(text: String, sureness: Float, other: Char? = null) =
        LineReader(says(text, sureness, other), characters).read(Strip(Pixels(text.length * 32, 32, IntArray(text.length * 32 * 32) { 0xFFFFFF })))

    private fun says(text: String, sureness: Float, other: Char?) = Network { _, _ ->
        // Five guesses for each character, and which of 32 parts of the line it looked at. 0 ends the line.
        val guesses = FloatArray((text.length + 1) * 5)
        val sure = FloatArray(guesses.size)
        val looked = FloatArray((text.length + 1) * 32)
        text.forEachIndexed { i, c ->
            guesses[i * 5] = characters.indexOf(c) + 1f
            sure[i * 5] = if (i == text.lastIndex) sureness else 0.99f
            looked[i * 32 + (i * 2 + 1) * 16 / text.length] = 1f
        }
        if (other != null) {
            guesses[text.lastIndex * 5 + 1] = characters.indexOf(other) + 1f
            sure[text.lastIndex * 5 + 1] = 1 - sureness
        }
        listOf(guesses, sure, looked)
    }

    private fun text(said: String, sureness: Float, other: Char? = null) = read(said, sureness, other).text()

    private fun List<ReadCharacter>.text() = joinToString("") { it.text }

    private class Seen(val character: Char, val sureness: Float, val at: Int)

    /** A network that sees something else each time it looks. [Seen.at] is in 32nds of the line. */
    private fun sees(vararg looks: List<Seen>): Network {
        var look = 0
        return Network { _, _ ->
            val seen = looks[look++]
            val guesses = FloatArray((seen.size + 1) * 5)
            val sure = FloatArray(guesses.size)
            val looked = FloatArray((seen.size + 1) * 32)
            seen.forEachIndexed { i, it ->
                guesses[i * 5] = characters.indexOf(it.character) + 1f
                sure[i * 5] = it.sureness
                looked[i * 32 + it.at] = 1f
            }
            listOf(guesses, sure, looked)
        }
    }

    /** Paper with print from one column to another. */
    private fun paper(width: Int, print: IntRange) =
        Strip(Pixels(width, 32, IntArray(width * 32) { i -> if (i / width in 4..27 && i % width in print && i % width % 5 < 3) 0 else 0xFFFFFF }))

    @Test
    fun `a doubtful ring at the end of a sentence is a full stop`() {
        for (ring in "0〇o") assertEquals("今日はいい天気です。", text("今日はいい天気です$ring", 0.6f))
        val stop = read("今日はいい天気です0", 0.6f).last()
        assertEquals("0", stop.others.first().text)
    }

    @Test
    fun `a colon that could be a row of dots is one`() {
        assertEquals("今日は…", text("今日は:", 0.6f, '…'))
        assertEquals("今日は:", text("今日は:", 0.99f, '…'))
        assertEquals("今日は:", text("今日は:", 0.6f, 'は'))
    }

    @Test
    fun `no line ends with a brace`() = assertEquals("今日は", text("今日は{", 0.99f))

    @Test
    fun `the surer reading counts but not for leaving something out`() {
        fun line(text: String, last: Float) = text.mapIndexed { i, c -> ReadCharacter(c.toString(), 0f, if (i == text.lastIndex) last else 0.99f) }
        fun better(first: List<ReadCharacter>, second: List<ReadCharacter>) = LineReader.better(first, second).joinToString("") { it.text }
        assertEquals("天気だ", better(line("天気た", 0.6f), line("天気だ", 0.9f)))
        assertEquals("天気だ", better(line("天気だ", 0.9f), line("天気た", 0.6f)))
        assertEquals("今日は…", better(line("今日は…", 0.7f), line("今日は", 1f)))
        // Or there was hardly anything to see.
        assertEquals("今日は", better(line("今日は」", 0.5f), line("今日は", 1f)))
        // The same goes for what comes first.
        fun price(sureness: Float) = better(line("¥1,326", 0.99f).let { listOf(it[0].copy(sureness = sureness)) + it.drop(1) }, line("1.326", 0.99f))
        assertEquals("¥1,326", price(0.7f))
        assertEquals("1.326", price(0.4f))
    }

    @Test
    fun `other rings and dashes stay`() {
        assertEquals("今日はいい天気です0", text("今日はいい天気です0", 0.99f))
        assertEquals("今日は10", text("今日は10", 0.6f))
        assertEquals("データ-", text("データ-", 0.6f))
    }

    @Test
    fun `a backslash is a yen sign`() = assertEquals("¥1", text("\\1", 0.99f))

    @Test
    fun `around a single character the empty paper is left out`() {
        val read = LineReader(says("今", 0.99f, null), characters).read(paper(128, 80..103), tightly = true)
        assertEquals(92f / 128, read.single().at, 0.03f)
    }

    @Test
    fun `more characters than have room there were made up`() {
        val reader = LineReader(says("今日はいい天気です", 0.99f, null), characters)
        assertEquals("", reader.read(paper(64, 4..59)).text())
        assertEquals("今日はいい天気です", reader.read(paper(260, 4..255)).text())
    }

    @Test
    fun `a doubtful character in the empty paper at the end is none`() {
        fun read(last: Seen, print: IntRange) = LineReader(sees(listOf(Seen('今', 1f, 4), Seen('日', 1f, 10), last), listOf()), characters).read(paper(128, print)).text()
        assertEquals("今日", read(Seen('で', 0.7f, 12), 6..53))
        // It is sure of it, or there is something printed.
        assertEquals("今日で", read(Seen('で', 0.95f, 12), 6..53))
        assertEquals("今日で", read(Seen('で', 0.7f, 12), 6..77))
    }

    @Test
    fun `the last character of a line that breaks off is not left out`() {
        fun line(text: String, sureness: Float = 1f) = text.mapIndexed { i, c -> Seen(c, sureness, (12 + i * 25) * 32 / 228) }
        fun read(vararg looks: List<Seen>, print: IntRange = 2..225) = LineReader(sees(*looks), characters).read(paper(228, print)).text()
        assertEquals("今日はいい天気です", read(line("今日はいい天気で"), line("いい天気です")))
        // What it sees then does not fit, is not sure or could be the edge of a box.
        assertEquals("今日はいい天気で", read(line("今日はいい天気で"), line("いい天デです")))
        assertEquals("今日はいい天気で", read(line("今日はいい天気で"), line("いい天気です", 0.8f)))
        assertEquals("今日はいい天気で", read(line("今日はいい天気で"), line("いい天気でー")))
        // Nothing is left over.
        assertEquals("今日はいい天気で", read(line("今日はいい天気で"), print = 2..199))
    }

    @Test
    fun `a pattern that is no text does not keep it busy`() {
        var looks = 0
        // A network that finds no end.
        val lost = Network { _, _ ->
            looks++
            listOf(FloatArray(30 * 5) { 1f }, FloatArray(30 * 5) { 0.3f }, FloatArray(30 * 32) { 0.1f })
        }
        LineReader(lost, characters).read(Strip(Pixels(700, 32, IntArray(700 * 32) { if (it % 7 < 3) 0 else 0xFFFFFF })))
        assertTrue(looks <= 6, "It looked $looks times")
    }

    @Test
    fun `characters are where the network saw them`() {
        val line = read("今日は", 0.99f)
        assertEquals(3, line.size)
        line.forEachIndexed { i, character -> assertEquals((i + 0.5f) / 3, character.at, 0.03f) }
    }
}
