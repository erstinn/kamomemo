package io.github.erstinn.kamomemo.ocr

import androidx.compose.ui.graphics.ImageBitmap

/** A picture to read text from, the right way up. */
expect class Picture {
    /** A small JPEG for the history. */
    fun thumbnail(): ByteArray

    fun forDisplay(): ImageBitmap
}

/** A picture the user chose. [load] throws an exception when it cannot be read; [discard] is called afterwards. */
class PictureSource(val discard: () -> Unit = {}, val load: suspend () -> Picture)

/** Sizes are limited by area, because screenshots can be very long. */
internal object PictureSizes {
    /** Enough for small print in a photo of a whole page. */
    const val RECOGNITION = 12_000_000
    const val DISPLAY = 3_000_000
    const val THUMBNAIL = 700_000
}

/** Decodes a stored thumbnail, no larger than needed for a view of [width] pixels. */
expect fun decodeThumbnail(jpeg: ByteArray, width: Int = Int.MAX_VALUE): ImageBitmap?

fun interface TextReader {
    /** The text in the picture with wrapped lines rejoined, or an empty string. */
    suspend fun read(picture: Picture): String
}
