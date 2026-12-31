package io.github.erstinn.kamomemo.pc

import io.github.erstinn.kamomemo.core.ssh.HostKey
import io.github.erstinn.kamomemo.core.ssh.SendResult
import io.github.erstinn.kamomemo.core.ssh.SshClient
import io.github.erstinn.kamomemo.core.ssh.SshKeyPair
import io.github.erstinn.kamomemo.core.ssh.SshTarget
import io.github.erstinn.kamomemo.core.vocab.toByteArray
import io.github.erstinn.kamomemo.ocr.toNSData
import kotlin.coroutines.resume
import kotlinx.coroutines.suspendCancellableCoroutine
import platform.Foundation.NSData

/** Written in Swift, because Apple's SSH library is: iosApp/KamoMemo/SshConnection.swift. */
interface SwiftSsh {
    /** 32 bytes. */
    fun createPrivateKey(): NSData

    /** As in an id_ed25519.pub file. */
    fun publicKey(privateKey: NSData): String

    /** Does what [SshClient.send] says and calls [done] once, on any thread. */
    fun send(text: String, target: SshTarget, privateKey: NSData, pinned: HostKey?, done: (SendResult) -> Unit)
}

class IosSshClient(private val swift: SwiftSsh) : SshClient {
    override fun generateKey(): SshKeyPair {
        val key = swift.createPrivateKey()
        return SshKeyPair(key.toByteArray(), swift.publicKey(key) + " kamomemo-iphone")
    }

    override suspend fun send(text: String, target: SshTarget, privateKey: ByteArray, pinned: HostKey?): SendResult =
        suspendCancellableCoroutine { continuation ->
            swift.send(text, target, privateKey.toNSData(), pinned) { continuation.resume(it) }
        }
}
