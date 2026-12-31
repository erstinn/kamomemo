package io.github.erstinn.kamomemo.core.vocab

import io.github.erstinn.kamomemo.core.dict.DictEntry
import io.github.erstinn.kamomemo.core.dict.Sense

/** A word worth noting, in its dictionary form. */
data class VocabWord(
    /** The same for every spelling of a dictionary entry, so 出来る and できる count as one word. */
    val key: String,
    val form: String,
    /** Null when [form] is already written in kana. */
    val reading: String?,
    /** The best match first. Empty when the dictionary has no entry. */
    val entries: List<DictEntry>,
    /** Position in the list of sentences of the first sentence that uses the word. */
    val sentenceIndex: Int,
    /** The nouns this compound was merged from. Empty for a simple word. */
    val parts: List<String> = emptyList(),
    /** The compound this word was split out of, at the user's request. */
    val splitFrom: String? = null,
) {
    val jlpt: Int? get() = entries.firstOrNull()?.jlpt

    val senses: List<Sense> get() = entries.firstOrNull()?.sensesFor(form, reading).orEmpty()

    val isCompound get() = parts.size > 1
}

/** What the user wants to see. */
data class VocabFilter(
    /** Hide words easier than this level: 3 hides N5 and N4. 5 hides nothing. */
    val level: Int = 5,
    /** Whether to show words that are not on any JLPT list. */
    val showUnlisted: Boolean = true,
    val knownKeys: Set<String> = emptySet(),
) {
    fun accepts(word: VocabWord): Boolean {
        if (word.key in knownKeys) return false
        // After splitting a compound the user expects to see its parts, whatever their level.
        if (word.splitFrom != null) return true
        val jlpt = word.jlpt ?: return showUnlisted
        return jlpt <= level
    }
}
