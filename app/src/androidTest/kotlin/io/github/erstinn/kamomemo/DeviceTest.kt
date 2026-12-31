package io.github.erstinn.kamomemo

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Typeface
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import io.github.erstinn.kamomemo.core.ssh.ClipboardSender
import io.github.erstinn.kamomemo.core.ssh.SendResult
import io.github.erstinn.kamomemo.core.ssh.SshKeys
import io.github.erstinn.kamomemo.core.ssh.SshTarget
import io.github.erstinn.kamomemo.core.text.SentenceSplitter
import io.github.erstinn.kamomemo.data.KeystoreSecretBox
import io.github.erstinn.kamomemo.data.Vocabulary
import io.github.erstinn.kamomemo.ocr.JapaneseTextReader
import io.github.erstinn.kamomemo.ocr.Picture
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Test
import org.junit.runner.RunWith

/** The parts that only exist on Android: its pictures and networks, the Keystore, and SSH without desktop Java. */
@RunWith(AndroidJUnit4::class)
class DeviceTest {
    private val instrumentation = InstrumentationRegistry.getInstrumentation()
    private val context = instrumentation.targetContext

    /** Prints lines like a page, optionally photographed a little askew. */
    private fun page(vararg lines: String, tilt: Float = 0f): Bitmap {
        val bitmap = Bitmap.createBitmap(1100, 160 + lines.size * 78, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bitmap)
        canvas.drawColor(Color.WHITE)
        canvas.rotate(tilt, bitmap.width / 2f, bitmap.height / 2f)
        val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            textSize = 46f
            typeface = Typeface.createFromAsset(context.assets, "composeResources/io.github.erstinn.kamomemo.resources/font/mplus_rounded_medium.ttf")
        }
        lines.forEachIndexed { i, line -> canvas.drawText(line, 80f, 120f + i * 78, paint) }
        return bitmap
    }

    private val notice = arrayOf(
        "来月から電気料金のお支払いは口座振替を",
        "ご利用いただけます。お申し込みは窓口ま",
        "でお越しください。",
    )

    private suspend fun read(picture: Bitmap) = JapaneseTextReader(context).read(Picture(picture)).text

    @Test
    fun readsWrappedJapaneseText() = runBlocking {
        val text = read(page(*notice))
        assertEquals(listOf("来月から電気料金のお支払いは口座振替をご利用いただけます。", "お申し込みは窓口までお越しください。"), SentenceSplitter.split(text))
    }

    @Test
    fun readsTiltedText() = runBlocking {
        val text = read(page(*notice, tilt = 3f))
        assertFalse(text, '\n' in text)
        assertTrue(text, "口座振替をご利用" in text)
    }

    @Test
    fun picturesWithoutTextGiveNothing() = runBlocking {
        assertEquals("", read(Bitmap.createBitmap(400, 400, Bitmap.Config.ARGB_8888)))
    }

    @Test
    fun dictionaryAndTokenizerWork() = runBlocking {
        val words = Vocabulary(context).analyze(listOf("お支払いは口座振替をご利用いただけます。"), emptySet())
        assertEquals("こうざふりかえ", words.first { it.form == "口座振替" }.reading)
    }

    @Test
    fun keystoreKeepsSecrets() {
        val secret = SshKeys.generate().privateKey
        val encrypted = KeystoreSecretBox().encrypt(secret)
        assertFalse("OPENSSH" in encrypted)
        assertArrayEquals(secret, KeystoreSecretBox().decrypt(encrypted))
    }

    /** Needs a server: -e sshPort 2222 -e sshUser me -e sshKey "base64 of an OpenSSH private key". */
    @Test
    fun sendsOverSsh() {
        val arguments = InstrumentationRegistry.getArguments()
        val port = arguments.getString("sshPort")
        assumeTrue("No server given", port != null)
        val target = SshTarget(arguments.getString("sshHost") ?: "10.0.2.2", port!!.toInt(), arguments.getString("sshUser")!!)
        val key = java.util.Base64.getDecoder().decode(arguments.getString("sshKey"))
        val sender = ClipboardSender()
        val first = sender.send("口座振替🦆", target, key, null)
        assertTrue("$first", first is SendResult.ConfirmHostKey)
        assertEquals(SendResult.Sent, sender.send("口座振替🦆", target, key, (first as SendResult.ConfirmHostKey).hostKey))
    }
}
