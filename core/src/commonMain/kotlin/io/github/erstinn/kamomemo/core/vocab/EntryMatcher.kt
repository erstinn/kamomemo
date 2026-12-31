package io.github.erstinn.kamomemo.core.vocab

import io.github.erstinn.kamomemo.core.dict.DictEntry
import io.github.erstinn.kamomemo.core.dict.Dictionary
import io.github.erstinn.kamomemo.core.text.isKana
import io.github.erstinn.kamomemo.core.text.toHiragana

internal enum class WordClass(val tags: List<String>) {
    /** Conjugates like 食べる. */
    ICHIDAN(listOf("v1", "vz")),
    /** Conjugates like 読む. Tells 要る apart from 居る. */
    GODAN(listOf("v5")),
    OTHER_VERB(listOf("v")),
    ADJECTIVE(listOf("adj-i", "adj-ix")),
    ADVERB(listOf("adv", "n-adv")),
    NOUN(listOf("n", "adj-n", "adj-t", "vs", "suf", "pref")),
    OTHER(emptyList()),
    ;

    val isVerb get() = this == ICHIDAN || this == GODAN || this == OTHER_VERB

    fun matches(partOfSpeech: List<String>) = partOfSpeech.any { tag ->
        when {
            isVerb -> tag != "vs" && tags.any { tag.startsWith(it) }
            else -> tags.any { tag == it || tag.startsWith("$it-") || it.endsWith("-n") && tag.startsWith(it) }
        }
    }
}

/** Picks the dictionary entry that was meant among those that share a spelling. */
internal class EntryMatcher(private val dictionary: Dictionary) {

    /** [readingHint] is the reading of the word as it stands in the text, so possibly conjugated. */
    fun word(form: String, readingHint: String?, wordClass: WordClass, sentenceIndex: Int): VocabWord {
        val (dictionaryForm, foundClass) = find(form, wordClass)
        val ranked = dictionary.lookup(dictionaryForm)
            .map { entry -> entry to score(entry, dictionaryForm, readingHint, foundClass) }
            .sortedByDescending { it.second }
        val best = ranked.firstOrNull()?.first
        val reading = when {
            dictionaryForm.isKana() -> null
            best != null -> reading(best, dictionaryForm, readingHint)
            else -> readingHint
        }
        return VocabWord(
            key = if (best != null) "jmdict:${best.id}" else "form:$dictionaryForm",
            form = dictionaryForm,
            reading = reading,
            // Entries far behind the best one are other words that happen to look the same.
            entries = ranked.filter { it.second >= ranked.first().second - SAME_WORD_MARGIN }.map { it.first },
            sentenceIndex = sentenceIndex,
        )
    }

    /** The spelling to look up, and how that word conjugates. */
    private fun find(form: String, wordClass: WordClass): Pair<String, WordClass> {
        val candidates = buildList {
            add(form to wordClass)
            // 振り込める is the potential of 振り込む and has no entry of its own.
            if (wordClass == WordClass.ICHIDAN) potentialBase(form)?.let { add(it to WordClass.GODAN) }
            if (form.isKana()) add(form.toHiragana() to wordClass)
        }
        return candidates.firstOrNull { dictionary.lookup(it.first).isNotEmpty() } ?: candidates.first()
    }

    private fun potentialBase(form: String): String? {
        if (form.length < 3 || form.last() != 'る') return null
        val row = "えけげせてねべめれ".indexOf(form[form.length - 2])
        return if (row < 0) null else form.dropLast(2) + "うくぐすつぬぶむる"[row]
    }

    private fun score(entry: DictEntry, form: String, readingHint: String?, wordClass: WordClass): Double {
        var score = 0.0
        val written = entry.kanji.find { it.text == form } ?: entry.kana.find { it.text == form }
        if (written != null) {
            if (written.common) score += 15
            if (written.unusual || written.searchOnly) score -= 20
        }
        if (form.isKana()) {
            val usuallyKana = entry.kanji.isEmpty() || entry.senses.first().misc.contains("uk")
            if (usuallyKana) score += 30
        } else if (readingHint != null) {
            score += 40 * (readings(entry, form).maxOfOrNull { similarity(it, readingHint) } ?: 0.0)
        }
        if (entry.jlpt != null) score += 10
        if (wordClass != WordClass.OTHER) {
            val position = entry.senses.indexOfFirst { wordClass.matches(it.partOfSpeech) }
            score += when (position) {
                -1 -> -15
                0 -> 25
                else -> 15
            }
        }
        if (entry.senses.first().misc.any { it in OUTDATED }) score -= 15
        return score
    }

    private fun reading(entry: DictEntry, form: String, hint: String?): String? {
        val readings = readings(entry, form)
        // maxBy keeps the first of equals, which JMdict lists as the most common.
        return if (hint == null) readings.firstOrNull() else readings.maxByOrNull { similarity(it, hint) }
    }

    private fun readings(entry: DictEntry, form: String) = entry.kana
        .filter { !it.searchOnly && (it.appliesTo.isEmpty() || form in it.appliesTo) }
        .ifEmpty { entry.kana }
        .map { it.text }

    /** 1 for the same reading. いく is closer to the いっ of 行った than ゆく is. */
    private fun similarity(reading: String, hint: String): Double {
        val a = reading.toHiragana()
        val longest = maxOf(a.length, hint.length)
        return if (longest == 0) 0.0 else 1 - editDistance(a, hint).toDouble() / longest
    }

    private fun editDistance(a: String, b: String): Int {
        var previous = IntArray(b.length + 1) { it }
        for (i in a.indices) {
            val current = IntArray(b.length + 1)
            current[0] = i + 1
            for (j in b.indices) {
                current[j + 1] = minOf(
                    previous[j + 1] + 1,
                    current[j] + 1,
                    previous[j] + if (a[i] == b[j]) 0 else 1,
                )
            }
            previous = current
        }
        return previous[b.length]
    }

    private companion object {
        const val SAME_WORD_MARGIN = 30.0
        val OUTDATED = setOf("arch", "obs", "rare", "dated")
    }
}
