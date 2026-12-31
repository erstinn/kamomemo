package io.github.erstinn.kamomemo.ocr

import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.toComposeImageBitmap
import io.github.erstinn.kamomemo.core.vocab.toByteArray
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sqrt
import kotlinx.cinterop.BetaInteropApi
import kotlinx.cinterop.ExperimentalForeignApi
import kotlinx.cinterop.addressOf
import kotlinx.cinterop.useContents
import kotlinx.cinterop.usePinned
import org.jetbrains.skia.Image
import platform.CoreGraphics.CGRectMake
import platform.CoreGraphics.CGSizeMake
import platform.Foundation.NSData
import platform.Foundation.create
import platform.UIKit.UIGraphicsImageRenderer
import platform.UIKit.UIGraphicsImageRendererFormat
import platform.UIKit.UIImage
import platform.UIKit.UIImageJPEGRepresentation

/** [image] is not larger than [PictureSizes.RECOGNITION], and one of its points is one pixel. */
@OptIn(ExperimentalForeignApi::class)
actual class Picture private constructor(val image: UIImage) {

    val width = image.size.useContents { width }
    val height = image.size.useContents { height }

    actual fun thumbnail(): ByteArray = image.fit(PictureSizes.THUMBNAIL).jpeg(0.75)

    actual fun forDisplay(): ImageBitmap =
        Image.makeFromEncoded(image.fit(PictureSizes.DISPLAY).jpeg(0.9)).toComposeImageBitmap()

    companion object {
        /** Drawing the picture anew also turns it the right way up. */
        fun of(image: UIImage) = Picture(image.fit(PictureSizes.RECOGNITION))

        /** Null when this is not a picture. */
        fun of(data: NSData): Picture? = UIImage.imageWithData(data)?.let(::of)
    }
}

actual fun decodeThumbnail(jpeg: ByteArray, width: Int): ImageBitmap? {
    val image = UIImage.imageWithData(jpeg.toNSData()) ?: return null
    val factor = image.pixelWidth() / max(width, 1)
    if (factor < 2) return Image.makeFromEncoded(jpeg).toComposeImageBitmap()
    return Image.makeFromEncoded(image.scaled(1 / factor).jpeg(0.9)).toComposeImageBitmap()
}

@OptIn(ExperimentalForeignApi::class)
private fun UIImage.pixelWidth() = size.useContents { width } * scale

@OptIn(ExperimentalForeignApi::class)
private fun UIImage.fit(pixels: Int): UIImage {
    val area = size.useContents { width * height } * scale * scale
    return scaled(min(1.0, sqrt(pixels / area)))
}

/** A copy of [factor] times as many pixels in each direction, drawn upright on white. */
@OptIn(ExperimentalForeignApi::class)
private fun UIImage.scaled(factor: Double): UIImage {
    val source = this
    val width = max(1.0, (size.useContents { width } * scale * factor).toLong().toDouble())
    val height = max(1.0, (size.useContents { height } * scale * factor).toLong().toDouble())
    val format = UIGraphicsImageRendererFormat.defaultFormat().apply {
        scale = 1.0
        opaque = true
    }
    return UIGraphicsImageRenderer(CGSizeMake(width, height), format).imageWithActions { context ->
        val area = CGRectMake(0.0, 0.0, width, height)
        platform.UIKit.UIColor.whiteColor.setFill()
        context?.fillRect(area)
        source.drawInRect(area)
    }
}

private fun UIImage.jpeg(quality: Double): ByteArray =
    checkNotNull(UIImageJPEGRepresentation(this, quality)) { "The picture could not be stored" }.toByteArray()

@OptIn(ExperimentalForeignApi::class, BetaInteropApi::class)
internal fun ByteArray.toNSData(): NSData =
    if (isEmpty()) NSData() else usePinned { NSData.create(bytes = it.addressOf(0), length = size.toULong()) }
