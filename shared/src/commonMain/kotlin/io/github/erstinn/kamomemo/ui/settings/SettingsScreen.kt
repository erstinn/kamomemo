package io.github.erstinn.kamomemo.ui.settings

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.dp
import io.github.erstinn.kamomemo.core.ocr.Orientation
import io.github.erstinn.kamomemo.data.ComputerSystem
import io.github.erstinn.kamomemo.data.Settings
import io.github.erstinn.kamomemo.resources.Res
import io.github.erstinn.kamomemo.resources.ic_chevron
import io.github.erstinn.kamomemo.ui.ButtonColor
import io.github.erstinn.kamomemo.ui.PondButton
import io.github.erstinn.kamomemo.ui.PondDialog
import io.github.erstinn.kamomemo.ui.PondSnackbar
import io.github.erstinn.kamomemo.ui.PondTopBar
import io.github.erstinn.kamomemo.ui.theme.Pond
import org.jetbrains.compose.resources.painterResource

class SettingsActions(
    val back: () -> Unit = {},
    val setLevel: (Int) -> Unit = {},
    val setShowUnlisted: (Boolean) -> Unit = {},
    val setOrientation: (Orientation) -> Unit = {},
    val openKnownWords: () -> Unit = {},
    val openComputer: (Int) -> Unit = {},
    val addComputer: (ComputerSystem) -> Unit = {},
    val createKey: () -> Unit = {},
    val openAbout: () -> Unit = {},
)

@Composable
fun SettingsScreen(settings: Settings, knownWords: Int, actions: SettingsActions, snackbars: SnackbarHostState) {
    Scaffold(
        topBar = { PondTopBar("Settings", actions.back) },
        snackbarHost = { SnackbarHost(snackbars) { PondSnackbar(it) } },
    ) { padding ->
        Column(
            Modifier.padding(padding).imePadding().verticalScroll(rememberScrollState()).padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            WordSettings(settings, knownWords, actions)
            PictureSettings(settings.orientation, actions)
            Computers(settings, actions)
            Panel {
                LinkRow("About KamoMemo", "Dictionaries, licences, privacy", actions.openAbout)
            }
            // Lets the last row scroll clear of a notice at the bottom.
            Spacer(Modifier.height(64.dp))
        }
    }
}

@Composable
private fun WordSettings(settings: Settings, knownWords: Int, actions: SettingsActions) = Panel {
    Heading("Words")
    Text("Show words from this JLPT level up", style = MaterialTheme.typography.bodyMedium)
    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        for (level in 5 downTo 1) {
            Choice(if (level == 5) "All" else "N$level", settings.level == level) { actions.setLevel(level) }
        }
    }
    Text(
        if (settings.level == 5) "No level is hidden." else "Hidden: " + (5 downTo settings.level + 1).joinToString(" and ") { "N$it" } + ".",
        style = MaterialTheme.typography.bodySmall,
        color = Pond.SoftTeal,
    )
    Row(
        Modifier.fillMaxWidth().heightIn(min = 48.dp)
            .toggleable(settings.showUnlisted, role = Role.Switch, onValueChange = actions.setShowUnlisted),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text("Show words that are on no JLPT list", Modifier.weight(1f), style = MaterialTheme.typography.bodyMedium)
        Switch(
            settings.showUnlisted,
            null,
            colors = SwitchDefaults.colors(
                checkedThumbColor = Pond.DeepTeal,
                checkedTrackColor = Pond.DucklingYellow,
                uncheckedThumbColor = Pond.SoftTeal,
                uncheckedTrackColor = Color.White,
            ),
        )
    }
    LinkRow("Words I know", if (knownWords == 1) "1 word is hidden" else "$knownWords words are hidden", actions.openKnownWords)
}

