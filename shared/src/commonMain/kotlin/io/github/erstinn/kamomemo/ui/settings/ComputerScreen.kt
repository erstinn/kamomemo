package io.github.erstinn.kamomemo.ui.settings

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import io.github.erstinn.kamomemo.core.ssh.ClipboardScript
import io.github.erstinn.kamomemo.core.ssh.SshTarget
import io.github.erstinn.kamomemo.data.Computer
import io.github.erstinn.kamomemo.data.ComputerSystem
import io.github.erstinn.kamomemo.pc.PcClipboard
import io.github.erstinn.kamomemo.resources.Res
import io.github.erstinn.kamomemo.resources.ic_copy
import io.github.erstinn.kamomemo.resources.ic_share
import io.github.erstinn.kamomemo.ui.ButtonColor
import io.github.erstinn.kamomemo.ui.PondButton
import io.github.erstinn.kamomemo.ui.PondDialog
import io.github.erstinn.kamomemo.ui.PondSnackbar
import io.github.erstinn.kamomemo.ui.PondTopBar
import io.github.erstinn.kamomemo.ui.theme.Pond

class ComputerActions(
    val back: () -> Unit = {},
    val change: ((Computer) -> Computer) -> Unit = {},
    val remove: () -> Unit = {},
    val createKey: () -> Unit = {},
    val copy: (String) -> Unit = {},
    val share: (String) -> Unit = {},
    val sendTest: () -> Unit = {},
)

/** Everything about one computer, in the order in which it is set up. */
@Composable
fun ComputerScreen(computer: Computer, publicKey: String?, sending: Boolean, actions: ComputerActions, snackbars: SnackbarHostState) {
    var removing by remember { mutableStateOf(false) }
    Scaffold(
        topBar = { PondTopBar(computer.name.ifBlank { "Computer" }, actions.back) },
        snackbarHost = { SnackbarHost(snackbars) { PondSnackbar(it) } },
    ) { padding ->
        Column(
            Modifier.padding(padding).imePadding().verticalScroll(rememberScrollState()).padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            Panel {
                Heading("1. The computer")
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    ComputerSystem.entries.forEach { system ->
                        Choice(system.description, computer.system == system) { actions.change { it.withSystem(system) } }
                    }
                }
                Fields(computer, actions.change)
            }
            Panel {
                Heading("2. The phone's key")
                Setup(computer.system, publicKey, actions)
            }
            Panel {
                Heading("3. Try it")
                computer.hostKey?.let { key ->
                    Text("Trusted fingerprint of ${computer.target.host}:", style = MaterialTheme.typography.bodyMedium)
                    Code(key.fingerprint)
                }
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    PondButton(
                        if (sending) "Sending…" else "Send a test text",
                        actions.sendTest,
                        enabled = computer.target.isComplete && publicKey != null && !sending,
                        height = 48.dp,
                    )
                    if (computer.hostKey != null) {
                        PondButton("Forget fingerprint", { actions.change(Computer::unpin) }, color = ButtonColor.PLAIN, height = 48.dp)
                    }
                }
            }
            PondButton("Remove this computer", { removing = true }, color = ButtonColor.PLAIN, height = 48.dp)
            // Lets the last button scroll clear of a notice at the bottom.
            Spacer(Modifier.height(64.dp))
        }
    }
    if (removing) {
        PondDialog("Remove ${computer.name}?", "Remove", { removing = false; actions.remove() }, { removing = false }) {
            Text(
                "The app forgets it. The phone's key stays on the computer until you delete its line there.",
                style = MaterialTheme.typography.bodyMedium,
            )
        }
    }
}

@Composable
private fun Setup(system: ComputerSystem, publicKey: String?, actions: ComputerActions) {
    val body = MaterialTheme.typography.bodyMedium
    if (publicKey == null) {
        Text("One key for all your computers, used for this app only and kept encrypted on this phone.", style = body)
        PondButton("Create key", actions.createKey)
        return
    }
    when (system) {
        ComputerSystem.LINUX -> {}
        ComputerSystem.MAC -> Text("On the Mac, turn on Remote Login in System Settings, under General, Sharing.", style = body)
        ComputerSystem.WINDOWS -> Text("On the PC, open the Terminal with “Run as administrator”.", style = body)
    }
    Text(
        "Get the KamoMemo folder from github.com/erstinn/kamomemo. In that folder, run this. It installs the clipboard " +
            "script and asks before it allows the key:",
        style = body,
    )
    val command = PcClipboard.installCommand(system, publicKey)
    Code(command)
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        PondButton("Copy", { actions.copy(command) }, icon = Res.drawable.ic_copy, height = 48.dp)
        PondButton("Share", { actions.share(command) }, icon = Res.drawable.ic_share, color = ButtonColor.PLAIN, height = 48.dp)
    }
    // On Windows the line depends on the computer; the installer shows it there.
    if (system != ComputerSystem.WINDOWS) {
        val line = ClipboardScript.authorizedKeysLine(publicKey)
        Text("Or add this line to ~/.ssh/authorized_keys yourself. The key can then run that script and nothing else:", style = body)
        Code(line)
        PondButton("Copy line", { actions.copy(line) }, color = ButtonColor.PLAIN, height = 48.dp)
    }
}

@Composable
private fun Fields(computer: Computer, onChange: ((Computer) -> Computer) -> Unit) {
    // The fields keep what is typed; saving it must not move the cursor.
    var name by rememberSaveable(computer.system) { mutableStateOf(computer.name) }
    var host by rememberSaveable { mutableStateOf(computer.target.host) }
    var port by rememberSaveable { mutableStateOf(computer.target.port.toString()) }
    var user by rememberSaveable { mutableStateOf(computer.target.user) }
    fun save() {
        val number = port.toIntOrNull()?.takeIf { it in 1..65535 } ?: return
        val target = SshTarget(host.trim(), number, user.trim())
        onChange { it.copy(target = target) }
    }
    Field("Name on the button", name, { new -> name = new; onChange { it.copy(name = new.trim().ifEmpty { it.system.label }) } }, Modifier.fillMaxWidth(), KeyboardType.Text)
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
