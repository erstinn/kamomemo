package io.github.erstinn.kamomemo

import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.net.Uri
import androidx.exifinterface.media.ExifInterface
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import io.github.erstinn.kamomemo.ocr.Pictures
import java.io.File
import java.io.IOException
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class PicturesTest {
    private val context = ApplicationProvider.getApplicationContext<Context>()

    private fun picture(width: Int, height: Int, orientation: Int = ExifInterface.ORIENTATION_NORMAL): Uri {
        val file = File.createTempFile("picture", ".jpg")
        file.outputStream().use { Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888).compress(Bitmap.CompressFormat.JPEG, 80, it) }
        ExifInterface(file).apply {
            setAttribute(ExifInterface.TAG_ORIENTATION, orientation.toString())
            saveAttributes()
        }
        return Uri.fromFile(file)
    }

    @Test
    fun `turns photos the right way up`() {
        val pixels = Pictures.load(context.contentResolver, picture(400, 200, ExifInterface.ORIENTATION_ROTATE_90)).pixels
        assertEquals(200 to 400, pixels.width to pixels.height)
    }

    @Test
    fun `shrinks thumbnails but keeps long screenshots readable`() {
        val screenshot = Pictures.load(context.contentResolver, picture(1080, 6000))
        assertEquals(1080, screenshot.pixels.width)
        val thumbnail = Pictures.decode(screenshot.thumbnail())!!
        assertTrue("${thumbnail.width}x${thumbnail.height}", thumbnail.width in 330..370)
    }

    @Test
    fun `reports files that are not pictures`() {
        val file = File.createTempFile("text", ".jpg").apply { writeText("not a picture") }
        assertThrows(IOException::class.java) { Pictures.load(context.contentResolver, Uri.fromFile(file)) }
    }

    @Test
    fun `accepts shared pictures, but no paths into the app's own storage`() {
        fun shared(uri: String, type: String = "image/png") = MainActivity.sharedPicture(
            Intent(Intent.ACTION_SEND).setType(type).putExtra(Intent.EXTRA_STREAM, Uri.parse(uri)),
            context.packageName,
        )
        assertNotNull(shared("content://com.android.providers.media/1"))
        assertNull(shared("file:///data/data/${context.packageName}/databases/kamomemo.db"))
        assertNull(shared("content://${context.packageName}.files/camera/photo.jpg"))
        assertNull(shared("content://com.example/1", type = "text/plain"))
        assertNull(MainActivity.sharedPicture(Intent(Intent.ACTION_MAIN), context.packageName))
    }
}
