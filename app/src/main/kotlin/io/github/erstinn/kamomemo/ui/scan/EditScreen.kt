package io.github.erstinn.kamomemo.ui.scan

import android.graphics.Bitmap
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectTransformGestures
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.unit.dp
import io.github.erstinn.kamomemo.ui.PondButton
import io.github.erstinn.kamomemo.ui.PondTopBar
import io.github.erstinn.kamomemo.ui.theme.Pond

/** Correct the recognised text while looking at the picture. */
@Composable
fun EditScreen(text: String, image: Bitmap?, onDone: (String) -> Unit, onCancel: () -> Unit) {
    var draft by rememberSaveable { mutableStateOf(text) }
    Scaffold(
        topBar = {
            PondTopBar("Edit text", onCancel) {
                Box(Modifier.padding(end = 12.dp)) {
                    PondButton("Done", { onDone(draft) }, enabled = draft.isNotBlank(), height = 46.dp)
                }
            }
        },
    ) { padding ->
        Column(Modifier.padding(padding).imePadding().padding(horizontal = 16.dp).padding(bottom = 12.dp)) {
            if (image != null) ZoomablePicture(image, Modifier.weight(1f).fillMaxWidth())
            Text(
                "Pinch the picture to zoom. A new line starts a new sentence.",
                Modifier.padding(vertical = 8.dp),
                style = MaterialTheme.typography.bodySmall,
                color = Pond.SoftTeal,
            )
            OutlinedTextField(
                draft,
                { draft = it },
                Modifier.weight(1f).fillMaxWidth(),
                textStyle = MaterialTheme.typography.bodyLarge,
                shape = MaterialTheme.shapes.medium,
                colors = OutlinedTextFieldDefaults.colors(
                    focusedContainerColor = Color.White,
                    unfocusedContainerColor = Color.White,
                    focusedBorderColor = Pond.DeepTeal,
                    unfocusedBorderColor = Pond.VanillaShade,
                    cursorColor = Pond.ApricotShade,
                ),
            )
        }
    }
}

@Composable
private fun ZoomablePicture(image: Bitmap, modifier: Modifier) {
    var zoom by remember { mutableFloatStateOf(1f) }
    var offset by remember { mutableStateOf(Offset.Zero) }
    Box(
        modifier
            .clip(MaterialTheme.shapes.large)
            .background(Pond.PondBlue)
            .pointerInput(image) {
                detectTransformGestures { centroid, pan, change, _ ->
                    val next = (zoom * change).coerceIn(1f, 8f)
                    // Keep the point between the fingers where it is.
                    val fromCentre = centroid - Offset(size.width / 2f, size.height / 2f)
                    val moved = (offset - fromCentre) * (next / zoom) + fromCentre + pan
                    val limitX = size.width * (next - 1) / 2
                    val limitY = size.height * (next - 1) / 2
                    offset = Offset(moved.x.coerceIn(-limitX, limitX), moved.y.coerceIn(-limitY, limitY))
                    zoom = next
                }
            },
        contentAlignment = Alignment.Center,
    ) {
        Image(
            remember(image) { image.asImageBitmap() },
            "The scanned picture",
            Modifier.fillMaxSize().graphicsLayer {
                scaleX = zoom
                scaleY = zoom
                translationX = offset.x
                translationY = offset.y
            },
            contentScale = ContentScale.Fit,
        )
    }
}
