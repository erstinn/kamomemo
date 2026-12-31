package io.github.erstinn.kamomemo.data

import io.github.erstinn.kamomemo.core.correction.Correction
import io.github.erstinn.kamomemo.core.correction.asText
import io.github.erstinn.kamomemo.core.text.toHiragana
import io.github.erstinn.kamomemo.core.vocab.VocabWord
import kotlin.time.Clock
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map

/** Scans, the words copied from them and the words to hide. Everything stays in the app's database. */
class ScanRepository(private val database: KamoDatabase) {
    private val scans = database.scans()
    private val known = database.knownWords()

    suspend fun save(text: String, jpeg: ByteArray, corrections: List<Correction> = emptyList()): Long =
        scans.insert(Scan(text = text, createdAt = now(), corrections = corrections.asText()), jpeg)

    fun observe(id: Long): Flow<Scan?> = scans.observe(id)

    suspend fun image(id: Long): ByteArray? = scans.image(id)

    suspend fun setText(id: Long, text: String, corrections: List<Correction> = emptyList()) =
        scans.setText(id, text, corrections.asText())

    suspend fun setSplits(id: Long, splits: Set<String>) = scans.setSplits(id, splits.joinToString("\n"))

    suspend fun indexWords(id: Long, words: List<VocabWord>) =
        scans.replaceWords(id, words.map { ScanWord(id, it.form, (it.reading ?: it.form).toHiragana()) })

    suspend fun recordCopy(scanId: Long, word: VocabWord, sentence: String) =
        scans.insert(CopiedWord(scanId, word.key, sentence, word.form, word.reading, now()))

    fun copiedKeys(scanId: Long): Flow<Set<String>> = scans.copiedKeys(scanId).map { it.toSet() }

    fun search(query: String): Flow<List<ScanWithWords>> {
        val text = query.trim()
        return scans.search(pattern(text), pattern(text.toHiragana()))
    }

    suspend fun delete(id: Long) = scans.delete(id)

    suspend fun deleteAll() = scans.deleteAll()

    val knownWords: Flow<List<KnownWord>> = known.all()

    suspend fun markKnown(word: VocabWord) =
        known.insert(KnownWord(word.key, word.form, word.reading, now()))

    suspend fun forgetKnown(key: String) = known.delete(key)

    private fun now() = Clock.System.now().toEpochMilliseconds()

    private fun pattern(text: String) = "%" + text.replace(Regex("""[\\%_]""")) { "\\" + it.value } + "%"
}
