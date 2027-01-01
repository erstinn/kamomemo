package io.github.erstinn.kamomemo.ocr

import io.github.erstinn.kamomemo.core.ocr.LineFinder
import io.github.erstinn.kamomemo.core.ocr.LineReader
import io.github.erstinn.kamomemo.core.ocr.Network
import io.github.erstinn.kamomemo.core.ocr.Orientation
import io.github.erstinn.kamomemo.core.ocr.Page
import io.github.erstinn.kamomemo.core.ocr.PageReader
import io.github.erstinn.kamomemo.core.ocr.SecondOpinion
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.IO
import kotlinx.coroutines.withContext

interface TextReader {
    /** What the picture says. Stops when it is cancelled. [onProgress] gets a number from 0 to 1, on any thread. */
    suspend fun read(picture: Picture, orientation: Orientation = Orientation.AUTO, onProgress: (Float) -> Unit = {}): Page

    /** Gets ready, so that the first picture does not have to wait. Can be cancelled when it has come. */
    suspend fun warmUp() {}
}

/** The files in app/src/main/assets/ocr, which tools/build_ocr_models.py makes. */
interface OcrFiles {
    fun text(name: String): String

    /** [threads] is how many threads may work on one picture. */
    fun network(name: String, threads: Int): Network
}

/** Reads print in Japanese, horizontal and vertical, on the phone itself. */
class JapaneseTextReader(files: OcrFiles, cores: Int) : TextReader {
    // More threads than this would only add a phone's slow cores, and the fast ones would wait for them.
    private val threads = cores.coerceIn(1, 4)

    /** Loaded once and then kept. */
    private val pages by lazy {
        PageReader(
            LineFinder(files.network("detector.onnx", threads)),
            LineReader(files.network("reader.onnx", 1), files.text("characters.txt")),
            SecondOpinion(files.text("second-characters.txt")) { files.network("second-reader.onnx", 1) },
            Dispatchers.Default.limitedParallelism(threads),
        )
    }

    override suspend fun read(picture: Picture, orientation: Orientation, onProgress: (Float) -> Unit): Page =
        loaded().read(picture.pixels, orientation, onProgress)

    override suspend fun warmUp() {
        loaded().practise()
    }

    private suspend fun loaded() = withContext(Dispatchers.IO) { pages }
}
