package io.github.erstinn.kamomemo

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.viewModels
import androidx.core.content.IntentCompat
import androidx.lifecycle.createSavedStateHandle
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import io.github.erstinn.kamomemo.ui.KamoNavigation
import io.github.erstinn.kamomemo.ui.scan.ScanViewModel
import io.github.erstinn.kamomemo.ui.theme.KamoTheme
import kotlinx.coroutines.flow.MutableStateFlow

class MainActivity : ComponentActivity() {
    private val services get() = (application as KamoApp).services
    private val scan: ScanViewModel by viewModels {
        viewModelFactory { initializer { ScanViewModel(services, createSavedStateHandle()) } }
    }

    /** Counts the pictures shared to the app, so that each one brings up the scan screen. */
    private val shares = MutableStateFlow(0)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        // After a rotation the same intent comes in again.
        if (savedInstanceState == null) readShared(intent)
        setContent {
            KamoTheme { KamoNavigation(services, scan, shares) }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        readShared(intent)
    }

    private fun readShared(intent: Intent) {
        val uri = sharedPicture(intent, packageName) ?: return
        scan.read(contentResolver, uri)
        shares.value++
    }

    companion object {
        /** Other apps may only hand over pictures of their own, not paths into this app's storage. */
        fun sharedPicture(intent: Intent, packageName: String): Uri? {
            if (intent.action != Intent.ACTION_SEND || intent.type?.startsWith("image/") != true) return null
            val uri = IntentCompat.getParcelableExtra(intent, Intent.EXTRA_STREAM, Uri::class.java) ?: return null
            return uri.takeIf { it.scheme == "content" && it.authority?.startsWith(packageName) != true }
        }
    }
}

fun Context.copyToClipboard(text: String) {
    getSystemService(ClipboardManager::class.java).setPrimaryClip(ClipData.newPlainText("KamoMemo", text))
}
