package io.github.erstinn.kamomemo.data

import io.github.erstinn.kamomemo.core.ssh.HostKey
import io.github.erstinn.kamomemo.core.ssh.SshTarget

/** [label] is also what a new computer is called until the user renames it. */
enum class ComputerSystem(val label: String) {
    LINUX("Arch"),
    MAC("MacBook"),
    WINDOWS("Windows"),
}

/** A computer whose clipboard text can be sent to. */
data class Computer(
    val id: Int,
    val system: ComputerSystem,
    val name: String = system.label,
    val target: SshTarget = SshTarget("", 22, ""),
    /** The confirmed host key and the address it was confirmed for. */
    private val pinned: Pair<String, HostKey>? = null,
) {
    /** Null until the user has confirmed the fingerprint of the current host and port. */
    val hostKey: HostKey? get() = pinned?.takeIf { it.first == target.address }?.second

    /** Pins [key] for [target] only: another host or port has to be confirmed again. */
    fun pin(target: SshTarget, key: HostKey) = copy(pinned = target.address to key)

    fun unpin() = copy(pinned = null)

    /** The name follows the system until the user has chosen one. */
    fun withSystem(new: ComputerSystem) = copy(system = new, name = if (name.isBlank() || name == system.label) new.label else name)

    /** One line of text, for the settings file. */
    internal fun encode() = listOf(
        id, system.name, name, target.host, target.port, target.user, pinned?.first.orEmpty(), pinned?.second ?: "",
    ).joinToString("\t") { field -> field.toString().filterNot(Char::isISOControl).trim() }

    internal companion object {
        fun decode(line: String): Computer? {
            val fields = line.split('\t')
            if (fields.size != 8) return null
            return Computer(
                id = fields[0].toIntOrNull() ?: return null,
                system = ComputerSystem.entries.find { it.name == fields[1] } ?: return null,
                name = fields[2],
                target = SshTarget(fields[3], fields[4].toIntOrNull() ?: 22, fields[5]),
                pinned = HostKey.parse(fields[7])?.let { fields[6] to it },
            )
        }

        private val SshTarget.address get() = "$host:$port"
    }
}
