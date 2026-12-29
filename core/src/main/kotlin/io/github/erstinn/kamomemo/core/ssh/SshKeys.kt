package io.github.erstinn.kamomemo.core.ssh

import com.jcraft.jsch.JSch
import com.jcraft.jsch.KeyPair
import java.io.ByteArrayOutputStream

/** An Ed25519 key pair in OpenSSH format. The private part must be encrypted before it is stored. */
class SshKeyPair(val privateKey: ByteArray, val publicKey: String)

object SshKeys {
    const val COMMENT = "kamomemo-android"

    fun generate(): SshKeyPair {
        JschSetup.apply()
        val pair = KeyPair.genKeyPair(JSch(), KeyPair.ED25519)
        try {
            val privateKey = ByteArrayOutputStream().also { pair.writeOpenSSHv1PrivateKey(it, null) }.toByteArray()
            val publicKey = ByteArrayOutputStream().also { pair.writePublicKey(it, COMMENT) }.toString("UTF-8").trim()
            return SshKeyPair(privateKey, publicKey)
        } finally {
            pair.dispose()
        }
    }

    /**
     * The line for ~/.ssh/authorized_keys. It lets the key run the clipboard script and nothing
     * else: no shell, no forwarding, whatever command the client asks for.
     */
    fun authorizedKeysLine(publicKey: String) = "restrict,command=\"$CLIPBOARD_COMMAND\" $publicKey"
}

/** A constant on purpose: the copied text only ever travels over stdin. */
internal const val CLIPBOARD_COMMAND = "\$HOME/.local/bin/kamomemo-clip"
