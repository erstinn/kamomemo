package io.github.erstinn.kamomemo.core.ssh

/** An Ed25519 key pair. The private part must be encrypted before it is stored. */
class SshKeyPair(val privateKey: ByteArray, val publicKey: String)

/** The SSH connection itself, which every platform has a library of its own for. */
interface SshClient {
    fun generateKey(): SshKeyPair

    /**
     * Runs [ClipboardScript.COMMAND] on the PC with [text] on its stdin. Call it off the main thread.
     *
     * Without a [pinned] host key it only fetches the server's key; the text stays here until the
     * user has confirmed the fingerprint.
     */
    suspend fun send(text: String, target: SshTarget, privateKey: ByteArray, pinned: HostKey?): SendResult
}

/** The program on the PC: pc/kamomemo-clip. */
object ClipboardScript {
    /** A constant on purpose: the copied text only ever travels over stdin. */
    const val COMMAND = "\$HOME/.local/bin/kamomemo-clip"

    /**
     * The line for ~/.ssh/authorized_keys. It lets the key run the clipboard script and nothing
     * else: no shell, no forwarding, whatever command the client asks for.
     */
    fun authorizedKeysLine(publicKey: String) = "restrict,command=\"$COMMAND\" $publicKey"

    /** [exitStatus] is null when the connection ended without one. [errors] is what it wrote to stderr. */
    fun result(exitStatus: Int?, errors: String): SendResult {
        val detail = errors.trim().take(300)
        return when (exitStatus) {
            0 -> SendResult.Sent
            3 -> SendResult.Failed(SshFailure.NO_DESKTOP, detail)
            4 -> SendResult.Failed(SshFailure.NO_CLIPBOARD_TOOL, detail)
            126, 127 -> SendResult.Failed(SshFailure.SCRIPT_MISSING, detail)
            null -> SendResult.Failed(SshFailure.CONNECTION_LOST, detail)
            else -> SendResult.Failed(SshFailure.SCRIPT_FAILED, detail)
        }
    }
}
