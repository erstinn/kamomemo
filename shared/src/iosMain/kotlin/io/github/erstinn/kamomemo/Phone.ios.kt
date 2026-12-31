package io.github.erstinn.kamomemo

import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import io.github.erstinn.kamomemo.ocr.Picture
import io.github.erstinn.kamomemo.ocr.PictureSource
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException
import kotlinx.coroutines.suspendCancellableCoroutine
import platform.Foundation.NSDate
import platform.Foundation.NSDateFormatter
import platform.Foundation.NSDateFormatterMediumStyle
import platform.Foundation.NSDateFormatterShortStyle
import platform.Foundation.NSItemProvider
import platform.Foundation.dateWithTimeIntervalSince1970
import platform.PhotosUI.PHPickerConfiguration
import platform.PhotosUI.PHPickerFilter
import platform.PhotosUI.PHPickerResult
import platform.PhotosUI.PHPickerViewController
import platform.PhotosUI.PHPickerViewControllerDelegateProtocol
import platform.UIKit.UIActivityViewController
import platform.UIKit.UIApplication
import platform.UIKit.UIImage
import platform.UIKit.UIImagePickerController
import platform.UIKit.UIImagePickerControllerDelegateProtocol
import platform.UIKit.UIImagePickerControllerOriginalImage
import platform.UIKit.UIImagePickerControllerSourceType
import platform.UIKit.UINavigationControllerDelegateProtocol
import platform.UIKit.UIPasteboard
import platform.UIKit.UIViewController
import platform.UIKit.UIWindow
import platform.UIKit.UIWindowScene
import platform.UniformTypeIdentifiers.UTTypeImage
import platform.darwin.NSObject

/** The view controller on top, which is the one that can show another. */
private fun topViewController(): UIViewController? {
    val windows = UIApplication.sharedApplication.connectedScenes.filterIsInstance<UIWindowScene>()
        .flatMap { it.windows.filterIsInstance<UIWindow>() }
    var top = (windows.find { it.isKeyWindow() } ?: windows.firstOrNull())?.rootViewController
    while (true) top = top?.presentedViewController ?: return top
}

@Composable
actual fun rememberPicturePickers(onPicture: (PictureSource) -> Unit): PicturePickers {
    val current = rememberUpdatedState(onPicture)
    return remember {
        // UIKit does not keep its delegates alive, so this has to.
        val camera = CameraDelegate { current.value(it) }
        val library = LibraryDelegate { current.value(it) }
        PicturePickers(takePhoto = { openCamera(camera) }, choosePicture = { openLibrary(library) })
    }
}

private fun openCamera(delegate: CameraDelegate) {
    val source = UIImagePickerControllerSourceType.UIImagePickerControllerSourceTypeCamera
    // The simulator has no camera.
    if (!UIImagePickerController.isSourceTypeAvailable(source)) return
    val picker = UIImagePickerController()
    picker.sourceType = source
    picker.delegate = delegate
    topViewController()?.presentViewController(picker, animated = true, completion = null)
}

private class CameraDelegate(private val onPicture: (PictureSource) -> Unit) :
    NSObject(), UIImagePickerControllerDelegateProtocol, UINavigationControllerDelegateProtocol {

    override fun imagePickerController(picker: UIImagePickerController, didFinishPickingMediaWithInfo: Map<Any?, *>) {
        picker.dismissViewControllerAnimated(true, null)
        val photo = didFinishPickingMediaWithInfo[UIImagePickerControllerOriginalImage] as? UIImage ?: return
        onPicture(PictureSource { Picture.of(photo) })
    }

    override fun imagePickerControllerDidCancel(picker: UIImagePickerController) =
        picker.dismissViewControllerAnimated(true, null)
}

/** Runs outside the app, so it needs no permission to see the photos. */
private fun openLibrary(delegate: LibraryDelegate) {
    val configuration = PHPickerConfiguration()
    configuration.filter = PHPickerFilter.imagesFilter
    configuration.selectionLimit = 1
    val picker = PHPickerViewController(configuration)
    picker.delegate = delegate
    topViewController()?.presentViewController(picker, animated = true, completion = null)
}

private class LibraryDelegate(private val onPicture: (PictureSource) -> Unit) :
    NSObject(), PHPickerViewControllerDelegateProtocol {

    override fun picker(picker: PHPickerViewController, didFinishPicking: List<*>) {
        picker.dismissViewControllerAnimated(true, null)
        val chosen = (didFinishPicking.firstOrNull() as PHPickerResult?)?.itemProvider ?: return
        onPicture(PictureSource { chosen.load() })
    }

    private suspend fun NSItemProvider.load(): Picture {
        val data = suspendCancellableCoroutine { continuation ->
            loadDataRepresentationForTypeIdentifier(UTTypeImage.identifier) { data, error ->
                if (data != null) continuation.resume(data)
                else continuation.resumeWithException(Exception(error?.localizedDescription ?: "The picture is gone"))
            }
        }
        return Picture.of(data) ?: throw Exception("This is not a picture")
    }
}

@Composable
actual fun rememberTextActions(): TextActions = remember {
    TextActions(
        copy = { UIPasteboard.generalPasteboard.string = it },
        share = { text ->
            val sheet = UIActivityViewController(activityItems = listOf(text), applicationActivities = null)
            topViewController()?.presentViewController(sheet, animated = true, completion = null)
        },
    )
}

actual fun formatDate(millis: Long): String = NSDateFormatter().run {
    dateStyle = NSDateFormatterMediumStyle
    timeStyle = NSDateFormatterShortStyle
    stringFromDate(NSDate.dateWithTimeIntervalSince1970(millis / 1000.0))
}

actual object PlatformCredits {
    actual val recognition = Credit(
        "Text recognition is part of iOS and runs on this iPhone.",
        "Apple's Vision framework" to "https://developer.apple.com/documentation/vision",
    )
    actual val libraries = listOf(
        Library("SwiftNIO, SwiftNIO SSH, Swift Crypto and related packages", "Apple Inc. and the project authors, Apache License 2.0", "swift-notice.txt", "apache-2.0.txt"),
        Library("SQLite", "In the public domain"),
    )
}
