package io.github.erstinn.kamomemo.ui.settings

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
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
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import io.github.erstinn.kamomemo.core.ssh.ClipboardScript
import io.github.erstinn.kamomemo.core.ssh.SshTarget
import io.github.erstinn.kamomemo.data.Settings
import io.github.erstinn.kamomemo.resources.Res
import io.github.erstinn.kamomemo.resources.ic_chevron
import io.github.erstinn.kamomemo.resources.ic_copy
import io.github.erstinn.kamomemo.resources.ic_share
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
    val openKnownWords: () -> Unit = {},
    val setTarget: (SshTarget) -> Unit = {},
    val createKey: () -> Unit = {},
    val copy: (String) -> Unit = {},
    val share: (String) -> Unit = {},
    val sendTest: () -> Unit = {},
    val forgetHostKey: () -> Unit = {},
    val openAbout: () -> Unit = {},
)

@Composable
fun SettingsScreen(settings: Settings, knownWords: Int, sending: Boolean, actions: SettingsActions, snackbars: SnackbarHostState) {
    Scaffold(
        topBar = { PondTopBar("Settings", actions.back) },
        snackbarHost = { SnackbarHost(snackbars) { PondSnackbar(it) } },
    ) { padding ->
        Column(
            Modifier.padding(padding).imePadding().verticalScroll(rememberScrollState()).padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            WordSettings(settings, knownWords, actions)
            PcSettings(settings, sending, actions)
            Panel {
                LinkRow("About KamoMemo", "Dictionaries, licences, privacy", actions.openAbout)
            }
            // Lets the last row scroll clear of a notice at the bottom.
            Spacer(Modifier.height(64.dp))
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun WordSettings(settings: Settings, knownWords: Int, actions: SettingsActions) = Panel {
    Heading("Words")
    Text("Show words from this JLPT level up", style = MaterialTheme.typography.bodyMedium)
    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        for (level in 5 downTo 1) {
            FilterChip(
                selected = settings.level == level,
                onClick = { actions.setLevel(level) },
                label = { Text(if (level == 5) "All" else "N$level", style = MaterialTheme.typography.labelLarge) },
                shape = MaterialTheme.shapes.small,
                colors = FilterChipDefaults.filterChipColors(
                    containerColor = Color.White,
                    selectedContainerColor = Pond.DucklingYellow,
                    selectedLabelColor = Pond.DeepTeal,
                ),
                border = null,
                modifier = Modifier.heightIn(min = 48.dp),
            )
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
private fun PcSettings(settings: Settings, sending: Boolean, actions: SettingsActions) {
    var replacing by remember { mutableStateOf(false) }
    Panel {
        Heading("Copy to Arch")
        Text("1. Your PC", style = MaterialTheme.typography.titleSmall)
        TargetFields(settings.target, actions.setTarget)

        Text("2. The phone's key", style = MaterialTheme.typography.titleSmall)
        val publicKey = settings.publicKey
        if (publicKey == null) {
            Text("Used for this app only, and kept encrypted on this phone.", style = MaterialTheme.typography.bodyMedium)
            PondButton("Create key", actions.createKey)
        } else {
            Text(
                "In the KamoMemo folder on the PC, run this with the key. It installs the clipboard script and asks before it allows the key:",
                style = MaterialTheme.typography.bodyMedium,
            )
            Code("pc/install.sh \"$publicKey\"")
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                PondButton("Copy", { actions.copy("pc/install.sh \"$publicKey\"") }, icon = Res.drawable.ic_copy, height = 48.dp)
                PondButton("Share", { actions.share("pc/install.sh \"$publicKey\"") }, icon = Res.drawable.ic_share, color = ButtonColor.PLAIN, height = 48.dp)
            }
            Text("Or add this line to ~/.ssh/authorized_keys yourself. The key can then run that script and nothing else:", style = MaterialTheme.typography.bodyMedium)
            Code(ClipboardScript.authorizedKeysLine(publicKey))
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                PondButton("Copy line", { actions.copy(ClipboardScript.authorizedKeysLine(publicKey)) }, color = ButtonColor.PLAIN, height = 48.dp)
                PondButton("New key", { replacing = true }, color = ButtonColor.PLAIN, height = 48.dp)
            }
        }

        Text("3. Try it", style = MaterialTheme.typography.titleSmall)
        settings.hostKey?.let { key ->
            Text("Trusted fingerprint of ${settings.target.host}:", style = MaterialTheme.typography.bodyMedium)
            Code(key.fingerprint)
        }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            PondButton(
                if (sending) "Sending…" else "Send a test text",
                actions.sendTest,
                enabled = settings.target.isComplete && publicKey != null && !sending,
                height = 48.dp,
            )
            if (settings.hostKey != null) {
                PondButton("Forget PC", actions.forgetHostKey, color = ButtonColor.PLAIN, height = 48.dp)
            }
        }
    }
    if (replacing) {
        PondDialog("Make a new key?", "Make a new key", { replacing = false; actions.createKey() }, { replacing = false }) {
            Text("The PC will refuse this phone until you add the new key there.", style = MaterialTheme.typography.bodyMedium)
        }
    }
}

@Composable
private fun TargetFields(target: SshTarget, onChange: (SshTarget) -> Unit) {
    // The fields keep what is typed; saving it must not move the cursor.
    var host by rememberSaveable { mutableStateOf(target.host) }
    var port by rememberSaveable { mutableStateOf(target.port.toString()) }
    var user by rememberSaveable { mutableStateOf(target.user) }
    fun save() {
        port.toIntOrNull()?.takeIf { it in 1..65535 }?.let { onChange(SshTarget(host, it, user)) }
    }
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        Field("Host or IP address", host, { host = it; save() }, Modifier.weight(1f), KeyboardType.Uri)
        Field("Port", port, { port = it.filter(Char::isDigit).take(5); save() }, Modifier.width(92.dp), KeyboardType.Number, port.toIntOrNull() !in 1..65535)
    }
    Field("User name", user, { user = it; save() }, Modifier.fillMaxWidth(), KeyboardType.Ascii)
}

@Composable
private fun Field(label: String, value: String, onChange: (String) -> Unit, modifier: Modifier, type: KeyboardType, error: Boolean = false) {
    OutlinedTextField(
        value,
        onChange,
        modifier,
        label = { Text(label) },
        singleLine = true,
        isError = error,
        keyboardOptions = KeyboardOptions(keyboardType = type, autoCorrectEnabled = false),
        textStyle = MaterialTheme.typography.bodyLarge,
        shape = MaterialTheme.shapes.small,
        colors = OutlinedTextFieldDefaults.colors(
            focusedContainerColor = Color.White,
            unfocusedContainerColor = Color.White,
            errorContainerColor = Color.White,
            focusedBorderColor = Pond.DeepTeal,
            unfocusedBorderColor = Pond.PondShade,
            focusedLabelColor = Pond.DeepTeal,
        ),
    )
}

@Composable
internal fun Panel(content: @Composable ColumnScope.() -> Unit) {
    Surface(Modifier.fillMaxWidth(), shape = MaterialTheme.shapes.large, color = Pond.PondBlue, contentColor = Pond.DeepTeal) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp), content = content)
    }
}

@Composable
internal fun Heading(text: String) = Text(text, style = MaterialTheme.typography.titleLarge)

@Composable
private fun Code(text: String) {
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
