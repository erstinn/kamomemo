package io.github.erstinn.kamomemo.pc

import io.github.erstinn.kamomemo.core.ssh.HostKey
import io.github.erstinn.kamomemo.core.ssh.SendResult
import io.github.erstinn.kamomemo.core.ssh.SshClient
import io.github.erstinn.kamomemo.core.ssh.SshFailure
import io.github.erstinn.kamomemo.core.ssh.SshTarget
import io.github.erstinn.kamomemo.data.SecretBox
import io.github.erstinn.kamomemo.data.SettingsStore
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.IO
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withContext

sealed interface PcResult {
    data object Sent : PcResult
    data class ConfirmHostKey(val target: SshTarget, val hostKey: HostKey) : PcResult

    /** Host, user or key are still missing in the settings. */
    data object NotSetUp : PcResult
    data class Failed(val message: String) : PcResult
}

/** "Copy to Arch": the settings, the stored key and the SSH connection put together. */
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

    suspend fun send(text: String): PcResult = withContext(Dispatchers.IO) {
        val current = settings.settings.first()
        val encrypted = current.encryptedKey
        if (!current.target.isComplete || encrypted == null) return@withContext PcResult.NotSetUp
        val key = secrets.decrypt(encrypted)
            ?: return@withContext PcResult.Failed("The stored SSH key can no longer be read. Create a new one in Settings.")
        val result = ssh.send(text, current.target, key, current.hostKey)
        key.fill(0)
        when (result) {
            SendResult.Sent -> PcResult.Sent
            is SendResult.ConfirmHostKey -> PcResult.ConfirmHostKey(current.target, result.hostKey)
            is SendResult.Failed -> PcResult.Failed(explain(result, current.target))
        }
    }

    suspend fun trust(target: SshTarget, hostKey: HostKey) = settings.pin(target, hostKey)

    companion object {
        fun explain(failure: SendResult.Failed, target: SshTarget): String {
            val detail = failure.detail?.takeIf { it.isNotBlank() }
            return when (failure.reason) {
                SshFailure.UNKNOWN_HOST ->
                    "No computer named ${target.host} was found. Check the host in Settings, or use its IP address."
                SshFailure.UNREACHABLE ->
                    "${target.host} does not answer. Is it awake, and is the phone on the same network?"
                SshFailure.REFUSED ->
                    "${target.host} is on, but no SSH server answers on port ${target.port}. On the PC: sudo systemctl enable --now sshd"
                SshFailure.LOCAL_NETWORK_DENIED ->
                    "The iPhone does not let KamoMemo reach other computers. Allow it in the iPhone's Settings, under " +
                        "Privacy & Security, Local Network, and try again."
                SshFailure.HOST_KEY_CHANGED ->
                    "Not sent: ${target.host} identified itself with a different key than before. If you reinstalled it, " +
                        "forget the old key in Settings. If not, another computer may be posing as yours."
                SshFailure.KEY_REJECTED ->
                    "${target.host} did not accept the phone's key for user ${target.user}. Add the key from Settings to authorized_keys."
                SshFailure.CONNECTION_LOST -> "The connection to ${target.host} broke off." + detail?.let { " ($it)" }.orEmpty()
                SshFailure.SCRIPT_MISSING -> "kamomemo-clip is not installed on ${target.host}. Run pc/install.sh there."
                SshFailure.NO_DESKTOP -> "${target.user} is not logged in to a desktop on ${target.host}, so there is no clipboard."
                SshFailure.NO_CLIPBOARD_TOOL -> detail ?: "Install wl-clipboard (Wayland) or xclip (X11) on ${target.host}."
                SshFailure.SCRIPT_FAILED -> detail ?: "The clipboard script on ${target.host} failed."
            }
        }
    }
}
