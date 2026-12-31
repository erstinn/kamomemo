package io.github.erstinn.kamomemo.core.ocr

import kotlin.concurrent.atomics.AtomicInt
import kotlin.concurrent.atomics.ExperimentalAtomicApi
import kotlin.concurrent.atomics.incrementAndFetch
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
            val found = joined(withoutDoubles(finder.find(picture) { ensureActive() }))
            onProgress(FINDING)
            val done = AtomicInt(0)
            val lines = coroutineScope {
                found.map { place ->
                    async {
                        ensureActive()
                        val (fitted, strip) = Strip.fitted(picture, place)
                        val line = TextLine(fitted, reader.read(strip))
                        onProgress(FINDING + (1 - FINDING) * done.incrementAndFetch() / found.size)
                        line
                    }
                }.awaitAll()
            }
            PageLayout.arrange(lines.filter(::isText), orientation)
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

    private companion object {
        const val FINDING = 0.2f
        const val NONSENSE = 0.5f
    }
}
