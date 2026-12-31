package io.github.erstinn.kamomemo.data

import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.MutablePreferences
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import io.github.erstinn.kamomemo.core.ocr.Orientation
import io.github.erstinn.kamomemo.core.ssh.HostKey
import io.github.erstinn.kamomemo.core.ssh.SshTarget
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map

data class Settings(
    /** Hide words easier than this JLPT level. 5 hides nothing. */
    val level: Int = 5,
    val showUnlisted: Boolean = true,
    /** Which way the text in pictures runs, for when the app gets it wrong by itself. */
    val orientation: Orientation = Orientation.AUTO,
    val computers: List<Computer> = emptyList(),
    /** The computer that text goes to unless the user picks another. Null when there are none. */
    val computer: Computer? = null,
    /** The phone's key, which is the same for all computers. */
    val publicKey: String? = null,
    /** The private key as encrypted by [SecretBox]. */
    val encryptedKey: String? = null,
)

class SettingsStore(private val store: DataStore<Preferences>) {
    val settings: Flow<Settings> = store.data.map { values ->
        val computers = computers(values)
        Settings(
            level = values[LEVEL] ?: 5,
            showUnlisted = values[SHOW_UNLISTED] ?: true,
            orientation = Orientation.entries.find { it.name == values[ORIENTATION] } ?: Orientation.AUTO,
            computers = computers,
            computer = computers.find { it.id == values[CHOSEN] }
                ?: computers.find { it.target.isComplete }
                ?: computers.firstOrNull(),
            publicKey = values[PUBLIC_KEY],
            encryptedKey = values[ENCRYPTED_KEY],
        )
    }

    suspend fun setLevel(level: Int) = set(LEVEL, level)

    suspend fun setShowUnlisted(show: Boolean) = set(SHOW_UNLISTED, show)

    suspend fun setOrientation(orientation: Orientation) = set(ORIENTATION, orientation.name)

    /** Returns the new computer's id. */
    suspend fun addComputer(system: ComputerSystem): Int {
        var id = 0
        store.edit { values ->
            val computers = computers(values)
            id = (computers.maxOfOrNull { it.id } ?: 0) + 1
            // Two of a kind need different names on the button.
            val names = computers.map { it.name }
            val name = generateSequence(1) { it + 1 }.map { if (it == 1) system.label else "${system.label} $it" }.first { it !in names }
            save(values, computers + Computer(id, system, name))
        }
        return id
    }

    suspend fun changeComputer(id: Int, change: (Computer) -> Computer) {
        store.edit { values -> save(values, computers(values).map { if (it.id == id) change(it) else it }) }
    }

    suspend fun removeComputer(id: Int) {
        store.edit { values -> save(values, computers(values).filter { it.id != id }) }
    }

    /** Text goes to this computer from now on. */
    suspend fun chooseComputer(id: Int) = set(CHOSEN, id)

    suspend fun setKey(publicKey: String, encryptedKey: String) {
        store.edit {
            it[PUBLIC_KEY] = publicKey
            it[ENCRYPTED_KEY] = encryptedKey
        }
    }

    private suspend fun <T> set(key: Preferences.Key<T>, value: T) {
        store.edit { it[key] = value }
    }

    private fun save(values: MutablePreferences, computers: List<Computer>) {
        values[COMPUTERS] = computers.joinToString("\n") { it.encode() }
        OLD.forEach { values.remove(it) }
    }

    private fun computers(values: Preferences): List<Computer> =
        values[COMPUTERS]?.lines()?.mapNotNull(Computer::decode) ?: listOf(firstComputer(values))

    /** What there is before the user changes anything. Earlier versions knew this one computer only. */
    private fun firstComputer(values: Preferences): Computer {
        val target = SshTarget(values[HOST].orEmpty(), values[PORT] ?: 22, values[USER].orEmpty())
        val pinned = values[HOST_KEY]?.let(HostKey::parse)?.let { key -> values[HOST_KEY_OWNER]?.let { it to key } }
        return Computer(1, ComputerSystem.LINUX, target = target, pinned = pinned)
    }

    private companion object {
        val LEVEL = intPreferencesKey("jlpt_level")
        val SHOW_UNLISTED = booleanPreferencesKey("show_unlisted")
        val ORIENTATION = stringPreferencesKey("text_direction")
        val COMPUTERS = stringPreferencesKey("computers")
        val CHOSEN = intPreferencesKey("computer")
        val PUBLIC_KEY = stringPreferencesKey("ssh_public_key")
        val ENCRYPTED_KEY = stringPreferencesKey("ssh_private_key_encrypted")

        val HOST = stringPreferencesKey("ssh_host")
        val PORT = intPreferencesKey("ssh_port")
        val USER = stringPreferencesKey("ssh_user")
        val HOST_KEY = stringPreferencesKey("ssh_host_key")
        val HOST_KEY_OWNER = stringPreferencesKey("ssh_host_key_owner")
        val OLD = listOf(HOST, PORT, USER, HOST_KEY, HOST_KEY_OWNER)
    }
}
