package io.github.erstinn.kamomemo.core.dict

/** One JMdict entry. */
data class DictEntry(
    val id: Int,
    /** 5 (easiest) to 1, or null when the word is not on a JLPT list. */
    val jlpt: Int?,
    val kanji: List<WrittenForm>,
    val kana: List<WrittenForm>,
    val senses: List<Sense>,
) {
    /** The senses that apply when the word is written as [form] and read as [reading]. */
    fun sensesFor(form: String, reading: String?): List<Sense> = senses.filter { sense ->
        (sense.appliesToKanji.isEmpty() || form in sense.appliesToKanji || kanji.none { it.text == form }) &&
            (sense.appliesToKana.isEmpty() || (reading ?: form) in sense.appliesToKana)
    }.ifEmpty { senses }
}

data class WrittenForm(
    val text: String,
    val common: Boolean,
    /** Only there so that searches find the entry, for example a frequent misspelling. */
    val searchOnly: Boolean,
    /** Rare, outdated or irregular. */
    val unusual: Boolean,
    /** For a kana form: the kanji forms it is a reading of. Empty means all of them. */
    val appliesTo: List<String> = emptyList(),
)

data class Sense(
    val partOfSpeech: List<String>,
    val misc: List<String>,
    val field: List<String>,
    val info: List<String>,
    val appliesToKanji: List<String>,
    val appliesToKana: List<String>,
    val glosses: List<String>,
)
