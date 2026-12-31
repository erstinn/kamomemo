package io.github.erstinn.kamomemo.ocr

import android.content.ContentResolver
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.BitmapRegionDecoder
import android.graphics.Matrix
import android.graphics.Rect
import android.net.Uri
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.core.graphics.scale
import androidx.exifinterface.media.ExifInterface
import io.github.erstinn.kamomemo.core.ocr.PixelSource
import io.github.erstinn.kamomemo.core.ocr.Pixels
import io.github.erstinn.kamomemo.core.ocr.UprightSource
import java.io.ByteArrayOutputStream
import java.io.FileNotFoundException
import java.io.IOException
import kotlin.math.min
import kotlin.math.sqrt

/** [bitmap] is as it is in the file. It becomes upright when it is mirrored, if need be, and turned by [quarters]. */
actual class Picture internal constructor(
    private val bitmap: Bitmap,
    private val quarters: Int,
    private val mirrored: Boolean,
    /** The file, if [bitmap] is only a smaller copy. */
    private val original: BitmapRegionDecoder?,
) {
    constructor(bitmap: Bitmap) : this(bitmap, 0, false, null)

    actual val pixels: PixelSource = UprightSource(
        BitmapPixels(bitmap).let { if (original == null) it else FilePixels(original, it) },
        quarters,
        mirrored,
    )

    actual fun thumbnail(): ByteArray = Pictures.compress(fit(PictureSizes.THUMBNAIL))
    actual fun forDisplay(): ImageBitmap = fit(PictureSizes.DISPLAY).asImageBitmap()

    private fun fit(pixels: Int): Bitmap {
        val factor = min(1.0, sqrt(pixels.toDouble() / (bitmap.width.toLong() * bitmap.height)))
        val small = if (factor == 1.0) bitmap else {
            bitmap.scale((bitmap.width * factor).toInt().coerceAtLeast(1), (bitmap.height * factor).toInt().coerceAtLeast(1))
        }
        if (quarters == 0 && !mirrored) return small
        val matrix = Matrix()
        if (mirrored) matrix.postScale(-1f, 1f)
        matrix.postRotate(quarters * 90f)
        return Bitmap.createBitmap(small, 0, 0, small.width, small.height, matrix, true)
    }
}

private class BitmapPixels(private val bitmap: Bitmap) : PixelSource {
    override val width get() = bitmap.width
    override val height get() = bitmap.height

    override fun read(left: Int, top: Int, width: Int, height: Int): Pixels {
        val colors = IntArray(width * height)
        bitmap.getPixels(colors, 0, width, left, top, width, height)
        if (bitmap.hasAlpha()) for (i in colors.indices) colors[i] = onWhite(colors[i])
        return Pixels(width, height, colors)
    }

    /** Where a picture is see-through, one sees white paper. */
    private fun onWhite(color: Int): Int {
        val alpha = color ushr 24
        if (alpha == 0xFF) return color
        fun mix(value: Int) = (value * alpha + 255 * (255 - alpha)) / 255
        return mix(color shr 16 and 0xFF) shl 16 or (mix(color shr 8 and 0xFF) shl 8) or mix(color and 0xFF)
    }
}

private class FilePixels(private val file: BitmapRegionDecoder, override val overview: PixelSource) : PixelSource {
    override val width get() = file.width
    override val height get() = file.height

    override fun read(left: Int, top: Int, width: Int, height: Int): Pixels {
        val part = file.decodeRegion(Rect(left, top, left + width, top + height), null) ?: throw IOException("The picture is damaged")
        return BitmapPixels(part).read(0, 0, width, height).also { part.recycle() }
    }
}

fun pictureSource(resolver: ContentResolver, uri: Uri, discard: () -> Unit = {}) =
    PictureSource(discard) { Pictures.load(resolver, uri) }

actual fun decodeThumbnail(jpeg: ByteArray, width: Int): ImageBitmap? = Pictures.decode(jpeg, width)?.asImageBitmap()

object Pictures {
    /** Throws [IOException] when the picture cannot be read. */
    fun load(resolver: ContentResolver, uri: Uri): Picture {
        val bytes = try {
            resolver.openInputStream(uri)?.use { it.readBytes() }
        } catch (e: SecurityException) {
            throw IOException("No permission to read this picture", e)
        } ?: throw FileNotFoundException(uri.toString())

        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeByteArray(bytes, 0, bytes.size, bounds)
        if (bounds.outWidth <= 0) throw IOException("This is not a picture")
        var sample = 1
        while (bounds.outWidth.toLong() * bounds.outHeight / (sample * sample) > PictureSizes.WHOLE) sample *= 2
        var bitmap = unpack(bytes, sample)
        while (bitmap == null) {
            // Too little memory left for this one.
            if (sample >= 16) throw IOException("There is not enough memory for this picture")
            sample *= 2
            bitmap = unpack(bytes, sample)
        }
        val exif = ExifInterface(bytes.inputStream())
        return Picture(bitmap, exif.rotationDegrees / 90, exif.isFlipped, if (sample == 1) null else open(bytes))
    }

    /** Null when there is too little memory. */
    private fun unpack(bytes: ByteArray, sample: Int): Bitmap? = try {
        BitmapFactory.decodeByteArray(bytes, 0, bytes.size, BitmapFactory.Options().apply { inSampleSize = sample })
            ?: throw IOException("This is not a picture")
    } catch (_: OutOfMemoryError) {
        null
    }

    /** Null for the few kinds of picture that can only be unpacked as a whole. */
    private fun open(bytes: ByteArray): BitmapRegionDecoder? = try {
        @Suppress("DEPRECATION") // The new one came with Android 12.
        BitmapRegionDecoder.newInstance(bytes, 0, bytes.size, false)
    } catch (_: IOException) {
        null
    }

    fun compress(picture: Bitmap): ByteArray {
        val output = ByteArrayOutputStream()
        picture.compress(Bitmap.CompressFormat.JPEG, 75, output)
        return output.toByteArray()
    }

    /** Decodes a stored thumbnail, no larger than needed for a view of [width] pixels. */
    fun decode(jpeg: ByteArray, width: Int = Int.MAX_VALUE): Bitmap? {
        val options = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeByteArray(jpeg, 0, jpeg.size, options)
        options.inSampleSize = 1
        while (options.outWidth / (options.inSampleSize * 2) >= width) options.inSampleSize *= 2
        options.inJustDecodeBounds = false
        return BitmapFactory.decodeByteArray(jpeg, 0, jpeg.size, options)
    }
}
