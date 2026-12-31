package io.github.erstinn.kamomemo.data

/** Protects the private SSH key with a key that only this phone has. */
interface SecretBox {
    /** The text to store in the settings. */
    fun encrypt(plain: ByteArray): String

    /** Null when the text was not made on this phone, or can no longer be read. */
    fun decrypt(encrypted: String): ByteArray?
}
