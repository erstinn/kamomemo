package io.github.erstinn.kamomemo.ocr

import io.github.erstinn.kamomemo.core.text.LineJoiner
import io.github.erstinn.kamomemo.core.text.OcrBlock
import io.github.erstinn.kamomemo.core.text.OcrBox
import io.github.erstinn.kamomemo.core.text.OcrLine
import io.github.erstinn.kamomemo.core.text.ReadingOrder
import kotlin.math.PI
import kotlin.math.atan2
import kotlin.math.roundToInt
import kotlinx.cinterop.BetaInteropApi
import kotlinx.cinterop.CValue
import kotlinx.cinterop.ExperimentalForeignApi
import kotlinx.cinterop.ObjCObjectVar
import kotlinx.cinterop.alloc
import kotlinx.cinterop.memScoped
import kotlinx.cinterop.ptr
import kotlinx.cinterop.useContents
import kotlinx.cinterop.value
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import platform.CoreGraphics.CGPoint
import platform.Foundation.NSError
import platform.Vision.VNImageRequestHandler
import platform.Vision.VNRecognizeTextRequest
import platform.Vision.VNRecognizedText
import platform.Vision.VNRecognizedTextObservation
import platform.Vision.VNRequestTextRecognitionLevelAccurate

/** Apple's text recognition. It is part of iOS and works offline. */
@OptIn(ExperimentalForeignApi::class, BetaInteropApi::class)
class VisionTextReader : TextReader {

    override suspend fun read(picture: Picture): String = withContext(Dispatchers.Default) {
        val request = VNRecognizeTextRequest().apply {
            recognitionLevel = VNRequestTextRecognitionLevelAccurate
            recognitionLanguages = listOf("ja-JP", "en-US")
            // It would "correct" words that are only rare.
            usesLanguageCorrection = false
        }
        val image = checkNotNull(picture.image.CGImage) { "The picture is empty" }
        memScoped {
            val error = alloc<ObjCObjectVar<NSError?>>()
            val done = VNImageRequestHandler(image, options = emptyMap<Any?, Any>()).performRequests(listOf(request), error.ptr)
            if (!done) error(error.value?.localizedDescription ?: "Text recognition failed")
        }
        val found = request.results.orEmpty().filterIsInstance<VNRecognizedTextObservation>()
        LineJoiner.join(listOf(blocks(found, picture)).flatten())
    }

    private class Line(val text: String, val corners: List<Pair<Int, Int>>) {
        val angle: Double
            get() {
                val (start, end) = corners
                return atan2((end.second - start.second).toDouble(), (end.first - start.first).toDouble()) * 180 / PI
            }
    }

    private fun blocks(found: List<VNRecognizedTextObservation>, picture: Picture): List<OcrBlock> {
        val lines = found.mapNotNull { observation ->
            val text = (observation.topCandidates(1u).firstOrNull() as VNRecognizedText?)?.string ?: return@mapNotNull null
            Line(text, with(observation) { listOf(topLeft, topRight, bottomRight, bottomLeft) }.map { it.inPixels(picture) })
        }
        if (lines.isEmpty()) return emptyList()
        val tilt = lines.map { it.angle }.sorted()[lines.size / 2]
        return ReadingOrder.blocks(
            lines.map { line ->
                val box = OcrBox.of(line.corners, tilt)
                OcrLine(line.text, box.left, box.top, box.right, box.bottom)
            },
        )
    }

    /** Vision counts from 0 to 1, and from the bottom up. */
    private fun CValue<CGPoint>.inPixels(picture: Picture) = useContents {
        (x * picture.width).roundToInt() to ((1 - y) * picture.height).roundToInt()
    }
}
