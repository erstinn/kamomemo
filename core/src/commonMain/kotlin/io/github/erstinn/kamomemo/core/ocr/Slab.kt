package io.github.erstinn.kamomemo.core.ocr

import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * Where a line of text is: a box around [x], [y], turned the way the line runs, in picture pixels.
 *
 * [angle] is the direction one reads in, in radians: about 0 for a horizontal line and about a
 * quarter turn, which is downwards, for a vertical one.
 */
class Slab(
    val x: Float,
    val y: Float,
    val length: Float,
    val thickness: Float,
    val angle: Float,
    /** On a curved page, how far the line is off the box's middle at equal steps along it. */
    private val bend: FloatArray? = null,
) {
    val isVertical get() = angle > PI / 4

    /** Hardly longer than it is thick, so its direction is a guess. */
    val isShort get() = length < thickness * 1.6f

    val isCurved get() = bend != null

    fun bendAt(along: Float): Float {
        if (bend == null) return 0f
        val at = (along / length * bend.size - 0.5f).coerceIn(0f, bend.size - 1f)
        val i = min(at.toInt(), bend.size - 2)
        return bend[i] + (bend[i + 1] - bend[i]) * (at - i)
    }

    /** The same place in a picture that is [factor] times as large. */
    fun times(factor: Float) =
        Slab(x * factor, y * factor, length * factor, thickness * factor, angle, bend?.let { b -> FloatArray(b.size) { b[it] * factor } })

    fun grownBy(along: Float, across: Float) = Slab(x, y, length + along, thickness + across, angle, bend)

    /** The part of the line between two places, measured from its start. It can also reach beyond its ends. */
    fun between(from: Float, to: Float): Slab {
        val along = (from + to - length) / 2
        val bend = bend?.let { b -> FloatArray(b.size) { bendAt(from + (it + 0.5f) / b.size * (to - from)) } }
        return Slab(x + along * cos(angle), y + along * sin(angle), to - from, thickness, angle, bend)
    }

    /** One line in place of two, if [next] begins where this one ends, or a little before. */
    fun joinedWith(next: Slab): Slab? {
        val c = cos(angle)
        val s = sin(angle)
        val along = (next.x - x) * c + (next.y - y) * s
        val across = (next.y - y) * c - (next.x - x) * s
        val overlap = (length + next.length) / 2 - along
        val small = min(thickness, next.thickness)
        if (along <= 0 || overlap < 0 || overlap > small * 1.5f || max(thickness, next.thickness) > small * 1.3f) return null
        if (abs(sin(next.angle - angle)) > 0.06f || abs(across - next.length / 2 * sin(next.angle - angle)) > small * 0.3f) return null
        if (isCurved || next.isCurved) return null
        // From the start of this one to the end of the next one.
        val x0 = x - length / 2 * c
        val y0 = y - length / 2 * s
        val x1 = next.x + next.length / 2 * cos(next.angle)
        val y1 = next.y + next.length / 2 * sin(next.angle)
        return Slab((x0 + x1) / 2, (y0 + y1) / 2, sqrt((x1 - x0) * (x1 - x0) + (y1 - y0) * (y1 - y0)), max(thickness, next.thickness), atan2(y1 - y0, x1 - x0))
    }

    fun moved(dx: Float, dy: Float) = Slab(x + dx, y + dy, length, thickness, angle, bend)

    fun sized(length: Float, thickness: Float) = Slab(x, y, length, thickness, angle, bend)

    /** Only [share] of its thickness, moved by [across]. */
    fun narrowed(across: Float, share: Float) =
        Slab(x - across * sin(angle), y + across * cos(angle), length, thickness * share, angle, bend)

    /** Whether most of [other] is within this box. */
    fun covers(other: Slab) = other.shareWithin(listOf(this)) > 0.6f

    /** How much of this line is within any of [others], from 0 to 1. */
    fun shareWithin(others: List<Slab>): Float {
        val steps = 6
        var inside = 0
        for (i in 0 until steps) for (j in 0 until steps) {
            val u = ((i + 0.5f) / steps - 0.5f) * length
            val v = ((j + 0.5f) / steps - 0.5f) * thickness + bendAt(u + length / 2)
            val px = x + u * cos(angle) - v * sin(angle)
            val py = y + u * sin(angle) + v * cos(angle)
            if (others.any { it.holds(px, py) }) inside++
        }
        return inside.toFloat() / (steps * steps)
    }

    private fun holds(px: Float, py: Float): Boolean {
        val along = (px - x) * cos(angle) + (py - y) * sin(angle)
        val across = (py - y) * cos(angle) - (px - x) * sin(angle) - bendAt(along + length / 2)
        return abs(along) < length / 2 && abs(across) < thickness / 2
    }

    /** The upright box around it, bends included: left, top, right, bottom. */
    fun bounds(): FloatArray {
        val across = listOf(-thickness / 2 + (bend?.min() ?: 0f), thickness / 2 + (bend?.max() ?: 0f))
        val corners = listOf(-length / 2, length / 2).flatMap { u -> across.map { v -> x + u * cos(angle) - v * sin(angle) to y + u * sin(angle) + v * cos(angle) } }
        return floatArrayOf(corners.minOf { it.first }, corners.minOf { it.second }, corners.maxOf { it.first }, corners.maxOf { it.second })
    }

    /** The four corners, starting where one starts to read. */
    fun corners(): List<Pair<Float, Float>> {
        val c = cos(angle)
        val s = sin(angle)
        return listOf(-1 to -1, 1 to -1, 1 to 1, -1 to 1).map { (u, v) ->
            val along = u * length / 2
            val across = v * thickness / 2
            x + along * c - across * s to y + along * s + across * c
        }
    }
}

