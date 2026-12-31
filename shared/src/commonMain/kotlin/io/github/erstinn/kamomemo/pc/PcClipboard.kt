package io.github.erstinn.kamomemo.pc

import io.github.erstinn.kamomemo.core.ssh.HostKey
import io.github.erstinn.kamomemo.core.ssh.SendResult
import io.github.erstinn.kamomemo.core.ssh.SshClient
import io.github.erstinn.kamomemo.core.ssh.SshFailure
import io.github.erstinn.kamomemo.data.Computer
import io.github.erstinn.kamomemo.data.ComputerSystem
import io.github.erstinn.kamomemo.data.SecretBox
import io.github.erstinn.kamomemo.data.SettingsStore
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.IO
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withContext

sealed interface PcResult {
    data class Sent(val computer: Computer) : PcResult
    data class ConfirmHostKey(val computer: Computer, val hostKey: HostKey) : PcResult

    /** Host, user or key are still missing. [computer] is null when there is none at all. */
    data class NotSetUp(val computer: Computer?) : PcResult
    data class Failed(val computer: Computer, val message: String) : PcResult
}

/** "Copy to" a computer: the settings, the stored key and the SSH connection put together. */
class PcClipboard(
    private val settings: SettingsStore,
    private val secrets: SecretBox,
    private val ssh: SshClient,
) {
    suspend fun createKey() = withContext(Dispatchers.Default) {
        val pair = ssh.generateKey()
        val encrypted = secrets.encrypt(pair.privateKey)
        pair.privateKey.fill(0)
        settings.setKey(pair.publicKey, encrypted)
    }

    /** Sends to the computer with this [id]. */
    suspend fun send(text: String, id: Int?): PcResult = withContext(Dispatchers.IO) {
        val current = settings.settings.first()
        val computer = current.computers.find { it.id == id }
        val encrypted = current.encryptedKey
        if (computer?.target?.isComplete != true || encrypted == null) return@withContext PcResult.NotSetUp(computer)
        val key = secrets.decrypt(encrypted)
            ?: return@withContext PcResult.Failed(computer, "The stored SSH key can no longer be read. Create a new one in Settings.")
        val result = ssh.send(text, computer.target, key, computer.hostKey)
        key.fill(0)
        when (result) {
            SendResult.Sent -> PcResult.Sent(computer)
            is SendResult.ConfirmHostKey -> PcResult.ConfirmHostKey(computer, result.hostKey)
            is SendResult.Failed -> PcResult.Failed(computer, explain(result, computer))
        }
    }

    suspend fun trust(computer: Computer, hostKey: HostKey) =
        settings.changeComputer(computer.id) { it.pin(computer.target, hostKey) }

    companion object {
        /** What to run in the KamoMemo folder on the computer. */
        fun installCommand(system: ComputerSystem, publicKey: String) = when (system) {
            ComputerSystem.LINUX, ComputerSystem.MAC -> "pc/install.sh \"$publicKey\""
            ComputerSystem.WINDOWS -> "powershell -ExecutionPolicy Bypass -File pc\\windows\\install.ps1 \"$publicKey\""
        }

        private fun explain(failure: SendResult.Failed, computer: Computer): String {
            val (host, port, user) = computer.target
            val detail = failure.detail?.takeIf { it.isNotBlank() }
            return when (failure.reason) {
                SshFailure.UNKNOWN_HOST -> "No computer named $host was found. Check the host in Settings, or use its IP address."
                SshFailure.UNREACHABLE -> "$host does not answer. Is it awake, and is the phone on the same network?" +
                    if (computer.system == ComputerSystem.WINDOWS) " Windows also has to count that network as “Private”." else ""
                SshFailure.REFUSED -> "$host is on, but no SSH server answers on port $port. " + when (computer.system) {
                    ComputerSystem.LINUX -> "On the PC: sudo systemctl enable --now sshd"
                    ComputerSystem.MAC -> "Turn on Remote Login in the Mac's System Settings, under General, Sharing."
                    ComputerSystem.WINDOWS -> "In a Terminal run as administrator: Start-Service sshd"
                }
                SshFailure.LOCAL_NETWORK_DENIED ->
                    "The iPhone does not let KamoMemo reach other computers. Allow it in the iPhone's Settings, under " +
                        "Privacy & Security, Local Network, and try again."
                SshFailure.HOST_KEY_CHANGED ->
                    "Not sent: $host identified itself with a different key than before. If you reinstalled it, " +
                        "forget the old key in Settings. If not, another computer may be posing as yours."
                SshFailure.KEY_REJECTED -> "$host did not accept the phone's key for user $user. Add the key there, as shown in Settings."
                SshFailure.CONNECTION_LOST -> "The connection to $host broke off." + detail?.let { " ($it)" }.orEmpty()
                SshFailure.SCRIPT_MISSING -> "kamomemo-clip is not installed on $host. Run the command from Settings there."
                SshFailure.NO_DESKTOP -> "$user is not logged in to a desktop on $host, so there is no clipboard."
                SshFailure.NO_CLIPBOARD_TOOL -> detail ?: "Install wl-clipboard (Wayland) or xclip (X11) on $host."
                SshFailure.SCRIPT_FAILED -> detail ?: "The clipboard script on $host failed."
            }
        }
    }
}
