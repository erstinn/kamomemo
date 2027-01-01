package io.github.erstinn.kamomemo.core.ocr

import io.github.erstinn.kamomemo.core.TestData
import io.github.erstinn.kamomemo.core.correction.Corrector
import java.awt.image.BufferedImage
import java.io.File
import java.lang.management.ManagementFactory
import java.util.Locale
import javax.imageio.ImageIO
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runBlocking

/**
 * Reads the pictures of a benchmark set with the code the phones run, and writes down what it read:
 *
 *     ./gradlew :core:ocrBenchmark --args="../benchmark/test out.json"
 *
 * tools/benchmark/score.py compares the results. The times are those of this computer.
 */
fun main(args: Array<String>) {
    val folder = File(args[0])
    val only = args.drop(2).toSet()
    val reader = OcrModels.reader()
    val corrector = Corrector(TestData.tokenizer, TestData.dictionary)
    val results = folder.listFiles()!!.filter { it.extension in setOf("jpg", "png") && (only.isEmpty() || it.name in only) }.sorted().map { file ->
        val picture = ImageSource(ImageIO.read(file)).let { if (it.width * it.height > 16_000_000) LargeSource(it) else it }
        val start = System.nanoTime()
        val page = runBlocking { reader.read(picture) }
        val corrected = corrector.correct(page)
        val millis = (System.nanoTime() - start) / 1_000_000
        val lines = page.lines.joinToString(",") { line(it, false) } + page.furigana.joinToString("") { "," + line(it, true) }
        val corrections = corrected.corrections.joinToString(",") { quoted("${it.at}${it.read}${it.other}${if (it.isMadeIn(corrected.text)) "" else "?"}") }
        """{"file": ${quoted(file.name)}, "text": ${quoted(corrected.text)}, "read": ${quoted(page.text)}, "corrections": [$corrections], "millis": $millis, "lines": [${lines.trim(',')}]}"""
    }
    File(args[1]).writeText(results.joinToString(",\n", "[", "]\n"))
    println("${results.size} pictures, ${ManagementFactory.getRuntimeMXBean().uptime / 1000} s")
}

private fun line(line: TextLine, furigana: Boolean): String {
    val corners = line.place.corners().joinToString(",") { (x, y) -> String.format(Locale.ROOT, "[%.0f,%.0f]", x, y) }
    return """[${quoted(line.text)}, ${String.format(Locale.ROOT, "%.3f", line.sureness)}, [$corners], $furigana]"""
}

private fun quoted(text: String) = buildString {
    append('"')
    for (c in text) when {
        c == '"' || c == '\\' -> append('\\').append(c)
        c == '\n' -> append("\\n")
        else -> append(c)
    }
    append('"')
}

class ImageSource(private val image: BufferedImage) : PixelSource {
    override val width get() = image.width
    override val height get() = image.height
    override fun read(left: Int, top: Int, width: Int, height: Int) =
        Pixels(width, height, image.getRGB(left, top, width, height, null, 0, width))
}

/** Like a phone, which does not hold a picture of 48 megapixels in memory. */
class LargeSource(private val picture: PixelSource) : PixelSource by picture {
    override val overview = PixelsSource(picture.resized(picture.width / 2, picture.height / 2))
}

/** The networks that the app ships. */
object OcrModels {
    private val folder = File(System.getProperty("kamomemo.ocr"))

    fun finder() = LineFinder(OnnxNetwork(File(folder, "detector.onnx").readBytes(), Runtime.getRuntime().availableProcessors()))

    fun reader() = PageReader(
        finder(),
        LineReader(OnnxNetwork(File(folder, "reader.onnx").readBytes(), 1), File(folder, "characters.txt").readText()),
        SecondOpinion(File(folder, "second-characters.txt").readText()) { OnnxNetwork(File(folder, "second-reader.onnx").readBytes(), 1) },
        Dispatchers.Default,
    )
}
