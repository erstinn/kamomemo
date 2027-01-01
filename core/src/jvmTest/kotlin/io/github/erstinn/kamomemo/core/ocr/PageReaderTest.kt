package io.github.erstinn.kamomemo.core.ocr

import io.github.erstinn.kamomemo.core.text.SentenceSplitter
import java.io.File
import java.util.Collections
import java.util.concurrent.atomic.AtomicInteger
import javax.imageio.ImageIO
import kotlin.math.min
import kotlin.random.Random
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertTrue
import kotlin.time.Duration.Companion.minutes
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.cancel
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.test.runTest

/** Reads pictures with the networks that the app ships. */
class PageReaderTest {
    private val pictures = File(System.getProperty("kamomemo.benchmark"))

    private fun open(name: String): PixelSource =
        ImageSource(ImageIO.read(File(pictures, name))).let { if (it.width * it.height > 16_000_000) LargeSource(it) else it }

    /** What the pictures in benchmark/test really say. */
    private val truth = Regex("""(?s)"file": "([^"]+)".*?"text": "((?:[^"\\]|\\.)*)"""").findAll(File(pictures, "truth.json").readText())
        .associate { it.groupValues[1] to it.groupValues[2].replace("\\n", "\n").replace("\\\"", "\"").replace('　', ' ') }

    @Test
    fun `pictures of every kind are read nearly without mistakes`() = runTest(timeout = 5.minutes) {
        assertEquals(37, truth.size)
        var mistakes = 0
        for ((name, text) in truth) {
            val read = reader.read(open(name)).text
            val wrong = mistakes(text.filterNot { it.isWhitespace() }, read.filterNot { it.isWhitespace() })
            assertTrue(wrong <= text.length * 0.05, "$name has $wrong mistakes:\n$read")
            mistakes += wrong
        }
        assertTrue(mistakes <= truth.values.sumOf { it.length } * 0.01, "$mistakes mistakes")
    }

    @Test
    fun `sentences come out whole, in rows and in columns`() = runTest(timeout = 1.minutes) {
        val names = listOf("h-notice.jpg", "v-multi-notice.jpg", "textbook-vertical.jpg", "ruby-horizontal.jpg", "novel-ruby-photo.jpg", "large-48mp.jpg")
        for (name in names) {
            assertEquals(SentenceSplitter.split(truth.getValue(name)), SentenceSplitter.split(reader.read(open(name)).text), name)
        }
    }

    @Test
    fun `a photo taken the wrong way up is read all the same`() = runTest(timeout = 3.minutes) {
        for (name in listOf("h-notice.jpg", "novel-photo.jpg", "mixed-magazine.jpg", "large-48mp.jpg")) for (quarters in 1..3) {
            val text = truth.getValue(name)
            val read = reader.read(UprightSource(open(name), quarters, mirrored = false)).text
            val wrong = mistakes(text.filterNot { it.isWhitespace() }, read.filterNot { it.isWhitespace() })
            assertTrue(wrong <= text.length * 0.05, "$name, turned $quarters times, has $wrong mistakes:\n$read")
        }
    }

    @Test
    fun `a few letters that make sense the wrong way up turn no photo`() = runTest(timeout = 1.minutes) {
        val notice = open("h-notice.jpg")
        val line = Strip.cut(notice, reader.read(notice).lines.first { it.characters.size == 10 }.place)
        // On paper that gets darker from top to bottom.
        val width = line.width + 80
        val picture = PixelsSource(Pixels(width, 160, IntArray(width * 160) { i ->
            val x = i % width - 40
            val y = i / width
            val light = if (x in 0 until line.width && y - 64 in 0 until Strip.HEIGHT) Light.brightness(line.pixels.colors[(y - 64) * line.width + x]) else Light.brightness(line.pixels.colors[0])
            (light * (1 - y / 320f)).toInt() * 0x010101
        }))

        /** What the page says if the network sees nothing in an upright line, and [letters] in one that stands on its head. */
        suspend fun read(letters: String): String {
            val seen = Network { input, _ ->
                val isUpright = input.take(3 * 256).average() > input.slice(21 * 256 until 24 * 256).average()
                val steps = if (isUpright) 1 else letters.length + 1
                listOf(
                    FloatArray(steps * 5) { if (it % 5 == 0 && it / 5 < steps - 1) it / 5 + 1f else 0f },
                    FloatArray(steps * 5) { 0.95f },
                    FloatArray(steps * 32) { if (it % 32 == it / 32 * 32 / steps + 1) 1f else 0f },
                )
            }
            val second = SecondOpinion(letters) { Network { _, _ -> listOf(FloatArray(6), FloatArray(6)) } }
            return PageReader(OcrModels.finder(), LineReader(seen, letters), second, Dispatchers.Default).read(picture).text
        }
        assertEquals("", read("かもめ"))
        assertEquals("いろはにほへとちりぬ", read("いろはにほへとちりぬ"))
    }

    @Test
    fun `the wrong direction in the settings does no harm where the page is clear`() = runTest(timeout = 1.minutes) {
        for (name in listOf("h-notice.jpg", "novel-photo.jpg", "v-multi-notice.jpg")) {
            val page = reader.read(open(name))
            for (orientation in Orientation.entries) assertEquals(page.text, reader.read(open(name), orientation).text, "$name, $orientation")
        }
    }

    @Test
    fun `pictures without text or of odd sizes are empty pages`() = runTest(timeout = 1.minutes) {
        for ((width, height) in listOf(1 to 1, 7 to 3, 1 to 900, 3000 to 5, 31 to 33, 640 to 480)) {
            for (color in listOf(0x000000, 0x7F7F7F, 0xFFFFFF)) {
                val empty = PixelsSource(Pixels(width, height, IntArray(width * height) { color }))
                for (orientation in Orientation.entries) assertEquals("", reader.read(empty, orientation).text, "$width x $height")
            }
        }
        // Whatever it sees in noise: this only has to come to an end.
        val random = Random(1)
        reader.read(PixelsSource(Pixels(800, 600, IntArray(800 * 600) { random.nextInt(0x1000000) })))
    }

    @Test
    fun `a rule between two cells keeps their texts apart`() = runTest(timeout = 1.minutes) {
        val notice = open("h-notice.jpg")
        val line = reader.read(notice).lines.first { it.characters.size in 6..20 }
        val cell = Strip.cut(notice, line.place).let { strip -> strip.printed().let { strip.part(it.first, it.last + 1) } }

        /** The same text twice, so close together that the finder takes it for one line. */
        fun twice(ruled: Boolean): PixelSource {
            val width = cell.width * 2 + 90
            return PixelsSource(Pixels(width, 160, IntArray(width * 160) { i ->
                val x = i % width - 40
                val y = i / width - 64
                val inCell = if (x < cell.width) x else x - cell.width - 10
                if (ruled && x == cell.width + 5 && y in -30..62) 0x404040
                else if (y in 0 until Strip.HEIGHT && inCell in 0 until cell.width) cell.pixels.colors[y * cell.width + inCell]
                else cell.pixels.colors[0]
            }))
        }
        assertEquals("${line.text}\n${line.text}", reader.read(twice(ruled = true)).text)
        assertEquals(1, reader.read(twice(ruled = false)).lines.size)
    }

    @Test
    fun `furigana are not worth a second look, other small print is`() = runTest(timeout = 1.minutes) {
        val notice = open("h-notice.jpg")
        val line = Strip.cut(notice, reader.read(notice).lines.first { it.characters.size in 6..20 }.place)
        val large = PixelsSource(line.pixels).resized(line.width * 5 / 2, Strip.HEIGHT * 5 / 2)
        val width = large.width + 80
        val picture = PixelsSource(Pixels(width, 160, IntArray(width * 160) { i ->
            val x = i % width - 40
            val y = i / width
            if (x in 0 until line.width && y - 24 in 0 until Strip.HEIGHT) line.pixels.colors[(y - 24) * line.width + x]
            else if (x in 0 until large.width && y - 56 in 0 until large.height) large.colors[(y - 56) * large.width + x]
            else line.pixels.colors[0]
        }))

        /** How many lines the second network is asked about if the first one sees only this character, and is not sure of it. */
        suspend fun asked(character: String): Int {
            val seen = Network { _, _ -> listOf(FloatArray(20) { if (it % 5 == 0 && it < 15) 1f else 0f }, FloatArray(20) { 0.7f }, FloatArray(4 * 32) { if (it % 32 == it / 32 * 10 + 5) 1f else 0f }) }
            val asked = AtomicInteger()
            val second = SecondOpinion(character) { Network { _, _ -> listOf(FloatArray(6), FloatArray(6)).also { asked.incrementAndGet() } } }
            PageReader(OcrModels.finder(), LineReader(seen, character), second, Dispatchers.Default).read(picture)
            return asked.get()
        }
        assertEquals(1, asked("き"))
        assertEquals(2, asked("今"))
    }

    @Test
    fun `the practice page is full of one character`() = runTest(timeout = 1.minutes) {
        val page = reader.practise()
        assertTrue(page.text.length > 200)
        assertEquals(setOf('田'), page.text.filterNot { it.isWhitespace() }.toSet())
    }

    @Test
    fun `progress only goes forward`() = runTest(timeout = 1.minutes) {
        val progress = Collections.synchronizedList(ArrayList<Float>())
        reader.read(open("h-notice.jpg")) { progress += it }
        assertEquals(1f, progress.max())
        assertTrue(progress.first() < 0.5f && progress.size > 5)
    }

    @Test
    fun `reading can be stopped`() = runTest(timeout = 1.minutes) {
        var lines = 0
        assertFailsWith<CancellationException> {
            coroutineScope {
                reader.read(open("novel-photo.jpg")) {
                    lines++
                    cancel()
                }
            }
        }
        assertTrue(lines < 8, "It went on for $lines lines")
    }

    /** How many characters have to be put in, taken out or changed. */
    private fun mistakes(a: String, b: String): Int {
        var row = IntArray(b.length + 1) { it }
        for (i in a.indices) {
            val next = IntArray(b.length + 1)
            next[0] = i + 1
            for (j in b.indices) next[j + 1] = min(min(next[j], row[j + 1]) + 1, row[j] + if (a[i] == b[j]) 0 else 1)
            row = next
        }
        return row.last()
    }

    private companion object {
        val reader by lazy { OcrModels.reader() }
    }
}
