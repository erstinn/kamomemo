package io.github.erstinn.kamomemo

import android.app.Application
import io.github.erstinn.kamomemo.core.ssh.JschClient
import io.github.erstinn.kamomemo.data.KeystoreSecretBox
import io.github.erstinn.kamomemo.data.ScanRepository
import io.github.erstinn.kamomemo.data.SettingsStore
import io.github.erstinn.kamomemo.data.Vocabulary
import io.github.erstinn.kamomemo.data.openDatabase
import io.github.erstinn.kamomemo.ocr.JapaneseTextReader
import io.github.erstinn.kamomemo.pc.PcClipboard

class KamoApp : Application() {
    val services by lazy {
        val settings = SettingsStore(this)
        Services(
            scans = ScanRepository(openDatabase(this)),
            settings = settings,
            vocabulary = Vocabulary(this),
            reader = JapaneseTextReader(this),
            pc = PcClipboard(settings, KeystoreSecretBox(), JschClient()),
            version = BuildConfig.VERSION_NAME,
        )
    }
}
