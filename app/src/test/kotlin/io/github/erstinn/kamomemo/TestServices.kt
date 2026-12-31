package io.github.erstinn.kamomemo

import android.content.Context
import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import androidx.room.Room
import io.github.erstinn.kamomemo.core.ocr.Orientation
import io.github.erstinn.kamomemo.core.ocr.Page
import io.github.erstinn.kamomemo.core.ssh.HostKey
import io.github.erstinn.kamomemo.core.ssh.SendResult
import io.github.erstinn.kamomemo.core.ssh.SshClient
import io.github.erstinn.kamomemo.core.ssh.SshKeys
import io.github.erstinn.kamomemo.core.ssh.SshTarget
import io.github.erstinn.kamomemo.data.KamoDatabase
import io.github.erstinn.kamomemo.data.ScanRepository
import io.github.erstinn.kamomemo.data.SecretBox
import io.github.erstinn.kamomemo.data.SettingsStore
import io.github.erstinn.kamomemo.data.Vocabulary
import io.github.erstinn.kamomemo.ocr.Picture
import io.github.erstinn.kamomemo.ocr.TextReader
import io.github.erstinn.kamomemo.pc.PcClipboard
import java.io.File
import java.util.Base64

const val NOTICE = "来月から電気料金のお支払いは口座振替をご利用いただけます。お申し込みは窓口までお越しください。\n二十四時間以内に振り込めない場合は、手数料が発生します。"

/** The app's real parts, except for the text recognition, the Android Keystore and the network. */
class TestServices(context: Context) {
    var recognised = NOTICE
    val readAs = mutableListOf<Orientation>()
    /** What the reader does before it has the text. */
    var whileReading: suspend (onProgress: (Float) -> Unit) -> Unit = {}
    val sent = mutableListOf<Pair<String, HostKey?>>()
    val targets = mutableListOf<SshTarget>()
    var answer: (HostKey?) -> SendResult = { SendResult.Sent }

    private val database = Room.inMemoryDatabaseBuilder(context, KamoDatabase::class.java).build()
    val stored = PreferenceDataStoreFactory.create { File.createTempFile("settings", ".preferences_pb").also { it.delete() } }
    val settings = SettingsStore(stored)
    val scans = ScanRepository(database)
    val services = Services(
        scans = scans,
        settings = settings,
        vocabulary = Vocabulary(context),
        reader = FakeReader(),
        pc = PcClipboard(settings, PlainBox, FakeSsh()),
        version = "1.0",
    )

    /** Fills in the computer that is there from the start, and makes the phone's key. */
    suspend fun setUpArch() {
        settings.changeComputer(1) { it.copy(target = SshTarget("arch.local", 22, "me")) }
        services.pc.createKey()
    }

    private inner class FakeReader : TextReader {
        override suspend fun read(picture: Picture, orientation: Orientation, onProgress: (Float) -> Unit): Page {
            readAs += orientation
            whileReading(onProgress)
            return Page(recognised)
        }
    }

    private inner class FakeSsh : SshClient {
        override fun generateKey() = SshKeys.generate()

        override suspend fun send(text: String, target: SshTarget, privateKey: ByteArray, pinned: HostKey?): SendResult {
            sent += text to pinned
            targets += target
            return answer(pinned)
        }
    }

    private object PlainBox : SecretBox {
        override fun encrypt(plain: ByteArray): String = Base64.getEncoder().encodeToString(plain)
        override fun decrypt(encrypted: String): ByteArray = Base64.getDecoder().decode(encrypted)
    }
}
