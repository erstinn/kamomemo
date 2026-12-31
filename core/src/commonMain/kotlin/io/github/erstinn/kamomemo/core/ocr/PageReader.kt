package io.github.erstinn.kamomemo.core.ocr

import kotlin.concurrent.atomics.AtomicInt
import kotlin.concurrent.atomics.ExperimentalAtomicApi
import kotlin.concurrent.atomics.incrementAndFetch
import kotlin.math.ceil
import kotlin.math.floor
import kotlin.math.max
import kotlin.math.min
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext

/**
 * Reads the Japanese text in a picture, on the phone itself.
 *
 * It finds the lines, cuts each one out of the full picture and reads it, and then works out the
 * order. Lines are read on several threads at once; [threads] says on which.
 */
class PageReader(private val finder: LineFinder, private val reader: LineReader, private val threads: CoroutineDispatcher) {

    /** [onProgress] gets a number from 0 to 1, on any thread. */
    @OptIn(ExperimentalAtomicApi::class)
    suspend fun read(picture: PixelSource, orientation: Orientation = Orientation.AUTO, onProgress: (Float) -> Unit = {}): Page =
        withContext(threads) {
            val whole = picture.overview ?: picture
            val found = joined(withoutDoubles(finder.find(whole) { ensureActive() }))
            onProgress(FINDING)

            val done = AtomicInt(0)
            suspend fun readFrom(source: PixelSource, places: List<Slab>) = coroutineScope {
                places.map { place ->
                    async {
                        ensureActive()
                        val (fitted, strip) = Strip.fitted(source, place)
                        val line = TextLine(fitted, reader.read(strip))
                        onProgress(FINDING + (1 - FINDING) * done.incrementAndFetch() / found.size)
                        line
                    }
                }.awaitAll()
            }

            // Small print in a very large picture is read from the picture itself.
            val (small, clear) = found.partition { whole !== picture && it.thickness < Strip.HEIGHT }
            val scale = picture.width.toFloat() / whole.width
            val lines = readFrom(whole, clear) + Region.around(small.map { it.times(scale) }).flatMap { region ->
                ensureActive()
                val left = max(0, region.left)
                val top = max(0, region.top)
                val part = picture.read(left, top, min(picture.width, region.right) - left, min(picture.height, region.bottom) - top)
                readFrom(PixelsSource(part), region.lines.map { it.moved(-left.toFloat(), -top.toFloat()) })
                    .map { TextLine(it.place.moved(left.toFloat(), top.toFloat()).times(1 / scale), it.characters) }
            }
            PageLayout.arrange(lines.filter(::isText), orientation)
        }

    /**
     * Reads a page full of 田. A phone runs code slowly until it has seen it at work for a while,
     * and the first real picture should not have to wait for that.
     */
    suspend fun practise(): Page {
        val size = 960
        val colors = IntArray(size * size) { i ->
            val x = i % size % 30
            val y = i / size % 48
            val isInk = x < 24 && y < 24 && (x % 11 < 2 || y % 11 < 2)
            if (isInk && i % size in 30 until 510 && i / size in 48 until 816) 0 else 0xFFFFFF
        }
        return read(PixelsSource(Pixels(size, size, colors)))
    }

    /** The end of a line can be found a second time by itself. */
    private fun withoutDoubles(found: List<Slab>) =
        found.filter { small -> small.length > small.thickness * 3 || found.none { it !== small && it.length > small.length && it.covers(small) } }

    /** Pieces of one line are read better together than one by one. */
    private fun joined(found: List<Slab>): List<Slab> {
        val out = found.toMutableList()
        var i = 0
        while (i < out.size) {
            val line = out[i]
            val next = out.indices.firstOrNull { it != i && line.joinedWith(out[it]) != null }
            if (next == null) i++ else {
                out[i] = line.joinedWith(out[next])!!
                out.removeAt(next)
                if (next < i) i--
            }
        }
        return out
    }

    /** The finder also stops at patterns that look a little like writing. Reading them gives nothing sure. */
    private fun isText(line: TextLine): Boolean {
        if (line.characters.isEmpty() || line.sureness < NONSENSE) return false
        return line.text.any { it.isLetterOrDigit() || it in "…！？!?" }
    }

    /** Neighbouring lines are read from one piece of the picture, so that it is unpacked only a few times. */
    private class Region(first: Slab) {
        val lines = mutableListOf(first)
        var left = first.left
        var top = first.top
        var right = first.right
        var bottom = first.bottom

        private fun sizeWith(line: Slab) =
            (max(right, line.right) - min(left, line.left)).toLong() * (max(bottom, line.bottom) - min(top, line.top))

        private fun add(line: Slab) {
            lines += line
            left = min(left, line.left)
            top = min(top, line.top)
            right = max(right, line.right)
            bottom = max(bottom, line.bottom)
        }

        companion object {
            fun around(lines: List<Slab>): List<Region> {
                val regions = ArrayList<Region>()
                for (line in lines) {
                    val near = regions.filter { it.sizeWith(line) <= LARGEST }.minByOrNull { it.sizeWith(line) }
                    if (near != null) near.add(line) else regions += Region(line)
                }
                return regions
            }

            private const val LARGEST = 6_000_000L

            private val Slab.left get() = floor(bounds()[0]).toInt() - 2
            private val Slab.top get() = floor(bounds()[1]).toInt() - 2
            private val Slab.right get() = ceil(bounds()[2]).toInt() + 2
            private val Slab.bottom get() = ceil(bounds()[3]).toInt() + 2
        }
    }

    private companion object {
        const val FINDING = 0.2f
        const val NONSENSE = 0.5f
    }
}
