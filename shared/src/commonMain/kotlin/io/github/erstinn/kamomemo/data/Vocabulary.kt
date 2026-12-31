package io.github.erstinn.kamomemo.data

import io.github.erstinn.kamomemo.core.correction.Corrector
import io.github.erstinn.kamomemo.core.dict.Dictionary
import io.github.erstinn.kamomemo.core.dict.DictionaryDatabase
import io.github.erstinn.kamomemo.core.ocr.Page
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
    private val tokenizer by lazy { Tokenizer(tokenizerFiles) }
    private val analyzer by lazy { VocabAnalyzer(dictionary, tokenizer) }
    private val corrector by lazy { Corrector(tokenizer, dictionary) }

    /** Opens everything ahead of the first scan. */
    suspend fun warmUp() {
        withContext(thread) { analyzer }
    }

    /** Puts right what was probably misread. */
    suspend fun correct(page: Page): Corrector.Result = withContext(thread) { corrector.correct(page) }

    suspend fun analyze(sentences: List<String>, splits: Set<String>): List<VocabWord> =
        withContext(thread) { analyzer.analyze(sentences, splits) }

    suspend fun jmdictDate(): String = withContext(thread) { dictionary.jmdictDate() }
}
