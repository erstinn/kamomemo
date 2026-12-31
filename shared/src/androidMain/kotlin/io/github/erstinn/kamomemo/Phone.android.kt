package io.github.erstinn.kamomemo

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts.PickVisualMedia
import androidx.activity.result.contract.ActivityResultContracts.TakePicture
import androidx.compose.runtime.Composable
import androidx.compose.ui.platform.LocalContext
import androidx.core.content.FileProvider
import io.github.erstinn.kamomemo.ocr.PictureSource
import io.github.erstinn.kamomemo.ocr.pictureSource
import java.io.File
import java.text.DateFormat
import java.util.Date

@Composable
actual fun rememberPicturePickers(onPicture: (PictureSource) -> Unit): PicturePickers {
    val context = LocalContext.current
    val camera = rememberLauncherForActivityResult(TakePicture()) { taken ->
        if (taken) onPicture(pictureSource(context.contentResolver, photoUri(context)) { photoFile(context).delete() })
    }
    val gallery = rememberLauncherForActivityResult(PickVisualMedia()) { uri: Uri? ->
        if (uri != null) onPicture(pictureSource(context.contentResolver, uri))
    }
    return PicturePickers(
        takePhoto = { camera.launch(photoUri(context)) },
        choosePicture = { gallery.launch(PickVisualMediaRequest(PickVisualMedia.ImageOnly)) },
    )
}

private fun photoFile(context: Context) = File(context.cacheDir, "camera/photo.jpg").apply { parentFile?.mkdirs() }

private fun photoUri(context: Context): Uri =
    FileProvider.getUriForFile(context, "${context.packageName}.files", photoFile(context))

@Composable
actual fun rememberTextActions(): TextActions {
    val context = LocalContext.current
    return TextActions(
        copy = { text ->
            context.getSystemService(ClipboardManager::class.java).setPrimaryClip(ClipData.newPlainText("KamoMemo", text))
        },
        share = { text ->
            val send = Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, text)
            context.startActivity(Intent.createChooser(send, null))
        },
    )
}

actual fun formatDate(millis: Long): String =
    DateFormat.getDateTimeInstance(DateFormat.MEDIUM, DateFormat.SHORT).format(Date(millis))

actual object PlatformCredits {
    actual val recognition = Credit(
        "Text recognition is by Google's ML Kit. Google states that ML Kit does not send your pictures or text to it, " +
            "but may send usage and performance figures about itself.",
        "ML Kit data disclosure" to "https://developers.google.com/ml-kit/android-data-disclosure",
    )
    actual val libraries = listOf(
        Library("JSch", "JCraft and Matthias Wiedemann, BSD-style licence", "jsch.txt"),
        Library("Bouncy Castle", "The Legion of the Bouncy Castle", "bouncycastle.txt"),
    )
}
