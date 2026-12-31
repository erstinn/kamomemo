package io.github.erstinn.kamomemo.core

import io.github.erstinn.kamomemo.core.ocr.Light
import io.github.erstinn.kamomemo.core.ocr.Pixels
import io.github.erstinn.kamomemo.core.ocr.PixelsSource
import io.github.erstinn.kamomemo.core.ocr.UprightSource
import io.github.erstinn.kamomemo.core.ocr.resized
import io.github.erstinn.kamomemo.core.ocr.smooth
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class PixelsTest {
    private fun gray(value: Int) = value * 0x010101

    private fun Pixels.gray(x: Int, y: Int) = colors[y * width + x] and 0xFF

    private fun picture(width: Int, height: Int, color: (Int, Int) -> Int) =
        Pixels(width, height, IntArray(width * height) { color(it % width, it / width) })

    private fun Pixels.rows() = List(height) { y -> List(width) { x -> colors[y * width + x] and 0xFFFFFF } }

    @Test
    fun `a thin stroke is still there in a smaller picture`() {
        // Keeping only every second or third pixel would lose it most of the time.
        for (place in 100..110) {
            val page = picture(403, 3) { x, _ -> gray(if (x == place) 0 else 255) }
            val ink = PixelsSource(page).resized(150, 1).colors.sumOf { 255 - (it and 0xFF) }
            assertEquals(255 * 150 / 403.0, ink.toDouble(), 3.0)
        }
    }

    @Test
    fun `a tall picture is made smaller evenly although it is read in strips`() {
        val small = PixelsSource(picture(9, 2000) { _, y -> gray((y * 255 + 1000) / 1999) }).resized(3, 100)
        for (y in 0 until 100) assertEquals((y + 0.5) * 255 / 100, small.gray(1, y).toDouble(), 1.0)
    }

    @Test
    fun `a larger picture goes evenly from pixel to pixel`() {
        val large = PixelsSource(picture(2, 1) { x, _ -> gray(x * 200) }).resized(8, 1)
        assertEquals(listOf(0, 0, 25, 75, 125, 175, 200, 200), List(8) { large.gray(it, 0) })
    }

    @Test
    fun `photos are upright, however the camera stored them`() {
        val stored = picture(5, 3) { x, y -> 10 * y + x }
        for (quarters in 0..3) for (mirrored in listOf(false, true)) {
            var expected = stored.rows()
            if (mirrored) expected = expected.map { it.reversed() }
            repeat(quarters) { expected = expected[0].indices.map { x -> expected.map { it[x] }.reversed() } }
            val upright = UprightSource(PixelsSource(stored), quarters, mirrored)
            val all = upright.read(0, 0, upright.width, upright.height)
            assertEquals(expected, all.rows(), "$quarters quarters, mirrored: $mirrored")
            val part = upright.read(1, 1, upright.width - 2, 2)
            assertEquals(expected.subList(1, 3).map { it.subList(1, upright.width - 1) }, part.rows())
        }
    }

    @Test
    fun `noise is smoothed and even paper stays as it is`() {
        val noisy = picture(40, 40) { x, y -> gray(if ((x + y) % 2 == 0) 100 else 140) }.smooth()
        assertTrue((2 until 38).all { noisy.gray(it, 20) in 115..125 })
        assertTrue(picture(9, 9) { _, _ -> gray(200) }.smooth().colors.all { it and 0xFF == 200 })
    }

    @Test
    fun `a shadow is taken off the page`() {
        /** Stripes of ink on paper that lies in the shadow on the left. */
        val page = picture(200, 100) { x, _ ->
            val paper = if (x < 100) 80 else 240
            gray(if (x % 10 < 2) paper / 4 else paper)
        }
        val light = Light.on(page, 20)
        assertTrue(light.unevenness > 2)
        val even = light.even(page)
        assertTrue(Light.on(even, 20).unevenness < 1.1f)
        for (x in listOf(15, 185)) {
            assertTrue(even.gray(x, 50) > 200, "The paper is bright")
            assertTrue(even.gray(x / 10 * 10, 50) < 100, "The ink is dark")
        }
    }
}
