package io.github.erstinn.kamomemo.data

import io.github.erstinn.kamomemo.core.dict.Dictionary
import io.github.erstinn.kamomemo.core.dict.DictionaryDatabase
import io.github.erstinn.kamomemo.core.vocab.Tokenizer
import io.github.erstinn.kamomemo.core.vocab.TokenizerFiles
import io.github.erstinn.kamomemo.core.vocab.VocabAnalyzer
import io.github.erstinn.kamomemo.core.vocab.VocabWord
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** The dictionary and the tokenizer. Both are slow to open and not thread-safe, so they share one thread. */
class Vocabulary(openDictionary: () -> DictionaryDatabase, tokenizerFiles: TokenizerFiles) {
    private val thread = Dispatchers.Default.limitedParallelism(1)
    private val dictionary by lazy { Dictionary(openDictionary()) }
    private val analyzer by lazy { VocabAnalyzer(dictionary, Tokenizer(tokenizerFiles)) }

    /** Opens everything ahead of the first scan. */
    suspend fun warmUp() {
        withContext(thread) { analyzer }
    }

    suspend fun analyze(sentences: List<String>, splits: Set<String>): List<VocabWord> =
        withContext(thread) { analyzer.analyze(sentences, splits) }

    suspend fun jmdictDate(): String = withContext(thread) { dictionary.jmdictDate() }
}