/** The smallest box around points, at a given angle or at the best one. */
internal class Hull(private val xs: FloatArray, private val ys: FloatArray) {

    /** At the angle that makes the box smallest. */
    fun box(): Slab {
        var best: Slab? = null
        for (i in xs.indices) {
            val j = (i + 1) % xs.size
            val dx = xs[j] - xs[i]
            val dy = ys[j] - ys[i]
            if (dx == 0f && dy == 0f) continue
            val box = box(kotlin.math.atan2(dy, dx))
            if (best == null || box.length * box.thickness < best.length * best.thickness) best = box
        }
        return best ?: box(0f)
    }

    /** With sides along [direction] and across it. The longer one becomes the line's direction. */
    fun box(direction: Float): Slab {
        val c = cos(direction)
        val s = sin(direction)
        var left = Float.MAX_VALUE
        var right = -Float.MAX_VALUE
        var top = Float.MAX_VALUE
        var bottom = -Float.MAX_VALUE
        for (i in xs.indices) {
            val u = xs[i] * c + ys[i] * s
            val v = ys[i] * c - xs[i] * s
            left = min(left, u)
            right = max(right, u)
            top = min(top, v)
            bottom = max(bottom, v)
        }
        val u = (left + right) / 2
        val v = (top + bottom) / 2
        val along = right - left
        val across = bottom - top
        val angle = if (along >= across) direction else direction + QUARTER
        return Slab(u * c - v * s, u * s + v * c, max(along, across), min(along, across), readable(angle))
    }

    companion object {
        private const val QUARTER = (PI / 2).toFloat()

        /** Text runs to the right or downwards, never to the left or upwards. */
        fun readable(angle: Float): Float {
            var a = angle
            while (a <= -QUARTER / 2) a += QUARTER * 2
            while (a > QUARTER * 1.5f) a -= QUARTER * 2
            return a
        }

        /** Around points given as the first and last one of each row. */
        fun of(points: List<Pair<Float, Float>>): Hull {
            val sorted = points.sortedWith(compareBy({ it.first }, { it.second }))
            fun half(source: List<Pair<Float, Float>>): List<Pair<Float, Float>> {
                val out = ArrayList<Pair<Float, Float>>()
                for (p in source) {
                    while (out.size >= 2 && turnsRight(out[out.size - 2], out.last(), p)) out.removeAt(out.size - 1)
                    out += p
                }
                return out.dropLast(1)
            }
            val hull = if (sorted.size < 3) sorted else half(sorted) + half(sorted.asReversed())
            return Hull(FloatArray(hull.size) { hull[it].first }, FloatArray(hull.size) { hull[it].second })
        }

        private fun turnsRight(a: Pair<Float, Float>, b: Pair<Float, Float>, c: Pair<Float, Float>) =
            (b.first - a.first) * (c.second - a.second) - (b.second - a.second) * (c.first - a.first) <= 0
    }
}

/** How far apart two directions are, when a quarter turn makes no difference. */
internal fun tiltBetween(a: Float, b: Float): Float {
    val quarter = (PI / 2).toFloat()
    val d = abs(a - b) % quarter
    return min(d, quarter - d)
}
