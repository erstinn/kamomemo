package io.github.erstinn.kamomemo.core.ssh

class JschClient : SshClient {
    override fun generateKey() = SshKeys.generate()

    override suspend fun send(text: String, target: SshTarget, privateKey: ByteArray, pinned: HostKey?) =
        ClipboardSender().send(text, target, privateKey, pinned)
}