@Composable
private fun PictureSettings(orientation: Orientation, actions: SettingsActions) = Panel {
    Heading("Text in pictures")
    Text("Which way it runs", style = MaterialTheme.typography.bodyMedium)
    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        Choice("Auto", orientation == Orientation.AUTO) { actions.setOrientation(Orientation.AUTO) }
        Choice("Horizontal", orientation == Orientation.HORIZONTAL) { actions.setOrientation(Orientation.HORIZONTAL) }
        Choice("Vertical", orientation == Orientation.VERTICAL) { actions.setOrientation(Orientation.VERTICAL) }
    }
    Text(
        when (orientation) {
            Orientation.AUTO -> "KamoMemo looks at each picture and also reads pages that have both."
            Orientation.HORIZONTAL -> "Where a picture leaves doubt, it is read in rows, from left to right."
            Orientation.VERTICAL -> "Where a picture leaves doubt, it is read in columns, from right to left."
        },
        style = MaterialTheme.typography.bodySmall,
        color = Pond.SoftTeal,
    )
}

@Composable
private fun Computers(settings: Settings, actions: SettingsActions) {
    var replacing by remember { mutableStateOf(false) }
    var adding by remember { mutableStateOf(false) }
    Panel {
        Heading("Computers")
        Text("Send words and sentences to their clipboard, over your own network.", style = MaterialTheme.typography.bodyMedium)
        settings.computers.forEach { computer ->
            val target = computer.target
            val state = when {
                !target.isComplete || settings.publicKey == null -> "Not set up yet"
                computer.hostKey == null -> "${target.user}@${target.host}, not tried yet"
                else -> "${target.user}@${target.host}"
            }
            LinkRow(computer.name, state) { actions.openComputer(computer.id) }
        }
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            PondButton("Add a computer", { adding = true }, height = 48.dp)
            if (settings.publicKey != null) PondButton("New key", { replacing = true }, color = ButtonColor.PLAIN, height = 48.dp)
        }
    }
    if (adding) {
        PondDialog("What does it run?", null, {}, { adding = false }) {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                ComputerSystem.entries.forEach { system ->
                    PondButton(system.description, { adding = false; actions.addComputer(system) }, Modifier.fillMaxWidth())
                }
            }
        }
    }
    if (replacing) {
        PondDialog("Make a new key?", "Make a new key", { replacing = false; actions.createKey() }, { replacing = false }) {
            Text(
                "Your computers will refuse this phone until you add the new key on each of them.",
                style = MaterialTheme.typography.bodyMedium,
            )
        }
    }
}

@Composable
internal fun Panel(content: @Composable ColumnScope.() -> Unit) {
    Surface(Modifier.fillMaxWidth(), shape = MaterialTheme.shapes.large, color = Pond.PondBlue, contentColor = Pond.DeepTeal) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp), content = content)
    }
}

@Composable
internal fun Choice(label: String, selected: Boolean, onClick: () -> Unit) = FilterChip(
    selected = selected,
    onClick = onClick,
    label = { Text(label, style = MaterialTheme.typography.labelLarge) },
    shape = MaterialTheme.shapes.small,
    colors = FilterChipDefaults.filterChipColors(
        containerColor = Color.White,
        selectedContainerColor = Pond.DucklingYellow,
        selectedLabelColor = Pond.DeepTeal,
    ),
    border = null,
    modifier = Modifier.heightIn(min = 48.dp),
)

/** How the app names a system where all three are listed. */
internal val ComputerSystem.description
    get() = when (this) {
        ComputerSystem.LINUX -> "Arch / Linux"
        ComputerSystem.MAC -> "Mac"
        ComputerSystem.WINDOWS -> "Windows"
    }

@Composable
internal fun Heading(text: String) = Text(text, style = MaterialTheme.typography.titleLarge)

@Composable
internal fun Code(text: String) {
    Surface(Modifier.fillMaxWidth(), shape = MaterialTheme.shapes.small, color = Color.White, contentColor = Pond.DeepTeal) {
        Text(text, Modifier.padding(10.dp), style = MaterialTheme.typography.bodySmall.copy(fontFamily = FontFamily.Monospace))
    }
}

@Composable
internal fun LinkRow(title: String, subtitle: String, onClick: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().heightIn(min = 48.dp).clickable(role = Role.Button, onClick = onClick),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.titleMedium)
            Text(subtitle, style = MaterialTheme.typography.bodySmall, color = Pond.SoftTeal)
        }
        Icon(painterResource(Res.drawable.ic_chevron), null, tint = Pond.DeepTeal)
    }
}
