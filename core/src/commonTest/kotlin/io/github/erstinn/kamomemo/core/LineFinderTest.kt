package io.github.erstinn.kamomemo.core

import io.github.erstinn.kamomemo.core.ocr.LineFinder
import io.github.erstinn.kamomemo.core.ocr.Network
import io.github.erstinn.kamomemo.core.ocr.Pixels
import io.github.erstinn.kamomemo.core.ocr.PixelsSource
import io.github.erstinn.kamomemo.core.ocr.Slab
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class LineFinderTest {
    /** What the network marks: the middle of a line. */
    private class Mark(val left: Int, val top: Int, val width: Int, val height: Int)

    private var looks = 0

    /** The lines in a picture where the network sees [far] at first, and [near] if it looks closer. */
    private fun find(far: List<Mark>, near: List<Mark> = far): List<Slab> {
        looks = 0
        val network = Network { _, shape ->
            val marks = if (looks++ == 0) far else near
            val scale = shape[3] / 640f
            listOf(FloatArray(shape[2] * shape[3]) { i ->
                val x = i % shape[3] / scale
                val y = i / shape[3] / scale
                if (marks.any { x >= it.left && x < it.left + it.width && y >= it.top && y < it.top + it.height }) 0.9f else 0f
            })
        }
        return LineFinder(network).find(PixelsSource(Pixels(640, 320, IntArray(640 * 320) { 0xFFFFFF })))
    }

    private val smallPrint = List(4) { Mark(20, 20 + it * 30, 200, 4) }

    private fun List<Slab>.at(x: Int, y: Int) = filter { it.covers(Slab(x.toFloat(), y.toFloat(), 4f, 4f, 0f)) }

    @Test
    fun `where there is small print it looks closer and sees more`() {
        val more = Mark(300, 200, 150, 4)
        assertEquals(5, find(smallPrint, smallPrint + more).size)
        assertEquals(2, looks)
        // Large print was seen well enough.
        assertEquals(4, find(List(4) { Mark(20, 20 + it * 60, 200, 16) }, smallPrint + more).size)
        assertEquals(1, looks)
    }

    @Test
    fun `furigana alone are no reason to look closer`() {
        val columns = List(5) { Mark(40 + it * 60, 20, 14, 280) }
        val furigana = List(5) { Mark(63 + it * 60, 40, 3, 50) }
        find(columns + furigana)
        assertEquals(1, looks)
    }

    @Test
    fun `a line that falls apart from close by stays whole`() {
        val line = Mark(300, 250, 300, 20)
        val halves = listOf(Mark(300, 250, 140, 20), Mark(460, 250, 140, 20))
        val found = find(smallPrint + line, smallPrint + halves)
        assertEquals(5, found.size)
        assertTrue(found.at(450, 260).single().length > 290)
    }

    @Test
    fun `several lines that looked like one are taken apart`() {
        val lump = Mark(300, 215, 200, 24)
        val lines = List(3) { Mark(300, 205 + it * 20, 200, 5) }
        assertEquals(7, find(smallPrint + lump, smallPrint + lines).size)
    }

    @Test
    fun `numbers below each other are no column`() {
        val numbers = List(4) { Mark(400, 100 + it * 32, 22, 10) }
        val found = find(smallPrint + numbers, smallPrint + Mark(405, 100, 12, 106))
        assertEquals(8, found.size)
        assertTrue(found.none { it.isVertical })
    }
}
