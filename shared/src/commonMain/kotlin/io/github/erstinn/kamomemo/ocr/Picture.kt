package io.github.erstinn.kamomemo.ocr

import androidx.compose.ui.graphics.ImageBitmap
import io.github.erstinn.kamomemo.core.ocr.PixelSource

/** A picture to read text from, the right way up. */
expect class Picture {
    /** Every pixel the picture has. */
    val pixels: PixelSource

    /** A small JPEG for the history. */
    fun thumbnail(): ByteArray

    fun forDisplay(): ImageBitmap
}

/** A picture the user chose. [load] throws an exception when it cannot be read; [discard] is called afterwards. */
class PictureSource(val discard: () -> Unit = {}, val load: suspend () -> Picture)

/** Sizes are limited by area, because screenshots can be very long. */
internal object PictureSizes {
    /** Pictures up to this size are held in memory as they are, which includes the photos of most phones. */
    const val WHOLE = 16_000_000
    const val DISPLAY = 3_000_000
    const val THUMBNAIL = 700_000
}

/** Decodes a stored thumbnail, no larger than needed for a view of [width] pixels. */
expect fun decodeThumbnail(jpeg: ByteArray, width: Int = Int.MAX_VALUE): ImageBitmap?
