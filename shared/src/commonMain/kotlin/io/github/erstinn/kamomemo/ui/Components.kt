package io.github.erstinn.kamomemo.ui

import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SnackbarData
import androidx.compose.material3.SnackbarDuration
import androidx.compose.material3.SnackbarVisuals
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import io.github.erstinn.kamomemo.resources.Res
import io.github.erstinn.kamomemo.resources.duck
import io.github.erstinn.kamomemo.resources.ic_back
import io.github.erstinn.kamomemo.resources.ic_close
import io.github.erstinn.kamomemo.resources.pond
import io.github.erstinn.kamomemo.ui.theme.Pond
import org.jetbrains.compose.resources.DrawableResource
import org.jetbrains.compose.resources.painterResource

/** A colour and the darker edge a button of that colour stands on. */
enum class ButtonColor(val face: Color, val edge: Color) {
    YELLOW(Pond.DucklingYellow, Pond.DucklingShade),
    APRICOT(Pond.ApricotBeak, Pond.ApricotShade),
    BLUE(Pond.PondBlue, Pond.PondShade),
    MINT(Pond.LilyMint, Pond.LilyShade),
    PLAIN(Color.White, Pond.VanillaShade),
}

/** A chunky button that sinks onto its edge when pressed. The [caption] is a small line above the text. */
@Composable
fun PondButton(
    text: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    icon: DrawableResource? = null,
    color: ButtonColor = ButtonColor.YELLOW,
    enabled: Boolean = true,
    height: Dp = 56.dp,
    caption: String? = null,
) {
    val interactions = remember { MutableInteractionSource() }
    val pressed by interactions.collectIsPressedAsState()
    val sink by animateDpAsState(if (pressed || !enabled) EDGE else 0.dp, tween(80), label = "sink")
    val face = if (enabled) color.face else Pond.VanillaShade.copy(alpha = 0.6f)
    val content = if (enabled) Pond.DeepTeal else Pond.SoftTeal.copy(alpha = 0.7f)
    Box(
        modifier
            .defaultMinSize(minHeight = height)
            .drawBehind {
                if (!enabled) return@drawBehind
                val radius = CornerRadius(CORNER.toPx())
                drawRoundRect(color.edge, cornerRadius = radius)
            }
            .clickable(interactions, indication = null, enabled = enabled, role = Role.Button, onClick = onClick),
        propagateMinConstraints = true,
    ) {
        Row(
            Modifier
                .padding(bottom = EDGE)
                .offset { IntOffset(0, sink.roundToPx()) }
                .background(face, RoundedCornerShape(CORNER))
                .padding(horizontal = 14.dp, vertical = 8.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.CenterHorizontally),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            if (icon != null) Icon(painterResource(icon), null, Modifier.size(22.dp), tint = content)
            if (text.isNotEmpty()) Column {
                if (caption != null) Text(caption, color = content, style = MaterialTheme.typography.labelSmall, maxLines = 1)
                Text(text, color = content, style = MaterialTheme.typography.labelLarge, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
        }
    }
}

private val EDGE = 4.dp
private val CORNER = 18.dp

@Composable
fun PondIconButton(icon: DrawableResource, description: String, onClick: () -> Unit, tint: Color = Pond.DeepTeal) {
    IconButton(onClick) { Icon(painterResource(icon), description, tint = tint) }
}

/** The duck on its pond, bobbing a little. It bobs faster while it is [busy] reading. */
@Composable
fun DuckPond(modifier: Modifier = Modifier, busy: Boolean = false) {
    val transition = rememberInfiniteTransition(label = "pond")
    val bob by transition.animateFloat(
        initialValue = -1f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(tween(if (busy) 450 else 1800), RepeatMode.Reverse),
        label = "bob",
    )
    Box(
        modifier
            .fillMaxWidth()
            .aspectRatio(379f / 244f)
            .clip(MaterialTheme.shapes.large),
    ) {
        Image(painterResource(Res.drawable.pond), null, Modifier.matchParentSize(), contentScale = ContentScale.FillBounds)
        Image(
            painterResource(Res.drawable.duck),
            null,
            Modifier
                .matchParentSize()
                .graphicsLayer {
                    translationY = bob * 2.dp.toPx()
                    rotationZ = bob * if (busy) 2f else 0.6f
                },
            contentScale = ContentScale.FillBounds,
        )
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun PondTopBar(title: String, onBack: (() -> Unit)?, actions: @Composable () -> Unit = {}) {
    TopAppBar(
        title = { Text(title, style = MaterialTheme.typography.titleLarge, maxLines = 1, overflow = TextOverflow.Ellipsis) },
        navigationIcon = { if (onBack != null) PondIconButton(Res.drawable.ic_back, "Back", onBack) },
        actions = { actions() },
        colors = TopAppBarDefaults.topAppBarColors(containerColor = Pond.Vanilla, scrolledContainerColor = Pond.Vanilla),
    )
}

/** A small rounded label, such as N3 or "noun". */
@Composable
fun Tag(text: String, color: Color = Pond.LilyMint, modifier: Modifier = Modifier) {
    Text(
        text,
        modifier.background(color, RoundedCornerShape(8.dp)).padding(horizontal = 7.dp, vertical = 1.dp),
        color = Pond.DeepTeal,
        style = MaterialTheme.typography.labelSmall,
    )
}

/** Mint when something worked, apricot when it did not. */
class PondSnackbarVisuals(
    override val message: String,
    override val actionLabel: String?,
    val success: Boolean,
) : SnackbarVisuals {
    override val duration = if (actionLabel == null && success) SnackbarDuration.Short else SnackbarDuration.Long
    override val withDismissAction = !success
}

@Composable
fun PondSnackbar(data: SnackbarData) {
    val success = (data.visuals as? PondSnackbarVisuals)?.success ?: true
    Surface(
        Modifier.fillMaxWidth().padding(12.dp),
        shape = MaterialTheme.shapes.medium,
        color = if (success) Pond.LilyMint else Pond.ApricotBeak,
        contentColor = Pond.DeepTeal,
        shadowElevation = 4.dp,
    ) {
        Row(Modifier.padding(start = 16.dp, end = 4.dp), verticalAlignment = Alignment.CenterVertically) {
            Text(data.visuals.message, Modifier.weight(1f).padding(vertical = 14.dp), style = MaterialTheme.typography.bodyMedium)
            data.visuals.actionLabel?.let { label ->
                TextButton(data::performAction) { Text(label, color = Pond.DeepTeal, style = MaterialTheme.typography.labelLarge) }
            }
            if (data.visuals.withDismissAction) PondIconButton(Res.drawable.ic_close, "Dismiss", data::dismiss)
        }
    }
}

/** A question with a clear yes and no. */
@Composable
fun PondDialog(title: String, confirm: String?, onConfirm: () -> Unit, onDismiss: () -> Unit, content: @Composable () -> Unit) {
    AlertDialog(
        onDismissRequest = onDismiss,
        confirmButton = { if (confirm != null) PondButton(confirm, onConfirm, height = 48.dp) },
        dismissButton = {
            TextButton(onDismiss) { Text("Cancel", color = Pond.DeepTeal, style = MaterialTheme.typography.labelLarge) }
        },
        title = { Text(title, style = MaterialTheme.typography.titleLarge) },
        text = { content() },
        containerColor = Pond.Vanilla,
        titleContentColor = Pond.DeepTeal,
        textContentColor = Pond.DeepTeal,
    )
}
