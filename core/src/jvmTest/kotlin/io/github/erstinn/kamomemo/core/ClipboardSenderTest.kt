package io.github.erstinn.kamomemo.core

import io.github.erstinn.kamomemo.core.ssh.ClipboardScript
import io.github.erstinn.kamomemo.core.ssh.ClipboardSender
import io.github.erstinn.kamomemo.core.ssh.HostKey
import io.github.erstinn.kamomemo.core.ssh.SendResult
import io.github.erstinn.kamomemo.core.ssh.SshFailure
import io.github.erstinn.kamomemo.core.ssh.SshKeys
import io.github.erstinn.kamomemo.core.ssh.SshTarget
import java.io.File
import java.net.InetAddress
import java.net.ServerSocket
import java.net.Socket
import java.util.concurrent.TimeUnit
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Before
import org.junit.Test

/** Talks to a real OpenSSH server. Skipped where OpenSSH is not installed. */
class ClipboardSenderTest {
    private val sender = ClipboardSender(connectTimeoutMillis = 2_000, commandTimeoutMillis = 2_000)
    private val key = SshKeys.generate()

    @Before
    fun needsOpenSsh() = assumeTrue(TestSshServer.available)

    /** Runs [script] in place of kamomemo-clip, which reads the text on stdin. */
    private fun <T> withServer(script: String, publicKey: String = key.publicKey, test: (TestSshServer) -> T): T =
        TestSshServer("restrict,command=\"$script\" $publicKey").use(test)

    @Test
    fun `text arrives on stdin, byte for byte`() {
        val out = File.createTempFile("received", null)
        val text = "口座振替の手続き\n「二行目」 \$(touch /tmp/pwned) `id` '\"; rm -rf ~ 𠮷🦆\n"
        withServer("cat > $out") { server ->
            assertEquals(SendResult.Sent, sender.send(text, server.target, key.privateKey, server.hostKey("ed25519")))
        }
        assertEquals(text, out.readText())
        out.delete()
    }

    @Test
    fun `text never appears in the command`() {
        val out = File.createTempFile("command", null)
        withServer("printf %s \\\"\$SSH_ORIGINAL_COMMAND\\\" > $out") { server ->
            sender.send("秘密の言葉", server.target, key.privateKey, server.hostKey("ed25519"))
        }
        assertEquals("\$HOME/.local/bin/kamomemo-clip", out.readText())
        out.delete()
    }

    @Test
    fun `large texts arrive whole`() {
        val out = File.createTempFile("large", null)
        val text = "漢字かな".repeat(60_000)
        withServer("cat > $out") { server ->
            assertEquals(SendResult.Sent, sender.send(text, server.target, key.privateKey, server.hostKey("ed25519")))
        }
        assertEquals(text, out.readText())
        out.delete()
    }

    @Test
    fun `first connection asks about the host key and sends nothing`() {
        val out = File(File.createTempFile("first", null).path + ".received")
        withServer("cat > $out") { server ->
            val result = sender.send("text", server.target, key.privateKey, pinned = null)
            val offered = (result as SendResult.ConfirmHostKey).hostKey
            assertEquals(server.hostKey("ed25519"), offered)
            assertEquals(server.fingerprint("ed25519"), offered.fingerprint)
            assertFalse(out.exists())
            assertEquals(SendResult.Sent, sender.send("text", server.target, key.privateKey, offered))
            assertTrue(out.exists())
        }
        out.delete()
    }

    @Test
    fun `any key type can be pinned`() {
        val types = listOf("rsa", "ecdsa", "ed25519")
        TestSshServer("restrict,command=\"cat >/dev/null\" ${key.publicKey}", hostKeyTypes = types).use { server ->
            for (type in types) {
                assertEquals(type, SendResult.Sent, sender.send("x", server.target, key.privateKey, server.hostKey(type)))
            }
        }
    }

    @Test
    fun `a changed host key is refused`() {
        val out = File(File.createTempFile("changed", null).path + ".received")
        withServer("cat > $out") { server ->
            val old = HostKey.parse(SshKeys.generate().publicKey.substringBeforeLast(' '))!!
            assertFailure(SshFailure.HOST_KEY_CHANGED, sender.send("text", server.target, key.privateKey, old))
        }
        assertFalse(out.exists())
    }

    @Test
    fun `a host key type the server no longer has counts as changed`() {
        val ecdsa = TestSshServer(key.publicKey, hostKeyTypes = listOf("ecdsa")).use { it.hostKey("ecdsa") }
        TestSshServer(key.publicKey).use { server ->
            assertFailure(SshFailure.HOST_KEY_CHANGED, sender.send("text", server.target, key.privateKey, ecdsa))
        }
    }

    @Test
    fun `an unknown key is rejected`() = withServer("true", publicKey = SshKeys.generate().publicKey) { server ->
        assertFailure(SshFailure.KEY_REJECTED, sender.send("text", server.target, key.privateKey, server.hostKey("ed25519")))
    }

    @Test
    fun `exit codes of the script become clear errors`() {
        val expected = mapOf(
            1 to SshFailure.SCRIPT_FAILED,
            3 to SshFailure.NO_DESKTOP,
            4 to SshFailure.NO_CLIPBOARD_TOOL,
            127 to SshFailure.SCRIPT_MISSING,
        )
        for ((code, reason) in expected) {
            withServer("cat >/dev/null; echo details >&2; exit $code") { server ->
                val result = sender.send("text", server.target, key.privateKey, server.hostKey("ed25519"))
                assertEquals(SendResult.Failed(reason, "details"), result)
            }
        }
    }

