package io.github.erstinn.kamomemo.ocr

import android.content.ContentResolver
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Matrix
import android.net.Uri
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.core.graphics.scale
import androidx.exifinterface.media.ExifInterface
import java.io.ByteArrayOutputStream
import java.io.FileNotFoundException
import java.io.IOException
import kotlin.math.min
import kotlin.math.sqrt

actual class Picture(val bitmap: Bitmap) {
    actual fun thumbnail(): ByteArray = Pictures.thumbnail(bitmap)
    actual fun forDisplay(): ImageBitmap = Pictures.forDisplay(bitmap).asImageBitmap()
}

fun pictureSource(resolver: ContentResolver, uri: Uri, discard: () -> Unit = {}) =
    PictureSource(discard) { Picture(Pictures.load(resolver, uri)) }

actual fun decodeThumbnail(jpeg: ByteArray, width: Int): ImageBitmap? = Pictures.decode(jpeg, width)?.asImageBitmap()

/** Loading and shrinking pictures. */
object Pictures {
    /** The picture the right way up. Throws [IOException] when it cannot be read. */
    fun load(resolver: ContentResolver, uri: Uri): Bitmap {
        val bytes = try {
            resolver.openInputStream(uri)?.use { it.readBytes() }
        } catch (e: SecurityException) {
            throw IOException("No permission to read this picture", e)
        } ?: throw FileNotFoundException(uri.toString())

        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeByteArray(bytes, 0, bytes.size, bounds)
        val options = BitmapFactory.Options()
        options.inSampleSize = 1
        while (bounds.outWidth.toLong() * bounds.outHeight / (options.inSampleSize * options.inSampleSize) > PictureSizes.RECOGNITION) {
            options.inSampleSize *= 2
        }
        val bitmap = BitmapFactory.decodeByteArray(bytes, 0, bytes.size, options) ?: throw IOException("This is not a picture")
        return upright(bitmap, ExifInterface(bytes.inputStream()))
    }

    private fun upright(bitmap: Bitmap, exif: ExifInterface): Bitmap {
        if (exif.rotationDegrees == 0 && !exif.isFlipped) return bitmap
        val matrix = Matrix()
        if (exif.isFlipped) matrix.postScale(-1f, 1f)
        matrix.postRotate(exif.rotationDegrees.toFloat())
        return Bitmap.createBitmap(bitmap, 0, 0, bitmap.width, bitmap.height, matrix, true)
    }

    fun forDisplay(picture: Bitmap) = picture.fit(PictureSizes.DISPLAY)

    fun thumbnail(picture: Bitmap): ByteArray {
        val output = ByteArrayOutputStream()
        picture.fit(PictureSizes.THUMBNAIL).compress(Bitmap.CompressFormat.JPEG, 75, output)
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

    private fun Bitmap.fit(pixels: Int): Bitmap {
        val factor = min(1.0, sqrt(pixels.toDouble() / (width.toLong() * height)))
        if (factor == 1.0) return this
        return scale((width * factor).toInt().coerceAtLeast(1), (height * factor).toInt().coerceAtLeast(1))
    }
}
