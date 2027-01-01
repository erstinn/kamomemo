package io.github.erstinn.kamomemo.core

import io.github.erstinn.kamomemo.core.ocr.Pixels
import io.github.erstinn.kamomemo.core.ocr.PixelsSource
import io.github.erstinn.kamomemo.core.ocr.Rules
import io.github.erstinn.kamomemo.core.ocr.Slab
import io.github.erstinn.kamomemo.core.ocr.Strip
import kotlin.math.PI
import kotlin.math.abs
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class RulesTest {
    /** Two cells with characters, from 50 to 350, and what [drawn] adds: a shade of gray for a place, or null. */
    private fun rules(print: IntRange = 3..20, gap: IntRange = 187..211, drawn: (Int, Int) -> Int?): List<Float> {
        val picture = PixelsSource(Pixels(400, 120, IntArray(400 * 120) { i ->
            val x = i % 400
            val y = i / 400
            val isInk = x in 50 until 350 && x !in gap && y in 48..71 && (x - 50) % 25 in print && ((x - 50) % 25 % 7 < 2 || y % 7 < 2)
            (drawn(x, y) ?: if (isInk) 30 else 245) * 0x010101
        }))
        val line = Slab(200f, 60f, 300f, 32f, 0f)
        return Rules.across(picture, line, Strip.cut(picture, line))
    }

    private fun assertRuleAt(expected: Float, rules: List<Float>) {
        assertEquals(1, rules.size, "$rules")
        assertEquals(expected, rules[0], 2.5f)
    }

    @Test
    fun `text alone has no rules`() = assertEquals(emptyList(), rules { _, _ -> null })

    @Test
    fun `a rule between two cells is seen`() {
        assertRuleAt(148.5f, rules { x, _ -> if (x in 198..199) 60 else null })
        // A bright one on a dark page, too.
        assertRuleAt(148.5f, rules { x, y -> if (x in 198..199) 250 else 120.takeIf { x in 187..211 || y !in 48..71 } })
    }

    @Test
    fun `so is one that leans or ends with the last row of the table`() {
        assertRuleAt(148.5f, rules { x, y -> if (abs(x - 198.5f - (y - 60) * 0.08f) < 1) 60 else null })
        assertRuleAt(148.5f, rules { x, y -> if (x in 198..199 && y < 78) 60 else null })
    }

    @Test
    fun `one that ends with the print of the last line is a rule too`() {
        assertRuleAt(148.5f, rules { x, y -> if (x in 198..199 && y < 72) 60 else null })
        assertRuleAt(148.5f, rules { x, y -> if (x in 198..199 && y >= 48) 60 else null })
        assertRuleAt(148.5f, rules { x, y -> if (x == (if (y < 60) 199 else 198) && y < 72) 60 else null })
        // It has to go on beyond the next line, which a long stroke does not.
        assertEquals(emptyList(), rules { x, y -> if (x in 198..199 && y in 30..71) 60 else null })
    }

    @Test
    fun `the edge of a box is one as well`() = assertRuleAt(149f, rules { x, y -> 180.takeIf { x in 199..211 || x > 211 && y !in 48..71 } })

    @Test
    fun `rules right before and behind the line count`() {
        assertRuleAt(-12f, rules { x, _ -> if (x in 37..38) 60 else null })
        assertRuleAt(311f, rules { x, _ -> if (x in 360..361) 60 else null })
    }

    @Test
    fun `the stroke of a character is no rule`() = assertEquals(emptyList(), rules { x, y -> if (x in 198..199 && y in 44..75) 20 else null })

    @Test
    fun `squared paper has a box for each character`() =
        assertEquals(emptyList(), rules(print = 9..14, gap = IntRange.EMPTY) { x, _ -> if ((x - 49) % 25 in -1..0) 90 else null })

    @Test
    fun `a part of a line is where it was`() {
        val down = Slab(10f, 100f, 80f, 20f, (PI / 2).toFloat()).between(10f, 30f)
        assertEquals(listOf(10f, 80f, 20f, 20f), listOf(down.x, down.y, down.length, down.thickness).map { (it * 10).toInt() / 10f })

        val curved = Slab(100f, 50f, 200f, 20f, 0f, floatArrayOf(0f, 4f, 6f, 4f, 0f))
        val part = curved.between(60f, 140f)
        for (at in listOf(20f, 40f, 60f)) assertTrue(abs(curved.bendAt(60 + at) - part.bendAt(at)) < 0.5f)
    }
}
