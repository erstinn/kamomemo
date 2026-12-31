package io.github.erstinn.kamomemo.core

import io.github.erstinn.kamomemo.core.dict.Dictionary
import io.github.erstinn.kamomemo.core.dict.DictionaryDatabase
import io.github.erstinn.kamomemo.core.vocab.Tokenizer
import io.github.erstinn.kamomemo.core.vocab.TokenizerFiles

/** What the app ships. Slow to open, so the tests share it. */
object TestData {
    val dictionary by lazy { Dictionary(openDictionary()) }
    val tokenizer by lazy { Tokenizer(tokenizerFiles) }
}

expect fun openDictionary(): DictionaryDatabase

expect val tokenizerFiles: TokenizerFiles
