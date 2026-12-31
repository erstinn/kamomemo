package io.github.erstinn.kamomemo.ocr

import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.toComposeImageBitmap
import io.github.erstinn.kamomemo.core.ocr.PixelSource
import io.github.erstinn.kamomemo.core.ocr.Pixels
import io.github.erstinn.kamomemo.core.ocr.PixelsSource
import io.github.erstinn.kamomemo.core.vocab.toByteArray
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.math.sqrt
import kotlinx.cinterop.BetaInteropApi
import kotlinx.cinterop.ExperimentalForeignApi
import kotlinx.cinterop.addressOf
import kotlinx.cinterop.convert
import kotlinx.cinterop.useContents
import kotlinx.cinterop.usePinned
import org.jetbrains.skia.Image
import platform.CoreGraphics.CGBitmapContextCreate
import platform.CoreGraphics.CGColorSpaceCreateWithName
import platform.CoreGraphics.CGColorSpaceRelease
import platform.CoreGraphics.CGContextFillRect
import platform.CoreGraphics.CGContextRelease
import platform.CoreGraphics.CGContextScaleCTM
import platform.CoreGraphics.CGContextSetInterpolationQuality
import platform.CoreGraphics.CGContextSetRGBFillColor
import platform.CoreGraphics.CGContextTranslateCTM
import platform.CoreGraphics.CGImageAlphaInfo
import platform.CoreGraphics.CGRectMake
import platform.CoreGraphics.CGSizeMake
import platform.CoreGraphics.kCGBitmapByteOrder32Little
import platform.CoreGraphics.kCGColorSpaceSRGB
import platform.CoreGraphics.kCGInterpolationHigh
import platform.Foundation.NSData
import platform.Foundation.create
import platform.UIKit.UIGraphicsImageRenderer
import platform.UIKit.UIGraphicsImageRendererFormat
import platform.UIKit.UIGraphicsPopContext
import platform.UIKit.UIGraphicsPushContext
import platform.UIKit.UIImage
import platform.UIKit.UIImageJPEGRepresentation

/** [image] can lie on its side; whatever is drawn from it is upright. */
@OptIn(ExperimentalForeignApi::class)
actual class Picture private constructor(private val image: UIImage) {

    val width = image.pixelWidth().roundToInt()
    val height = image.pixelHeight().roundToInt()

    actual val pixels: PixelSource by lazy {
        val factor = sqrt(PictureSizes.WHOLE / (width.toDouble() * height))
        if (factor >= 1) PixelsSource(image.draw(0, 0, width, height, width, height)) else {
            val small = max(1, (width * factor).toInt()) to max(1, (height * factor).toInt())
            LargePixels(image, width, height, PixelsSource(image.draw(0, 0, small.first, small.second, small.first, small.second)))
        }
    }

    actual fun thumbnail(): ByteArray = image.fit(PictureSizes.THUMBNAIL).jpeg(0.75)

    actual fun forDisplay(): ImageBitmap =
        Image.makeFromEncoded(image.fit(PictureSizes.DISPLAY).jpeg(0.9)).toComposeImageBitmap()

    companion object {
        fun of(image: UIImage) = Picture(image)

        /** Null when this is not a picture. */
        fun of(data: NSData): Picture? = UIImage.imageWithData(data)?.let(::of)
    }
}

private class LargePixels(
    private val image: UIImage,
    override val width: Int,
    override val height: Int,
    override val overview: PixelSource,
) : PixelSource {
    override fun read(left: Int, top: Int, width: Int, height: Int) = image.draw(left, top, width, height, this.width, this.height)
}

/** A part of the picture as if all of it were [fullWidth] by [fullHeight] pixels, upright and on white. */
@OptIn(ExperimentalForeignApi::class)
private fun UIImage.draw(left: Int, top: Int, width: Int, height: Int, fullWidth: Int, fullHeight: Int): Pixels {
    val colors = IntArray(width * height)
    colors.usePinned { memory ->
        val space = CGColorSpaceCreateWithName(kCGColorSpaceSRGB)
        val layout = CGImageAlphaInfo.kCGImageAlphaNoneSkipFirst.value or kCGBitmapByteOrder32Little
        val context = CGBitmapContextCreate(memory.addressOf(0), width.convert(), height.convert(), 8u, (width * 4).convert(), space, layout)
        CGColorSpaceRelease(space)
        checkNotNull(context) { "There is not enough memory for this picture" }
        CGContextSetRGBFillColor(context, 1.0, 1.0, 1.0, 1.0)
        CGContextFillRect(context, CGRectMake(0.0, 0.0, width.toDouble(), height.toDouble()))
        CGContextSetInterpolationQuality(context, kCGInterpolationHigh)
        // UIKit counts from the top, and a context from the bottom.
        CGContextTranslateCTM(context, 0.0, height.toDouble())
        CGContextScaleCTM(context, 1.0, -1.0)
        UIGraphicsPushContext(context)
        drawInRect(CGRectMake(-left.toDouble(), -top.toDouble(), fullWidth.toDouble(), fullHeight.toDouble()))
        UIGraphicsPopContext()
        CGContextRelease(context)
    }
    return Pixels(width, height, colors)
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
private fun UIImage.pixelHeight() = size.useContents { height } * scale

private fun UIImage.fit(pixels: Int): UIImage = scaled(min(1.0, sqrt(pixels / (pixelWidth() * pixelHeight()))))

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
