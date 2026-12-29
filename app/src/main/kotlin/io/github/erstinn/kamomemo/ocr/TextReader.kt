package io.github.erstinn.kamomemo.ocr

import android.graphics.Bitmap
import com.google.mlkit.vision.common.InputImage
import com.google.mlkit.vision.text.Text
import com.google.mlkit.vision.text.TextRecognition
import com.google.mlkit.vision.text.japanese.JapaneseTextRecognizerOptions
import io.github.erstinn.kamomemo.core.text.LineJoiner
import io.github.erstinn.kamomemo.core.text.OcrBlock
import io.github.erstinn.kamomemo.core.text.OcrBox
import io.github.erstinn.kamomemo.core.text.OcrElement
import io.github.erstinn.kamomemo.core.text.OcrLine
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext

fun interface TextReader {
    /** The text in the picture with wrapped lines rejoined, or an empty string. */
    suspend fun read(picture: Bitmap): String
}

/** ML Kit with the Japanese model that is bundled in the app, so it works offline. */
class MlKitTextReader : TextReader {
    private val recognizer by lazy { TextRecognition.getClient(JapaneseTextRecognizerOptions.Builder().build()) }

    override suspend fun read(picture: Bitmap): String {
        val result = suspendCancellableCoroutine { continuation ->
            recognizer.process(InputImage.fromBitmap(picture, 0))
                .addOnSuccessListener { continuation.resume(it) }
                .addOnFailureListener { continuation.resumeWithException(it) }
        }
        return withContext(Dispatchers.Default) { LineJoiner.join(result.toBlocks()) }
    }

    private fun Text.toBlocks(): List<OcrBlock> {
        val angles = textBlocks.flatMap { it.lines }.map { it.angle.toDouble() }.sorted()
        if (angles.isEmpty()) return emptyList()
        val tilt = angles[angles.size / 2]
        return textBlocks.map { block -> OcrBlock(block.lines.mapNotNull { it.toOcrLine(tilt) }) }
    }

    private fun Text.Line.toOcrLine(tilt: Double): OcrLine? {
        val box = OcrBox.of(cornerPoints?.map { it.x to it.y } ?: return null, tilt)
        val elements = elements.mapNotNull { element ->
            element.cornerPoints?.let { corners ->
                val bounds = OcrBox.of(corners.map { it.x to it.y }, tilt)
                OcrElement(element.text, bounds.left, bounds.right)
            }
        }
        if (elements.isEmpty()) return null
        return OcrLine.of(elements, box.top, box.bottom)
    }
}
