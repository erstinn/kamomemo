package io.github.erstinn.kamomemo.core

import io.github.erstinn.kamomemo.core.text.OcrBox
import kotlin.math.cos
import kotlin.math.sin
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class OcrBoxTest {
    private fun tilted(left: Int, top: Int, right: Int, bottom: Int, degrees: Double): List<Pair<Int, Int>> {
        val angle = Math.toRadians(degrees)
        return listOf(left to top, right to top, right to bottom, left to bottom).map { (x, y) ->
            (x * cos(angle) - y * sin(angle)).toInt() to (x * sin(angle) + y * cos(angle)).toInt()
        }
    }

    @Test
    fun `a straight box stays as it is`() =
        assertEquals(OcrBox(100, 50, 900, 90), OcrBox.of(tilted(100, 50, 900, 90, 0.0), 0.0))

    @Test
    fun `lines of a tilted photo do not overlap`() {
        val first = OcrBox.of(tilted(100, 50, 900, 90, 6.0), 6.0)
        val second = OcrBox.of(tilted(100, 110, 700, 150, 6.0), 6.0)
        assertTrue("$first $second", second.top - first.bottom in 15..25)
        assertTrue("$first", first.right - first.left in 795..805)
    }
}
