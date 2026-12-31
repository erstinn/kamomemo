package io.github.erstinn.kamomemo.core.dict

/** Short English names for the JMdict tags worth showing in a small panel. */
object TagLabels {
    private val partOfSpeech = mapOf(
        "n" to "noun", "n-pref" to "prefix", "pref" to "prefix", "n-suf" to "suffix", "suf" to "suffix",
        "n-pr" to "proper noun", "pn" to "pronoun", "ctr" to "counter", "num" to "number",
        "adj-i" to "い-adjective", "adj-ix" to "い-adjective", "adj-na" to "な-adjective", "adj-no" to "の-adjective",
        "adj-t" to "たる-adjective", "adj-pn" to "pre-noun", "adj-f" to "pre-noun",
        "adv" to "adverb", "adv-to" to "adverb with と", "conj" to "conjunction", "int" to "interjection",
        "exp" to "expression", "vs" to "+する", "vs-i" to "する verb", "vs-s" to "する verb", "vk" to "来る verb",
        "v1" to "る-verb", "v1-s" to "る-verb", "vz" to "ずる verb",
        "vt" to "transitive", "vi" to "intransitive", "aux-v" to "auxiliary verb", "aux" to "auxiliary", "prt" to "particle",
    )

    private val usage = mapOf(
        "uk" to "usually in kana", "col" to "colloquial", "sl" to "slang", "net-sl" to "internet slang",
        "hon" to "honorific", "hum" to "humble", "pol" to "polite", "form" to "formal", "vulg" to "vulgar",
        "derog" to "derogatory", "arch" to "archaic", "obs" to "obsolete", "dated" to "dated", "rare" to "rare",
        "abbr" to "abbreviation", "id" to "idiom", "yoji" to "四字熟語", "on-mim" to "onomatopoeia",
        "fem" to "feminine", "male" to "masculine", "chn" to "children's word", "hist" to "historical",
    )

    fun partOfSpeech(sense: Sense): List<String> = sense.partOfSpeech.mapNotNull { tag ->
        partOfSpeech[tag] ?: if (tag.startsWith("v5")) "う-verb" else null
    }.distinct()

    fun usage(sense: Sense): List<String> = sense.misc.mapNotNull { usage[it] } + sense.info
}
