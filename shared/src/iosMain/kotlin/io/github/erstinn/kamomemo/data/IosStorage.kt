package io.github.erstinn.kamomemo.data

import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import androidx.room.Room
import androidx.sqlite.driver.bundled.BundledSQLiteDriver
import io.github.erstinn.kamomemo.core.dict.FileDictionaryDatabase
import io.github.erstinn.kamomemo.core.vocab.FolderTokenizerFiles
import kotlinx.cinterop.ExperimentalForeignApi
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.IO
import okio.Path.Companion.toPath
import platform.Foundation.NSApplicationSupportDirectory
import platform.Foundation.NSFileManager
import platform.Foundation.NSURL
import platform.Foundation.NSURLIsExcludedFromBackupKey
import platform.Foundation.NSUserDomainMask

/** Where the app keeps its files. Left out of backups, so that scans stay on this phone. */
@OptIn(ExperimentalForeignApi::class)
class IosStorage {
    private val folder: String

    init {
        val support = checkNotNull(
            NSFileManager.defaultManager.URLForDirectory(NSApplicationSupportDirectory, NSUserDomainMask, null, true, null),
        )
        val url = checkNotNull(support.URLByAppendingPathComponent("KamoMemo", isDirectory = true))
        NSFileManager.defaultManager.createDirectoryAtURL(url, withIntermediateDirectories = true, attributes = null, error = null)
        url.setResourceValue(true, forKey = NSURLIsExcludedFromBackupKey, error = null)
        folder = checkNotNull(url.path)
    }

    fun openDatabase(): KamoDatabase = Room.databaseBuilder<KamoDatabase>("$folder/kamomemo.db")
        .setDriver(BundledSQLiteDriver())
        .setQueryCoroutineContext(Dispatchers.IO)
        .build()

    fun openSettings() = SettingsStore(
        PreferenceDataStoreFactory.createWithPath { "$folder/settings.preferences_pb".toPath() },
    )
}

/** [folder] is the one that the iosData task fills. */
fun Vocabulary(folder: NSURL): Vocabulary {
    val path = checkNotNull(folder.path)
    return Vocabulary({ FileDictionaryDatabase("$path/jmdict.db") }, FolderTokenizerFiles(path))
}
