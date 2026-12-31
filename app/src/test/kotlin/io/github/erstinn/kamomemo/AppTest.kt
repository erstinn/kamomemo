package io.github.erstinn.kamomemo

import android.content.ClipboardManager
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.net.Uri
import android.os.Looper
import android.view.inspector.WindowInspector
import androidx.activity.ComponentActivity
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isDialog
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.performTextReplacement
import androidx.lifecycle.SavedStateHandle
import androidx.test.ext.junit.runners.AndroidJUnit4
import io.github.erstinn.kamomemo.core.ssh.HostKey
import io.github.erstinn.kamomemo.core.ssh.SendResult
import io.github.erstinn.kamomemo.core.ssh.SshFailure
import io.github.erstinn.kamomemo.core.ssh.SshTarget
import io.github.erstinn.kamomemo.ocr.pictureSource
import io.github.erstinn.kamomemo.ui.KamoNavigation
import io.github.erstinn.kamomemo.ui.scan.ScanViewModel
import io.github.erstinn.kamomemo.ui.theme.KamoTheme
import java.io.File
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

/** Uses the app the way a person does. Also writes pictures of the screens to app/build/screenshots. */
@RunWith(AndroidJUnit4::class)
@Config(qualifiers = "w411dp-h891dp-420dpi")
class AppTest {
    @get:Rule
    val compose = createAndroidComposeRule<ComponentActivity>()

    private lateinit var test: TestServices
    private lateinit var viewModel: ScanViewModel

    @Before
    fun start() {
        test = TestServices(compose.activity.applicationContext)
        viewModel = ScanViewModel(test.services, SavedStateHandle())
        compose.setContent { KamoTheme { KamoNavigation(test.services, viewModel, MutableStateFlow(0)) } }
    }

    /** The test runs on the main thread, so the app's own work there only goes on when the looper is told to. */
    private fun waitUntil(condition: () -> Boolean) = compose.waitUntil(20_000) {
        shadowOf(Looper.getMainLooper()).idle()
        condition()
    }

    private fun waitFor(matcher: SemanticsMatcher) =
        waitUntil { compose.onAllNodes(matcher).fetchSemanticsNodes().isNotEmpty() }

    /** Instead of runBlocking, which would stop the app's work on the main thread that [work] may depend on. */
    private fun <T> await(work: suspend () -> T): T {
        val result = CoroutineScope(Dispatchers.IO).async { work() }
        waitUntil { result.isCompleted }
        return runBlocking { result.await() }
    }

    private fun waitForText(text: String) = waitFor(hasText(text, substring = true))

    private fun tap(text: String) = compose.onNodeWithText(text).performClick()

    private fun tapIcon(description: String) = compose.onNodeWithContentDescription(description).performClick()

    private fun clipboard() = compose.activity.getSystemService(ClipboardManager::class.java)
        .primaryClip?.getItemAt(0)?.text?.toString()

    private fun scan(text: String = NOTICE) {
        test.recognised = text
        viewModel.read(pictureSource(compose.activity.contentResolver, Uri.fromFile(page(text))))
        waitForText("Vocab")
        waitUntil { viewModel.state.value.words != null }
        compose.waitForIdle()
    }

    /** A stand-in for a photo of a printed page. */
    private fun page(text: String): File {
        val bitmap = Bitmap.createBitmap(1000, 700, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bitmap).apply { drawColor(Color.rgb(250, 248, 242)) }
        val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply { textSize = 44f }
        text.replace("\n", "").chunked(20).forEachIndexed { i, line -> canvas.drawText(line, 60f, 110f + i * 80, paint) }
        return File.createTempFile("page", ".png").apply { outputStream().use { bitmap.compress(Bitmap.CompressFormat.PNG, 100, it) } }
    }

