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

/** Software that only this kind of phone needs. The About screen names it. */
expect val platformLibraries: List<Library>

/** [files] are in composeResources/files/licenses. */
class Library(val name: String, val holder: String, vararg val files: String)
