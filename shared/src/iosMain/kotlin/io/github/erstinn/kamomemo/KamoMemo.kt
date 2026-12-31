package io.github.erstinn.kamomemo

import androidx.compose.ui.window.ComposeUIViewController
import androidx.lifecycle.SavedStateHandle
import io.github.erstinn.kamomemo.data.IosStorage
import io.github.erstinn.kamomemo.data.KeychainSecretBox
import io.github.erstinn.kamomemo.data.ScanRepository
import io.github.erstinn.kamomemo.data.Vocabulary
import io.github.erstinn.kamomemo.ocr.JapaneseTextReader
import io.github.erstinn.kamomemo.ocr.Picture
import io.github.erstinn.kamomemo.ocr.PictureSource
import io.github.erstinn.kamomemo.ocr.SwiftNetworks
import io.github.erstinn.kamomemo.pc.IosSshClient
import io.github.erstinn.kamomemo.pc.PcClipboard
import io.github.erstinn.kamomemo.pc.SwiftSsh
import io.github.erstinn.kamomemo.ui.KamoNavigation
import io.github.erstinn.kamomemo.ui.scan.ScanViewModel
import io.github.erstinn.kamomemo.ui.theme.KamoTheme
import kotlinx.cinterop.ExperimentalForeignApi
import kotlinx.coroutines.flow.MutableStateFlow
import platform.Foundation.NSBundle
import platform.Foundation.NSData
import platform.Foundation.NSFileManager
import platform.Foundation.NSURL
import platform.Foundation.dataWithContentsOfURL
import platform.UIKit.UIViewController

/** The app as the Swift code sees it. Make one, and keep it. */
@OptIn(ExperimentalForeignApi::class)
class KamoMemo(ssh: SwiftSsh, networks: SwiftNetworks) {
    private val services = run {
        val storage = IosStorage()
        val settings = storage.openSettings()
        val data = checkNotNull(NSBundle.mainBundle.URLForResource("ios-data", withExtension = null)) { "The dictionary is missing" }
        Services(
            scans = ScanRepository(storage.openDatabase()),
            settings = settings,
            vocabulary = Vocabulary(data),
            reader = JapaneseTextReader(networks),
            pc = PcClipboard(settings, KeychainSecretBox(), IosSshClient(ssh)),
            version = NSBundle.mainBundle.objectForInfoDictionaryKey("CFBundleShortVersionString") as String,
        )
    }
    private val scan = ScanViewModel(services, SavedStateHandle())

    /** Counts the pictures shared to the app, so that each one brings up the scan screen. */
    private val shares = MutableStateFlow(0)

    fun viewController(): UIViewController = ComposeUIViewController {
        KamoTheme { KamoNavigation(services, scan, shares) }
    }

    /** A picture from another app. iOS puts a copy into this app's Inbox, which has to be cleaned up. */
    fun open(url: NSURL) {
        val delete: () -> Unit = {
            if (url.path?.contains("/Inbox/") == true) NSFileManager.defaultManager.removeItemAtURL(url, error = null)
        }
        scan.read(
            PictureSource(discard = delete) {
                val data = NSData.dataWithContentsOfURL(url) ?: throw Exception("The file is gone")
                Picture.of(data) ?: throw Exception("This is not a picture")
            },
        )
        shares.value++
    }
}
