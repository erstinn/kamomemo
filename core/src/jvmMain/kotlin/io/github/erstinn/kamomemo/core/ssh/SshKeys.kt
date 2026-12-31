package io.github.erstinn.kamomemo.core.ssh

import com.jcraft.jsch.JSch
import com.jcraft.jsch.KeyPair
import java.io.ByteArrayOutputStream

object SshKeys {
    private const val COMMENT = "kamomemo-android"

    /** The private key is in OpenSSH format. */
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
}
