package io.github.erstinn.kamomemo.data

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import io.github.erstinn.kamomemo.core.ssh.HostKey
import io.github.erstinn.kamomemo.core.ssh.SshTarget
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map

data class Settings(
    /** Hide words easier than this JLPT level. 5 hides nothing. */
    val level: Int = 5,
    val showUnlisted: Boolean = true,
    val target: SshTarget = SshTarget("", 22, ""),
    val publicKey: String? = null,
    /** The private key as encrypted by [SecretBox]. */
    val encryptedKey: String? = null,
    /** Null until the user has confirmed the fingerprint of the current host and port. */
    val hostKey: HostKey? = null,
)

class SettingsStore(private val store: DataStore<Preferences>) {
    constructor(context: Context) : this(context.settingsStore)

    val settings: Flow<Settings> = store.data.map { values ->
        val target = SshTarget(values[HOST].orEmpty(), values[PORT] ?: 22, values[USER].orEmpty())
        Settings(
            level = values[LEVEL] ?: 5,
            showUnlisted = values[SHOW_UNLISTED] ?: true,
            target = target,
            publicKey = values[PUBLIC_KEY],
            encryptedKey = values[ENCRYPTED_KEY],
            hostKey = values[HOST_KEY]?.takeIf { values[HOST_KEY_OWNER] == target.address }?.let(HostKey::parse),
        )
    }

    suspend fun setLevel(level: Int) = set(LEVEL, level)

    suspend fun setShowUnlisted(show: Boolean) = set(SHOW_UNLISTED, show)

    suspend fun setTarget(target: SshTarget) {
        store.edit {
            it[HOST] = target.host.trim()
            it[PORT] = target.port
            it[USER] = target.user.trim()
        }
    }

    suspend fun setKey(publicKey: String, encryptedKey: String) {
        store.edit {
            it[PUBLIC_KEY] = publicKey
            it[ENCRYPTED_KEY] = encryptedKey
        }
    }

    /** Pins [hostKey] for [target] only: another host or port has to be confirmed again. */
    suspend fun pin(target: SshTarget, hostKey: HostKey) {
        store.edit {
            it[HOST_KEY] = hostKey.toString()
            it[HOST_KEY_OWNER] = target.address
        }
    }

    suspend fun unpin() {
        store.edit {
            it.remove(HOST_KEY)
            it.remove(HOST_KEY_OWNER)
        }
    }

    private suspend fun <T> set(key: Preferences.Key<T>, value: T) {
        store.edit { it[key] = value }
    }

    private val SshTarget.address get() = "$host:$port"

    private companion object {
        val LEVEL = intPreferencesKey("jlpt_level")
        val SHOW_UNLISTED = booleanPreferencesKey("show_unlisted")
        val HOST = stringPreferencesKey("ssh_host")
        val PORT = intPreferencesKey("ssh_port")
        val USER = stringPreferencesKey("ssh_user")
        val PUBLIC_KEY = stringPreferencesKey("ssh_public_key")
        val ENCRYPTED_KEY = stringPreferencesKey("ssh_private_key_encrypted")
        val HOST_KEY = stringPreferencesKey("ssh_host_key")
        val HOST_KEY_OWNER = stringPreferencesKey("ssh_host_key_owner")
    }
}

private val Context.settingsStore by preferencesDataStore("settings")
