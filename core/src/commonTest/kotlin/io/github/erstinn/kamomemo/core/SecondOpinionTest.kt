package io.github.erstinn.kamomemo.core

import io.github.erstinn.kamomemo.core.ocr.Guess
import io.github.erstinn.kamomemo.core.ocr.Network
import io.github.erstinn.kamomemo.core.ocr.Pixels
import io.github.erstinn.kamomemo.core.ocr.PixelsSource
import io.github.erstinn.kamomemo.core.ocr.ReadCharacter
import io.github.erstinn.kamomemo.core.ocr.SecondOpinion
import io.github.erstinn.kamomemo.core.ocr.Slab
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class SecondOpinionTest {
    private val characters = "今日は士土タ夕8XYZab \\"
    private var looks = 0
    private var shape = intArrayOf()

    /** A network that sees [slices] along the line, a dot being the gap between two characters, and is [sure] of each. */
    private fun sees(slices: String, sure: (Char) -> Float = { 0.95f }, other: Map<Char, Guess> = emptyMap()) = SecondOpinion(characters) {
        Network { _, asked ->
            looks++
            shape = asked
            val found = FloatArray(slices.length * 6)
            val sureness = FloatArray(slices.length * 6)
            slices.forEachIndexed { i, c ->
                if (c == '.') return@forEachIndexed
                found[i * 6] = characters.indexOf(c) + 1f
                sureness[i * 6] = sure(c)
                other[c]?.let { found[i * 6 + 1] = characters.indexOf(it.text) + 1f; sureness[i * 6 + 1] = it.sureness }
            }
            listOf(found, sureness)
        }
    }

    /** What the first network has read, evenly along the line. */
    private fun line(text: String, sureness: Float = 0.8f, vararg others: Pair<Char, Guess>) =
        text.mapIndexed { i, c -> ReadCharacter(c.toString(), (i + 0.5f) / text.length, sureness, others.filter { it.first == c }.map { it.second }) }

    private fun SecondOpinion.on(line: List<ReadCharacter>, width: Int = 480): List<ReadCharacter> =
        on(line, PixelsSource(Pixels(width, 48, IntArray(width * 48))), Slab(width / 2f, 24f, width.toFloat(), 48f, 0f))

    private fun List<ReadCharacter>.text() = joinToString("") { it.text }

    @Test
    fun `a line without doubt is not read again`() {
        assertEquals("今日は", sees("今.日.士").on(line("今日は", 0.95f)).text())
        assertEquals(0, looks)
    }

    @Test
    fun `what both think possible counts most`() {
        val first = line("今日は土", 0.6f, '土' to Guess("士", 0.35f))
        val read = sees("今.日.は.士", other = mapOf('士' to Guess("土", 0.04f))).on(first)
        assertEquals("今日は士", read.text())
        assertEquals("土", read.last().others.first().text)
        // The first one is surer here.
        assertEquals("今日は土", sees("今.日.は.士", { 0.5f }, mapOf('士' to Guess("土", 0.45f))).on(line("今日は土", 0.89f, '土' to Guess("士", 0.05f))).text())
    }

    @Test
    fun `it has no say in which of two twins is meant`() {
        val read = sees("今.日.夕", { 0.99f }).on(line("今日タ", 0.6f, 'タ' to Guess("夕", 0.35f)))
        assertEquals("今日タ", read.text())
        // There is as much doubt as before, and the words around it can settle that.
        assertEquals("夕", read.last().others.first().text)
        assertTrue(read.last().others.first().sureness / read.last().sureness > 0.5f)
    }

    @Test
    fun `where they see nothing alike there is nothing to read`() {
        assertEquals("", sees("X.Y.Z", { 0.7f }).on(line("今日は", 0.6f)).text())
        assertEquals("", sees("今.日.は", { 0.4f }).on(line("今日は", 0.45f)).text())
        // Unless one of them is quite sure.
        assertEquals("XYZ", sees("X.Y.Z").on(line("今日は", 0.6f)).text())
        assertEquals("今日は", sees("X.Y.Z", { 0.6f }).on(line("今日は", 0.88f)).text())
    }

    @Test
    fun `one or two characters must be plain to both`() {
        // Three circles in a drawing.
        assertEquals("", sees("8", { 0.64f }).on(line("8", 0.42f)).text())
        assertEquals("8", sees("8").on(line("8", 0.8f)).text())
        assertEquals("今日は", sees("今.日.は").on(line("今日は", 0.42f)).text())
    }

    @Test
    fun `a character that only one of them has seen must be sure`() {
        fun read(sureness: Float) = sees("今.日.は.士", { if (it == '士') sureness else 0.7f }).on(line("今日は", 0.8f)).text()
        assertEquals("今日は士", read(0.95f))
        assertEquals("今日は", read(0.7f))
        assertEquals("今日は", sees("今.日.は").on(line("今日は8", 0.8f)).text())
    }

    @Test
    fun `the same digit again and again was no writing`() {
        assertEquals("今日", sees("今.日", { 0.86f }).on(line("88888888", 0.89f)).text())
        assertEquals("", sees("今.日", { 0.7f }).on(line("88888888", 0.89f)).text())
        // It was, if both see it. And dots do come in rows.
        assertEquals("88888", sees("8.8.8.8.8", { 0.8f }).on(line("88888", 0.84f)).text())
        assertEquals("今日は.....", sees("今.日.は", { 0.7f }).on(line("今日は.....", 0.89f)).text())
    }

    @Test
    fun `it reads along the line`() {
        // A wide character fills several slices. Only a gap makes it two.
        assertEquals("今今日", sees("今今.今日日").on(emptyList()).text())
        assertEquals("¥8", sees("\\.8").on(emptyList()).text())
        // Japanese has no spaces between words, English has.
        assertEquals("今日ab ab", sees("今. .日.a.b. .a.b").on(emptyList()).text())
    }

    @Test
    fun `a short line is filled up`() {
        val read = sees("今.日.......", { 0.9f }).on(line("今日", 0.8f), width = 80)
        assertEquals(listOf(1, 3, 48, 160), shape.toList())
        assertEquals("今日", read.text())
    }
}
