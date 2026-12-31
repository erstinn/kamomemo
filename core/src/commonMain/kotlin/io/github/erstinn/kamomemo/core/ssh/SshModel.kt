package io.github.erstinn.kamomemo.core.ssh

import io.github.erstinn.kamomemo.core.sha256
import kotlin.io.encoding.Base64

data class SshTarget(val host: String, val port: Int, val user: String) {
    val isComplete get() = host.isNotBlank() && user.isNotBlank() && port in 1..65535
}

/** A server's public key, as pinned after the user confirmed its fingerprint. */
data class HostKey(val type: String, val base64: String) {
    /** The same text `ssh-keygen -l` prints. */
    val fingerprint: String
        get() {
            val digest = sha256(Base64.decode(base64))
            return "SHA256:" + Base64.encode(digest).trimEnd('=')
        }

    override fun toString() = "$type $base64"

    companion object {
        fun parse(text: String): HostKey? {
            val fields = text.split(' ')
            return if (fields.size == 2) HostKey(fields[0], fields[1]) else null
        }
    }
}

sealed interface SendResult {
    data object Sent : SendResult

    /** First connection. Nothing was sent; ask the user to compare the fingerprint. */
    data class ConfirmHostKey(val hostKey: HostKey) : SendResult

    data class Failed(val reason: SshFailure, val detail: String? = null) : SendResult
}

enum class SshFailure {
    UNKNOWN_HOST,
    UNREACHABLE,
    REFUSED,

    /** The iPhone asks the user before an app may reach other computers at home. */
    LOCAL_NETWORK_DENIED,
    HOST_KEY_CHANGED,
    KEY_REJECTED,
    CONNECTION_LOST,

    /** kamomemo-clip is not installed on the PC. */
    SCRIPT_MISSING,

    /** kamomemo-clip ran but found no graphical session. */
    NO_DESKTOP,

    /** Neither wl-copy nor xclip is installed, whichever is needed. */
    NO_CLIPBOARD_TOOL,

    /** kamomemo-clip failed in another way; see the detail. */
    SCRIPT_FAILED,
}
