package io.github.erstinn.kamomemo.core.correction

import kotlin.math.min

/** One character of a text that was probably taken for another one. */
data class Correction(
    /** Where it is in the text. */
    val at: Int,
    /** What was read. */
    val read: Char,
    /** What is more likely to be there. */
    val other: Char,
) {
    /** Whether [text] has the other character, and not the one that was read. */
    fun isMadeIn(text: String) = text.getOrNull(at) == other

    /** The text with the one instead of the other. */
    fun toggledIn(text: String) = text.replaceRange(at, at + 1, (if (isMadeIn(text)) read else other).toString())
}

/** As one text, to be stored: 12タ夕, and the next one on the next line. */
fun List<Correction>.asText() = joinToString("\n") { "${it.at}${it.read}${it.other}" }

fun correctionsIn(text: String): List<Correction> =
    text.split('\n').filter { it.isNotEmpty() }.map { Correction(it.dropLast(2).toInt(), it[it.length - 2], it.last()) }

/** The same corrections in a text that somebody has edited. Those in the edited part are gone. */
fun List<Correction>.movedWith(before: String, after: String): List<Correction> {
    val start = before.commonPrefixWith(after).length
    val end = min(before.commonSuffixWith(after).length, min(before.length, after.length) - start)
    return mapNotNull {
        when {
            it.at < start -> it
            it.at >= before.length - end -> it.copy(at = it.at + after.length - before.length)
            else -> null
        }
    }
}
