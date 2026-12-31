package io.github.erstinn.kamomemo.core.ssh

import com.jcraft.jsch.JSch

/**
 * JSch's own Ed25519 and X25519 classes need Java 15, which Android does not have. These use
 * Bouncy Castle directly, so the unit tests run the same code as the phone.
 */
internal object JschSetup {
    private val ready by lazy {
        JSch.setConfig("ssh-ed25519", "com.jcraft.jsch.bc.SignatureEd25519")
        JSch.setConfig("keypairgen.eddsa", "com.jcraft.jsch.bc.KeyPairGenEdDSA")
        JSch.setConfig("xdh", "com.jcraft.jsch.bc.XDH")
    }

    fun apply() = ready
}
