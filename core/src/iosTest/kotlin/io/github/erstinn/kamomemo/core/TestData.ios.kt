package io.github.erstinn.kamomemo.core

import io.github.erstinn.kamomemo.core.dict.DictionaryDatabase
import io.github.erstinn.kamomemo.core.dict.FileDictionaryDatabase
import io.github.erstinn.kamomemo.core.vocab.FolderTokenizerFiles
import io.github.erstinn.kamomemo.core.vocab.TokenizerFiles
import platform.Foundation.NSProcessInfo

/** The simulator can read the folder that the iosData task fills. */
private val folder = NSProcessInfo.processInfo.environment["KAMOMEMO_DATA"] as String

actual fun openDictionary(): DictionaryDatabase = FileDictionaryDatabase("$folder/jmdict.db")

actual val tokenizerFiles: TokenizerFiles = FolderTokenizerFiles(folder)
