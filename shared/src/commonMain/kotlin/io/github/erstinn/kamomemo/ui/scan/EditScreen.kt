package io.github.erstinn.kamomemo.ui.scan

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectTransformGestures
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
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
import androidx.compose.runtime.saveable.Saver
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import io.github.erstinn.kamomemo.core.correction.Correction
import io.github.erstinn.kamomemo.core.correction.asText
import io.github.erstinn.kamomemo.core.correction.correctionsIn
import io.github.erstinn.kamomemo.core.correction.movedWith
import io.github.erstinn.kamomemo.ui.PondButton
import io.github.erstinn.kamomemo.ui.PondTopBar
import io.github.erstinn.kamomemo.ui.theme.Pond
import kotlin.math.max
import kotlin.math.min

/** Correct the recognised text while looking at the picture. [found] are the characters that were probably misread. */
@Composable
fun EditScreen(
    text: String,
    found: List<Correction>,
    image: ImageBitmap?,
    onDone: (String, List<Correction>) -> Unit,
    onCancel: () -> Unit,
) {
    var draft by rememberSaveable { mutableStateOf(text) }
    var corrections by rememberSaveable(stateSaver = Saver({ it.asText() }, ::correctionsIn)) { mutableStateOf(found) }
    Scaffold(
        topBar = {
            PondTopBar("Edit text", onCancel) {
                Box(Modifier.padding(end = 12.dp)) {
                    PondButton("Done", { onDone(draft, corrections) }, enabled = draft.isNotBlank(), height = 46.dp)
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
            if (corrections.isNotEmpty()) Corrections(draft, corrections) { draft = it.toggledIn(draft) }
            OutlinedTextField(
                draft,
                {
                    corrections = corrections.movedWith(draft, it)
                    draft = it
                },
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

/** Each with the text around it: yellow when it was changed, white when it is as it was read. A tap swaps the two. */
@Composable
private fun Corrections(text: String, corrections: List<Correction>, onSwap: (Correction) -> Unit) {
    Row(
        Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(bottom = 8.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        for (correction in corrections) {
            val made = correction.isMadeIn(text)
            Tile(made, { onSwap(correction) }) {
                Column(Modifier.padding(horizontal = 14.dp, vertical = 8.dp)) {
                    Text(
                        if (made) "${correction.read} was read" else "or is it ${correction.other}?",
                        style = MaterialTheme.typography.labelSmall,
                        color = Pond.SoftTeal,
                    )
                    val line = text.lastIndexOf('\n', correction.at) + 1..<(text.indexOf('\n', correction.at).takeIf { it >= 0 } ?: text.length)
                    Text(
                        buildAnnotatedString {
                            append(text.substring(max(line.first, correction.at - 4), correction.at))
                            withStyle(SpanStyle(color = Pond.ApricotShade)) { append(text[correction.at]) }
                            append(text.substring(correction.at + 1, min(line.last + 1, correction.at + 5)))
                        },
                        style = MaterialTheme.typography.titleMedium,
                    )
                }
            }
        }
    }
}

@Composable
private fun ZoomablePicture(image: ImageBitmap, modifier: Modifier) {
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
            image,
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
