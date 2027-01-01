package io.github.erstinn.kamomemo

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import android.os.Debug
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import io.github.erstinn.kamomemo.data.Vocabulary
import io.github.erstinn.kamomemo.ocr.JapaneseTextReader
import io.github.erstinn.kamomemo.ocr.Pictures
import java.io.File
import java.io.FileNotFoundException
import kotlin.concurrent.thread
import kotlinx.coroutines.runBlocking
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assume.assumeTrue
import org.junit.Test
import org.junit.runner.RunWith

/**
 * Reads the pictures in benchmark/ the way the app does and writes down what it found, for
 * tools/benchmark/score.py. Only runs when asked to: -e benchmark true, and maybe -e sets test,real
 */
@RunWith(AndroidJUnit4::class)
class OcrBenchmark {
    private val instrumentation = InstrumentationRegistry.getInstrumentation()
    private val context = instrumentation.targetContext
    private val pictures = instrumentation.context.assets
    private val output = File(context.getExternalFilesDir(null), "benchmark").apply { mkdirs() }
    private val sets = (InstrumentationRegistry.getArguments().getString("sets") ?: "unseen,layouts,test,real,photos,dev").split(',')

    private fun forEachPicture(set: String, work: (String, File) -> JSONObject): JSONArray? {
        val truth = try {
            pictures.open("$set/truth.json").use { it.readBytes().decodeToString() }
        } catch (_: FileNotFoundException) {
            return null
        }
        val results = JSONArray()
        for (page in JSONArray(truth).let { all -> List(all.length()) { all.getJSONObject(it) } }) {
            val name = page.getString("file")
            val file = File(context.cacheDir, name)
            pictures.open("$set/$name").use { input -> file.outputStream().use(input::copyTo) }
            results.put(work(name, file).put("file", name))
            file.delete()
        }
        return results
    }

    /** [read] gives the text of a picture as the app shows it, and as it was before corrections. */
    private fun readEveryPicture(name: String, read: suspend (File) -> Pair<String, String>) {
        for (set in sets) {
            val results = forEachPicture(set) { _, file ->
                val memory = PeakMemory()
                val start = System.nanoTime()
                val (text, uncorrected) = runBlocking { read(file) }
                val millis = (System.nanoTime() - start) / 1_000_000
                JSONObject().put("text", text).put("read", uncorrected).put("millis", millis).put("peakMb", memory.stop())
                    .put("nativeMb", Debug.getNativeHeapAllocatedSize() shr 20)
                    .put("javaMb", Runtime.getRuntime().run { totalMemory() - freeMemory() } shr 20)
            }
            if (results != null) File(output, "$name$set.json").writeText(results.toString())
        }
    }

    @Test
    fun readsEveryPicture() {
        assumeTrue(InstrumentationRegistry.getArguments().getString("benchmark") == "true")
        val reader = JapaneseTextReader(context)
        val vocabulary = Vocabulary(context)
        // The app does this while it starts.
        runBlocking {
            reader.warmUp()
            vocabulary.warmUp()
        }
        readEveryPicture("") {
            val page = reader.read(Pictures.load(context.contentResolver, Uri.fromFile(it)))
            vocabulary.correct(page).text to page.text
        }
    }

    /** The way the app read pictures up to version 1.1, on the same machine. */
    @Test
    fun readsEveryPictureWithMlKit() {
        assumeTrue(InstrumentationRegistry.getArguments().getString("benchmark") == "true")
        val reader = MlKitTextReader()
        runBlocking { reader.read(Bitmap.createBitmap(400, 400, Bitmap.Config.ARGB_8888)) }
        readEveryPicture("before-") { file ->
            val size = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            BitmapFactory.decodeFile(file.path, size)
            var sample = 1
            while (size.outWidth.toLong() * size.outHeight / (sample * sample) > 12_000_000) sample *= 2
            val text = reader.read(checkNotNull(BitmapFactory.decodeFile(file.path, BitmapFactory.Options().apply { inSampleSize = sample })))
            text to text
        }
    }

    /** The most memory the app held, looked up fifty times a second. */
    private class PeakMemory {
        @Volatile private var running = true
        private var peak = 0
        private val watcher = thread {
            while (running) {
                peak = maxOf(peak, resident())
                Thread.sleep(20)
            }
        }

        private fun resident() = File("/proc/self/status").readLines().first { it.startsWith("VmRSS") }.filter { it.isDigit() }.toInt() / 1024

        fun stop(): Int {
            running = false
            watcher.join()
            return peak
        }
    }
}
