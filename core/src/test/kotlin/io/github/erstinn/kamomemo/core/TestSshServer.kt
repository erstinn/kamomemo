package io.github.erstinn.kamomemo.core

import io.github.erstinn.kamomemo.core.ssh.HostKey
import io.github.erstinn.kamomemo.core.ssh.SshTarget
import java.io.File
import java.net.InetAddress
import java.net.ServerSocket
import java.net.Socket
import java.nio.file.Files
import java.util.concurrent.TimeUnit

/**
 * A real OpenSSH server on a free local port. Its configuration, host keys and authorized_keys all
 * live in a temporary folder; nothing in /etc/ssh or ~/.ssh is read or changed.
 */
class TestSshServer(
    authorizedKeys: String,
    hostKeyTypes: List<String> = listOf("ed25519"),
    environment: Map<String, String> = emptyMap(),
) : AutoCloseable {
    val folder: File = Files.createTempDirectory("kamomemo-sshd").toFile()
    private val port = ServerSocket(0, 1, InetAddress.getLoopbackAddress()).use { it.localPort }
    private val process: Process

    val target = SshTarget("127.0.0.1", port, System.getProperty("user.name"))

    init {
        File(folder, "authorized_keys").writeText(authorizedKeys + "\n")
        for (type in hostKeyTypes) {
            run("ssh-keygen", "-q", "-t", type, "-N", "", "-f", File(folder, "host_$type").path)
        }
        val config = File(folder, "sshd_config")
        config.writeText(
            """
            ListenAddress 127.0.0.1
            Port $port
            AuthorizedKeysFile $folder/authorized_keys
            PidFile none
            PasswordAuthentication no
            KbdInteractiveAuthentication no
            PermitRootLogin prohibit-password
            StrictModes no
            UsePAM no
            """.trimIndent() + "\n" +
                hostKeyTypes.joinToString("") { "HostKey $folder/host_$it\n" } +
                environment.entries.joinToString("") { (name, value) -> "SetEnv $name=$value\n" },
        )
        // Debian builds of sshd want this folder when they run as root.
        if (System.getProperty("user.name") == "root") File("/run/sshd").mkdirs()
        process = ProcessBuilder(checkNotNull(sshd).path, "-D", "-e", "-f", config.path)
            .redirectErrorStream(true).redirectOutput(File(folder, "log")).start()
        waitForPort()
    }

    fun hostKey(type: String): HostKey {
        val fields = File(folder, "host_$type.pub").readText().split(' ')
        return HostKey(fields[0], fields[1].trim())
    }

    /** The fingerprint as OpenSSH prints it. */
    fun fingerprint(type: String) = run("ssh-keygen", "-lf", "$folder/host_$type.pub").split(' ')[1]

    private fun waitForPort() {
        repeat(100) {
            if (!process.isAlive) error("sshd did not start: " + File(folder, "log").readText())
            if (runCatching { Socket("127.0.0.1", port).close() }.isSuccess) return
            Thread.sleep(50)
        }
        error("sshd did not open its port")
    }

    override fun close() {
        process.destroy()
        process.waitFor(5, TimeUnit.SECONDS)
        folder.deleteRecursively()
    }

    companion object {
        /** Debian and Arch keep it in different places. sshd insists on an absolute path. */
        private val sshd = listOf("/usr/sbin/sshd", "/usr/bin/sshd").map(::File).firstOrNull { it.canExecute() }
        val available get() = sshd != null

        fun run(vararg command: String): String {
            val process = ProcessBuilder(*command).redirectErrorStream(true).start()
            val output = process.inputStream.bufferedReader().readText()
            check(process.waitFor() == 0) { output }
            return output
        }
    }
}