    @Test
    fun `a PC without the script is reported as such`() = TestSshServer(key.publicKey).use { server ->
        assumeTrue(!File(System.getProperty("user.home"), ".local/bin/kamomemo-clip").exists())
        assertFailure(SshFailure.SCRIPT_MISSING, sender.send("text", server.target, key.privateKey, server.hostKey("ed25519")))
    }

    @Test
    fun `a hanging script times out`() = withServer("sleep 30") { server ->
        val seconds = seconds {
            assertFailure(SshFailure.CONNECTION_LOST, sender.send("text", server.target, key.privateKey, server.hostKey("ed25519")))
        }
        assertTrue("took $seconds s", seconds < 6)
    }

    @Test
    fun `nothing listening on the port`() {
        val port = ServerSocket(0, 1, InetAddress.getLoopbackAddress()).use { it.localPort }
        assertFailure(SshFailure.REFUSED, sender.send("text", SshTarget("127.0.0.1", port, "me"), key.privateKey, null))
    }

    @Test
    fun `a host name that does not exist`() =
        assertFailure(SshFailure.UNKNOWN_HOST, sender.send("text", SshTarget("no-such-pc.invalid", 22, "me"), key.privateKey, null))

    @Test
    fun `a PC that is asleep gives up quickly`() {
        // Once its queue is full, Linux ignores new connections, just like a PC that is asleep.
        ServerSocket(0, 1, InetAddress.getLoopbackAddress()).use { asleep ->
            val queue = List(4) { Socket() }
            for (socket in queue) runCatching { socket.connect(asleep.localSocketAddress, 100) }
            val seconds = seconds {
                val result = sender.send("text", SshTarget("127.0.0.1", asleep.localPort, "me"), key.privateKey, null)
                assertFailure(SshFailure.UNREACHABLE, result)
            }
            queue.forEach { it.close() }
            assertTrue("took $seconds s", seconds < 5)
        }
    }

    @Test
    fun `a server that accepts but never speaks gives up quickly`() =
        ServerSocket(0, 1, InetAddress.getLoopbackAddress()).use { silent ->
            val seconds = seconds {
                val target = SshTarget("127.0.0.1", silent.localPort, "me")
                assertFailure(SshFailure.UNREACHABLE, sender.send("text", target, key.privateKey, null))
            }
            assertTrue("took $seconds s", seconds < 5)
        }

    @Test
    fun `the authorized_keys line allows the clipboard script and nothing else`() {
        val proof = File(File.createTempFile("proof", null).path + ".created")
        val privateKey = File.createTempFile("key", null).apply { writeBytes(key.privateKey) }
        TestSshServer.run("chmod", "600", privateKey.path)
        // The line the app shows, with the script swapped for one that is certainly there.
        val line = ClipboardScript.authorizedKeysLine(key.publicKey).replace("\$HOME/.local/bin/kamomemo-clip", "echo only this")
        TestSshServer(line).use { server ->
            val output = TestSshServer.run(
                "ssh", "-F", "none", "-i", privateKey.path, "-p", "${server.target.port}", "-o", "BatchMode=yes", "-o", "LogLevel=ERROR",
                "-o", "StrictHostKeyChecking=no", "-o", "UserKnownHostsFile=/dev/null", "${server.target.user}@127.0.0.1", "touch $proof",
            )
            assertEquals("only this", output.trim())
        }
        assertFalse(proof.exists())
        privateKey.delete()
    }

    /** Phone to clipboard, with the real script and a private X server. */
    @Test
    fun `end to end into an X11 clipboard`() {
        assumeTrue(listOf("/usr/bin/Xvfb", "/usr/bin/xclip").all { File(it).canExecute() })
        val number = 90 + (System.nanoTime() % 900).toInt()
        val server = ProcessBuilder("Xvfb", ":$number", "-screen", "0", "640x480x24", "-nolisten", "tcp")
            .redirectErrorStream(true).redirectOutput(ProcessBuilder.Redirect.DISCARD).start()
        try {
            repeat(100) { if (!File("/tmp/.X11-unix/X$number").exists()) Thread.sleep(50) }
            val script = System.getProperty("kamomemo.pcScript")
            val text = "口座振替\n「お申し込み」🦆"
            TestSshServer("restrict,command=\"$script\" ${key.publicKey}", environment = mapOf("DISPLAY" to ":$number")).use {
                assertEquals(SendResult.Sent, sender.send(text, it.target, key.privateKey, it.hostKey("ed25519")))
            }
            val clipboard = ProcessBuilder("xclip", "-display", ":$number", "-selection", "clipboard", "-o").start()
            assertEquals(text, clipboard.inputStream.bufferedReader().readText())
        } finally {
            server.destroy()
            server.waitFor(5, TimeUnit.SECONDS)
        }
    }

    private fun assertFailure(expected: SshFailure, result: SendResult) {
        assertTrue("$result", result is SendResult.Failed)
        assertEquals("$result", expected, (result as SendResult.Failed).reason)
    }

    private fun seconds(block: () -> Unit): Double {
        val start = System.nanoTime()
        block()
        return (System.nanoTime() - start) / 1e9
    }
}
