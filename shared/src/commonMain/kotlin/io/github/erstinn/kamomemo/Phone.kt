package io.github.erstinn.kamomemo

import androidx.compose.runtime.Composable
import io.github.erstinn.kamomemo.ocr.PictureSource

class PicturePickers(val takePhoto: () -> Unit, val choosePicture: () -> Unit)

/** The phone's camera and photo library. [onPicture] is only called when the user did take or choose one. */
@Composable
expect fun rememberPicturePickers(onPicture: (PictureSource) -> Unit): PicturePickers

/** The phone's clipboard and share sheet. */
class TextActions(val copy: (String) -> Unit, val share: (String) -> Unit)

@Composable
expect fun rememberTextActions(): TextActions

/** Date and time the way the phone is set to show them. */
expect fun formatDate(millis: Long): String

/** What the About screen has to say on this kind of phone only. */
expect object PlatformCredits {
    val recognition: Credit
    val libraries: List<Library>
}

class Credit(val text: String, vararg val links: Pair<String, String>)

/** [files] are in composeResources/files/licenses. */
class Library(val name: String, val holder: String, vararg val files: String)
