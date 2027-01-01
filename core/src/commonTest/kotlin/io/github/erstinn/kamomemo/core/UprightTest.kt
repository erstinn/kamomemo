package io.github.erstinn.kamomemo.core

import io.github.erstinn.kamomemo.core.ocr.LineReader
import io.github.erstinn.kamomemo.core.ocr.Network
import io.github.erstinn.kamomemo.core.ocr.Pixels
import io.github.erstinn.kamomemo.core.ocr.PixelsSource
import io.github.erstinn.kamomemo.core.ocr.ReadCharacter
import io.github.erstinn.kamomemo.core.ocr.Slab
import io.github.erstinn.kamomemo.core.ocr.Strip
import io.github.erstinn.kamomemo.core.ocr.Upright
import kotlin.math.PI
import kotlin.test.Test
import kotlin.test.assertEquals

class UprightTest {
    private val characters = "0123456789!?月日工"
    private var looks = 0

    /** A column of three characters, the one in the middle [wide]. It was read as [seen], and by itself it reads [closer]. */
    private fun read(seen: String, closer: String, wide: Boolean, sureness: Float = 0.99f, places: List<Int> = listOf(14, 40, 66)): String {
        looks = 0
        val network = Network { _, _ ->
            looks++
            val guesses = FloatArray((closer.length + 1) * 5)
            closer.forEachIndexed { i, c -> guesses[i * 5] = characters.indexOf(c) + 1f }
            listOf(guesses, FloatArray(guesses.size) { 0.99f }, FloatArray((closer.length + 1) * 32) { if (it % 32 == it / 32 * 12 + 9) 1f else 0f })
        }
        // One pixel of the picture is one of the strip. Two digits stand side by side, one stands alone.
        val across = if (wide) listOf(20..29, 34..43) else listOf(28..36)
        val picture = PixelsSource(Pixels(64, 80, IntArray(64 * 80) { i ->
            val x = i % 64
            val y = i / 64
            val isInk = if (y in 30..49) across.any { x in it } else (y in 3..24 || y in 55..76) && x in 21..43
            if (isInk) 0 else 0xFFFFFF
        }))
        val place = Slab(32f, 40f, 80f, 32f, (PI / 2).toFloat())
        val line = seen.mapIndexed { i, c -> ReadCharacter(c.toString(), places[i] / 80f, if (i == 1) sureness else 0.99f) }
        return Upright(LineReader(network, characters)).completed(line, picture, place, Strip.cut(picture, place)).joinToString("") { it.text }
    }

    @Test
    fun `both digits of a number that stands upright are read`() = assertEquals("月31日", read("月3日", "31", wide = true))

    @Test
    fun `no digit comes twice when both were seen`() = assertEquals("月31日", read("月31日", "31", wide = true, places = listOf(14, 34, 47, 66)))

    @Test
    fun `a digit by itself stays what it is`() {
        assertEquals("月3日", read("月3日", "31", wide = false))
        assertEquals(0, looks)
    }

    @Test
    fun `a stroke next to a question mark is an exclamation mark`() = assertEquals("月!?日", read("月?日", "1?", wide = true))

    @Test
    fun `characters stay unless digits are plainly there`() {
        assertEquals("月工日", read("月工日", "11", wide = true, sureness = 0.5f))
        assertEquals("月3日", read("月3日", "月", wide = true))
        assertEquals("月日日", read("月日日", "31", wide = true))
        assertEquals(0, looks)
    }
}
