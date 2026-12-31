package io.github.erstinn.kamomemo

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import androidx.core.graphics.scale
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.google.android.gms.tasks.Tasks
import com.google.mlkit.vision.common.InputImage
import com.google.mlkit.vision.text.TextRecognition
import com.google.mlkit.vision.text.japanese.JapaneseTextRecognizerOptions
import io.github.erstinn.kamomemo.ocr.JapaneseTextReader
import io.github.erstinn.kamomemo.ocr.Pictures
import java.io.File
import java.io.FileNotFoundException
import kotlin.concurrent.thread
import kotlin.math.min
import kotlin.math.sqrt
import kotlinx.coroutines.runBlocking
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assume.assumeTrue
import org.junit.Test
import org.junit.runner.RunWith

/**
 * Reads the pictures in benchmark/ the way the app does and writes what it found to the app's own files,
 * for tools/benchmark/score.py. Only runs when asked to: -e benchmark true
 */
@RunWith(AndroidJUnit4::class)
class OcrBenchmark {
    private val instrumentation = InstrumentationRegistry.getInstrumentation()
    private val context = instrumentation.targetContext
    private val pictures = instrumentation.context.assets
    private val output = File(context.filesDir, "benchmark").apply { mkdirs() }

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

    private fun readEveryPicture(name: String, read: suspend (File) -> String) {
        for (set in SETS) {
            val results = forEachPicture(set) { _, file ->
                val memory = PeakMemory()
                val start = System.nanoTime()
                val text = runBlocking { read(file) }
                val millis = (System.nanoTime() - start) / 1_000_000
                JSONObject().put("text", text).put("millis", millis).put("peakMb", memory.stop())
            }
            if (results != null) File(output, "$name$set.json").writeText(results.toString())
        }
    }

    @Test
    fun readsEveryPicture() {
        assumeTrue(InstrumentationRegistry.getArguments().getString("benchmark") == "true")
        val reader = JapaneseTextReader(context)
        // Loading the networks is not part of reading a picture.
        runBlocking { reader.warmUp() }
        readEveryPicture("") { reader.read(Pictures.load(context.contentResolver, Uri.fromFile(it))).text }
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
            reader.read(checkNotNull(BitmapFactory.decodeFile(file.path, BitmapFactory.Options().apply { inSampleSize = sample })))
        }
    }

    /** What ML Kit itself says, to try out on a computer what can be made of it. */
    @Test
    fun recordsWhatMlKitSees() {
        assumeTrue(InstrumentationRegistry.getArguments().getString("benchmark") == "true")
        val recognizer = TextRecognition.getClient(JapaneseTextRecognizerOptions.Builder().build())
        for (set in SETS) {
            val results = forEachPicture(set) { _, file ->
                val whole = checkNotNull(BitmapFactory.decodeFile(file.path))
                val factor = min(1.0, sqrt(12_000_000.0 / (whole.width.toLong() * whole.height)))
                val bitmap = if (factor == 1.0) whole else whole.scale((whole.width * factor).toInt(), (whole.height * factor).toInt())
                val text = Tasks.await(recognizer.process(InputImage.fromBitmap(bitmap, 0)))
                val lines = JSONArray()
                text.textBlocks.forEachIndexed { index, block ->
                    for (line in block.lines) {
                        val symbols = JSONArray()
                        line.elements.flatMap { it.symbols }.forEach { symbols.put(JSONArray(listOf(it.text, it.confidence))) }
                        val corners = line.cornerPoints.orEmpty().flatMap { listOf(it.x / factor, it.y / factor) }
                        lines.put(
                            JSONObject().put("text", line.text).put("block", index).put("angle", line.angle)
                                .put("confidence", line.confidence).put("corners", JSONArray(corners)).put("symbols", symbols),
                        )
                    }
                }
                JSONObject().put("text", text.text).put("lines", lines)
            }
            if (results != null) File(output, "$set-mlkit.json").writeText(results.toString())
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

    private companion object {
        val SETS = listOf("test", "real", "dev")
    }
}