    private fun screenshot(name: String) {
        compose.waitForIdle()
        val folder = File(System.getProperty("kamomemo.screenshots") ?: return).apply { mkdirs() }
        // A dialog is a window of its own, which captureToImage does not find here.
        val picture = if (compose.onAllNodes(isDialog()).fetchSemanticsNodes().isNotEmpty()) {
            val window = WindowInspector.getGlobalWindowViews().last()
            Bitmap.createBitmap(window.width, window.height, Bitmap.Config.ARGB_8888).also { window.draw(Canvas(it)) }
        } else {
            compose.onRoot().captureToImage().asAndroidBitmap()
        }
        File(folder, "$name.png").outputStream().use { picture.compress(Bitmap.CompressFormat.PNG, 100, it) }
    }

    @Test
    fun `vocab mode - select, read the meaning, copy`() {
        screenshot("1-home")
        scan()
        screenshot("2-vocab")
        compose.onNodeWithText("Copy").assertIsNotEnabled()
        compose.onNodeWithText("Copy to Arch").assertIsNotEnabled()

        tap("口座振替")
        waitForText("direct debit")
        screenshot("3-meaning")
        compose.onNodeWithText("Copy").assertIsEnabled()
        tap("Copy")
        assertEquals("口座振替", clipboard())
        waitForText("Copied")

        val copied = await { test.scans.search("").first().single().copied.single { it.form == "口座振替" } }
        assertEquals("来月から電気料金のお支払いは口座振替をご利用いただけます。", copied.sentence)

        compose.onAllNodesWithText("口座振替").onFirst().performClick()
        compose.waitForIdle()
        compose.onNodeWithText("Copy").assertIsNotEnabled()
    }

    @Test
    fun `a compound can be split and merged again`() {
        scan()
        tap("口座振替")
        waitForText("Split")
        tap("Split")
        waitFor(hasText("振替"))
        tap("振替")
        waitForText("Merge 口座振替")
        screenshot("4-split")
        tap("Merge 口座振替")
        waitFor(hasText("口座振替"))
        assertTrue(compose.onAllNodesWithText("振替").fetchSemanticsNodes().isEmpty())
    }

    @Test
    fun `I know this hides a word until it is undone`() {
        scan()
        tap("窓口")
        waitForText("I know this")
        tap("I know this")
        waitForText("窓口 is hidden from now on")
        waitUntil { compose.onAllNodesWithText("窓口").fetchSemanticsNodes().isEmpty() }
        waitForText("1 hidden")
        screenshot("5-known")
        tap("Undo")
        waitFor(hasText("窓口"))
    }

    @Test
    fun `sentence mode copies whole sentences`() {
        scan()
        tap("Sentence")
        val sentence = "お申し込みは窓口までお越しください。"
        waitForText(sentence)
        tap(sentence)
        screenshot("6-sentence")
        tap("Copy")
        assertEquals(sentence, clipboard())
    }

    @Test
    fun `editing the text runs everything again`() {
        scan("学校へ行つた。")
        tap("Edit")
        waitFor(hasSetTextAction())
        compose.onNode(hasSetTextAction()).performTextReplacement("学校へ行った。\n猫を飼う。")
        screenshot("7-edit")
        tap("Done")
        waitFor(hasText("飼う"))
        waitFor(hasText("行く"))
        tap("Sentence")
        waitFor(hasText("猫を飼う。"))
    }

    @Test
    fun `copy to Arch asks about a new PC before sending`() {
        val key = HostKey("ssh-ed25519", "AAAAC3NzaC1lZDI1NTE5AAAAIKamoTestKeyKamoTestKeyKamoTestKeyKamoTestKe")
        test.answer = { pinned -> if (pinned == null) SendResult.ConfirmHostKey(key) else SendResult.Sent }
        scan()
        tap("窓口")
        tap("Copy to Arch")
        waitForText("Tell KamoMemo about your PC first")

        await {
            test.settings.setTarget(SshTarget("arch.local", 22, "me"))
            test.services.pc.createKey()
        }
        tap("Copy to Arch")
        waitForText("Is this your PC?")
        screenshot("8-fingerprint")
        compose.onNodeWithText(key.fingerprint).assertExists()
        tap("It matches")
        waitForText("Copied to your PC")
        assertEquals(listOf("窓口" to null, "窓口" to key), test.sent)
        assertEquals(key, await { test.settings.settings.first().hostKey })
    }

