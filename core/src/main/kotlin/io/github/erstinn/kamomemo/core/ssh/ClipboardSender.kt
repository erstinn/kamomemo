package io.github.erstinn.kamomemo.core.ssh

import com.jcraft.jsch.ChannelExec
import com.jcraft.jsch.HostKeyRepository
import com.jcraft.jsch.JSch
import com.jcraft.jsch.JSchException
import com.jcraft.jsch.Session
import com.jcraft.jsch.SocketFactory
import com.jcraft.jsch.UserInfo
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.IOException
import java.net.ConnectException
import java.net.InetSocketAddress
import java.net.NoRouteToHostException
import java.net.Socket
import java.net.SocketTimeoutException
import java.net.UnknownHostException
import java.util.Base64

/** Sends text to the PC's clipboard: ssh user@host kamomemo-clip, with the text on stdin. */
class ClipboardSender(
    private val connectTimeoutMillis: Int = 5_000,
    private val commandTimeoutMillis: Int = 8_000,
) {
    /**
     * Blocks, so call it off the main thread. [privateKey] is the unencrypted OpenSSH key.
     *
     * Without a [pinned] host key this only fetches the server's key; the text stays here until
     * the user has confirmed the fingerprint.
     */
    fun send(text: String, target: SshTarget, privateKey: ByteArray, pinned: HostKey?): SendResult {
        JschSetup.apply()
        val hostKeys = PinnedHostKey(pinned)
        var session: Session? = null
        try {
            val jsch = JSch()
            jsch.addIdentity("kamomemo", privateKey, null, null)
            jsch.hostKeyRepository = hostKeys
            session = jsch.getSession(target.user.trim(), target.host.trim(), target.port)
            session.setConfig("StrictHostKeyChecking", "yes")
            session.setConfig("PreferredAuthentications", "publickey")
            // A server has several host keys. Ask for the pinned one, or it could look changed.
            session.setConfig("server_host_key", hostKeyAlgorithms(pinned))
            session.setSocketFactory(TimedSocketFactory(connectTimeoutMillis))
            session.connect(connectTimeoutMillis)
            return run(session, text)
        } catch (e: JSchException) {
            val offered = hostKeys.offered
            return when {
                offered != null && pinned == null -> SendResult.ConfirmHostKey(offered)
                offered != null && offered != pinned -> SendResult.Failed(SshFailure.HOST_KEY_CHANGED, offered.fingerprint)
                else -> SendResult.Failed(reason(e), e.message)
            }
        } catch (e: IOException) {
            return SendResult.Failed(SshFailure.CONNECTION_LOST, e.message)
        } finally {
            session?.disconnect()
        }
    }

    private fun run(session: Session, text: String): SendResult {
        val channel = session.openChannel("exec") as ChannelExec
        val errors = ByteArrayOutputStream()
        channel.setCommand(CLIPBOARD_COMMAND)
        channel.setInputStream(ByteArrayInputStream(text.toByteArray(Charsets.UTF_8)))
        channel.setErrStream(errors)
        channel.connect(connectTimeoutMillis)

        val deadline = System.nanoTime() + commandTimeoutMillis * 1_000_000L
        while (!channel.isClosed) {
            if (System.nanoTime() > deadline) {
                return SendResult.Failed(SshFailure.CONNECTION_LOST, "No answer from the clipboard script")
            }
            Thread.sleep(20)
        }
        val detail = errors.toString("UTF-8").trim().take(300)
        return when (channel.exitStatus) {
            0 -> SendResult.Sent
            EXIT_NO_DESKTOP -> SendResult.Failed(SshFailure.NO_DESKTOP, detail)
            EXIT_NO_TOOL -> SendResult.Failed(SshFailure.NO_CLIPBOARD_TOOL, detail)
            126, 127 -> SendResult.Failed(SshFailure.SCRIPT_MISSING, detail)
            -1 -> SendResult.Failed(SshFailure.CONNECTION_LOST, detail)
            else -> SendResult.Failed(SshFailure.SCRIPT_FAILED, detail)
        }
    }

    private fun reason(e: JSchException): SshFailure {
        val causes = generateSequence<Throwable>(e) { it.cause }.toList()
        val message = e.message.orEmpty()
        return when {
            causes.any { it is UnknownHostException } -> SshFailure.UNKNOWN_HOST
            causes.any { it is SocketTimeoutException || it is NoRouteToHostException } -> SshFailure.UNREACHABLE
            causes.any { it is ConnectException } ->
                if (causes.any { "refused" in it.message.orEmpty() }) SshFailure.REFUSED else SshFailure.UNREACHABLE
            message.startsWith("Auth ") || message.startsWith("Too many authentication") -> SshFailure.KEY_REJECTED
            // The server no longer has a key of the pinned type.
            message.startsWith("Algorithm negotiation fail") && "server_host_key" in message -> SshFailure.HOST_KEY_CHANGED
            else -> SshFailure.CONNECTION_LOST
        }
    }

    private fun hostKeyAlgorithms(pinned: HostKey?) = when (pinned?.type) {
        null -> "ssh-ed25519,ecdsa-sha2-nistp256,ecdsa-sha2-nistp384,ecdsa-sha2-nistp521,$RSA"
        "ssh-rsa" -> RSA
        else -> pinned.type
    }

    /** Knows one key at most, and never learns another by itself. */
    private class PinnedHostKey(private val pinned: HostKey?) : HostKeyRepository {
        var offered: HostKey? = null
            private set

        override fun check(host: String, key: ByteArray): Int {
            val offered = HostKey(keyType(key), Base64.getEncoder().encodeToString(key))
            this.offered = offered
            return when (pinned) {
                null -> HostKeyRepository.NOT_INCLUDED
                offered -> HostKeyRepository.OK
                else -> HostKeyRepository.CHANGED
            }
        }

        /** An SSH key starts with the length and the name of its type. */
        private fun keyType(key: ByteArray): String {
            val length = key.take(4).fold(0) { sum, byte -> (sum shl 8) or (byte.toInt() and 0xFF) }
            return String(key, 4, length, Charsets.US_ASCII)
        }

        override fun add(hostkey: com.jcraft.jsch.HostKey, ui: UserInfo?) = Unit
        override fun remove(host: String?, type: String?) = Unit
        override fun remove(host: String?, type: String?, key: ByteArray?) = Unit
        override fun getKnownHostsRepositoryID() = "pinned"
        override fun getHostKey(): Array<com.jcraft.jsch.HostKey> = emptyArray()
        override fun getHostKey(host: String?, type: String?): Array<com.jcraft.jsch.HostKey> = emptyArray()
    }

    private class TimedSocketFactory(private val timeoutMillis: Int) : SocketFactory {
        override fun createSocket(host: String, port: Int): Socket {
            val address = InetSocketAddress(host, port)
            if (address.isUnresolved) throw UnknownHostException(host)
            return Socket().apply {
                try {
                    connect(address, timeoutMillis)
                } catch (e: IOException) {
                    close()
                    throw e
                }
            }
        }

        override fun getInputStream(socket: Socket) = socket.getInputStream()
        override fun getOutputStream(socket: Socket) = socket.getOutputStream()
    }

    private companion object {
        const val RSA = "rsa-sha2-512,rsa-sha2-256"

        // Exit codes of pc/kamomemo-clip.
        const val EXIT_NO_DESKTOP = 3
        const val EXIT_NO_TOOL = 4
    }
}
