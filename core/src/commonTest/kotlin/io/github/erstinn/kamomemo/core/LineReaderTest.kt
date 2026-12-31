package io.github.erstinn.kamomemo.core

import io.github.erstinn.kamomemo.core.ocr.LineReader
import io.github.erstinn.kamomemo.core.ocr.Network
import io.github.erstinn.kamomemo.core.ocr.Pixels
import io.github.erstinn.kamomemo.core.ocr.Strip
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class LineReaderTest {
    private val characters = "。0〇o-今日はいい天気ですデータ1"

    /** What comes out when the network says [text] and is not quite sure of the last character. */
    private fun read(text: String, sureness: Float) = LineReader(says(text, sureness), characters).read(Strip(Pixels(text.length * 32, 32, IntArray(text.length * 32 * 32) { 0xFFFFFF })))

    private fun says(text: String, sureness: Float) = Network { _, _ ->
        // Five guesses for each character, and which of 32 parts of the line it looked at. 0 ends the line.
        val guesses = FloatArray((text.length + 1) * 5)
        val sure = FloatArray(guesses.size)
        val looked = FloatArray((text.length + 1) * 32)
        text.forEachIndexed { i, c ->
            guesses[i * 5] = characters.indexOf(c) + 1f
            sure[i * 5] = if (i == text.lastIndex) sureness else 0.99f
            looked[i * 32 + (i * 2 + 1) * 16 / text.length] = 1f
        }
        listOf(guesses, sure, looked)
    }

    private fun text(said: String, sureness: Float) = read(said, sureness).joinToString("") { it.text }

    @Test
    fun `a doubtful ring at the end of a sentence is a full stop`() {
        for (ring in "0〇o") assertEquals("今日はいい天気です。", text("今日はいい天気です$ring", 0.6f))
        val stop = read("今日はいい天気です0", 0.6f).last()
        assertEquals("0", stop.others.first().text)
    }

    @Test
    fun `other rings and dashes stay`() {
        assertEquals("今日はいい天気です0", text("今日はいい天気です0", 0.99f))
        assertEquals("今日は10", text("今日は10", 0.6f))
        assertEquals("データ-", text("データ-", 0.6f))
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