    @Test
    fun `declining the fingerprint pins nothing`() {
        test.answer = { SendResult.ConfirmHostKey(HostKey("ssh-ed25519", "AAAA")) }
        await {
            test.settings.setTarget(SshTarget("arch.local", 22, "me"))
            test.services.pc.createKey()
        }
        scan()
        tap("窓口")
        tap("Copy to Arch")
        waitForText("Is this your PC?")
        tap("Cancel")
        waitForText("Nothing was sent")
        assertEquals(null, await { test.settings.settings.first().hostKey })
        assertEquals(1, test.sent.size)
    }

    @Test
    fun `an unreachable PC gives a clear error`() {
        test.answer = { SendResult.Failed(SshFailure.UNREACHABLE) }
        await {
            test.settings.setTarget(SshTarget("arch.local", 22, "me"))
            test.services.pc.createKey()
        }
        scan()
        tap("窓口")
        tap("Copy to Arch")
        waitForText("arch.local does not answer")
        screenshot("9-unreachable")
    }

    @Test
    fun `history finds, reopens and deletes scans`() {
        scan("猫を飼う。")
        tap("飼う")
        tap("Copy")
        waitForText("Copied")
        scan()
        tapIcon("History")
        waitForText("猫を飼う。")
        waitUntil { compose.onAllNodesWithTag("thumbnail", useUnmergedTree = true).fetchSemanticsNodes().size == 2 }
        screenshot("10-history")
        compose.onNode(hasSetTextAction()).performTextInput("かう")
        waitUntil { compose.onAllNodesWithText("口座振替", substring = true).fetchSemanticsNodes().isEmpty() }
        compose.onAllNodesWithText("猫を飼う。").onFirst().performClick()
        waitForText("Vocab")
        assertEquals("猫を飼う。", viewModel.state.value.text)

        tapIcon("History")
        waitForText("猫を飼う。")
        tapIcon("Delete all scans")
        waitForText("Delete every scan?")
        tap("Delete all")
        waitForText("Nothing here yet")
        tapIcon("Back")
        waitForText("Hello, little duck!")
    }

    @Test
    fun `settings filter the words and set up the PC`() {
        scan("学校で契約の口座振替を確認した。")
        tapIcon("Settings")
        waitForText("Show words from this JLPT level up")
        tap("N3")
        waitForText("Hidden: N5 and N4.")
        compose.onNode(hasText("Host or IP address")).performTextInput("192.168.1.20")
        compose.onNode(hasText("User name")).performTextInput("me")
        screenshot("11-settings")
        compose.onNodeWithText("Create key").performScrollTo().performClick()
        waitForText("restrict,command=")
        compose.onNodeWithText("Send a test text").performScrollTo()
        screenshot("12-settings-key")
        assertEquals(SshTarget("192.168.1.20", 22, "me"), await { test.settings.settings.first().target })
        compose.onNodeWithText("Send a test text").performClick()
        waitForText("Copied to your PC")
        waitUntil { compose.onAllNodesWithText("Copied to your PC").fetchSemanticsNodes().isEmpty() }

        compose.onNodeWithText("About KamoMemo").performScrollTo().performClick()
        waitForText("Electronic Dictionary Research and Development Group")
        waitForText("JMdict version of 20")
        screenshot("13-about")
        tapIcon("Back")
        tapIcon("Back")
        waitFor(hasText("契約"))
        assertTrue(compose.onAllNodesWithText("学校").fetchSemanticsNodes().isEmpty())
        waitForText("1 hidden")
    }

    @Test
    fun `a picture without text says so`() {
        test.recognised = ""
        viewModel.read(pictureSource(compose.activity.contentResolver, Uri.fromFile(page(""))))
        waitForText("No Japanese text found")
        waitForText("Hello, little duck!")
    }
}
