package io.github.erstinn.kamomemo

import android.app.Application
import android.content.Context
import io.github.erstinn.kamomemo.data.KamoDatabase
import io.github.erstinn.kamomemo.data.KeystoreSecretBox
import io.github.erstinn.kamomemo.data.ScanRepository
import io.github.erstinn.kamomemo.data.SettingsStore
import io.github.erstinn.kamomemo.data.Vocabulary
import io.github.erstinn.kamomemo.ocr.MlKitTextReader
import io.github.erstinn.kamomemo.ocr.TextReader
import io.github.erstinn.kamomemo.pc.PcClipboard

class KamoApp : Application() {
    val services by lazy { Services.create(this) }
}

/** Everything the screens need. Tests put their own versions in. */
class Services(
    val scans: ScanRepository,
    val settings: SettingsStore,
    val vocabulary: Vocabulary,
    val reader: TextReader,
    val pc: PcClipboard,
) {
    companion object {
        fun create(context: Context): Services {
            val settings = SettingsStore(context)
            return Services(
                scans = ScanRepository(KamoDatabase.open(context)),
                settings = settings,
                vocabulary = Vocabulary(context),
                reader = MlKitTextReader(),
                pc = PcClipboard(settings, KeystoreSecretBox()),
            )
        }
    }
}
