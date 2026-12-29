package io.github.erstinn.kamomemo.core.text

import java.text.Normalizer

fun Char?.isHiragana() = this != null && this in '\u3041'..'\u309F'

fun Char?.isKatakana() = this != null && (this in '\u30A1'..'\u30FF' && this != '・')

fun Char?.isKanji() = this != null &&
    (this in '\u4E00'..'\u9FFF' || this in '\u3400'..'\u4DBF' || this in '\uF900'..'\uFAFF' || this == '々' || this == '〆')

/** Kana, kanji or Japanese punctuation: characters that are written without spaces between them. */
fun Char?.isJapanese() = this != null &&
    (isHiragana() || isKatakana() || isKanji() || this in '\u3000'..'\u303F' || this == '・' || this in '\uFF01'..'\uFF9F' && !isFullWidthAlphanumeric())

private fun Char.isFullWidthAlphanumeric() = this in '０'..'９' || this in 'Ａ'..'Ｚ' || this in 'ａ'..'ｚ'

fun String.hasKanji() = any { it.isKanji() }

fun String.isKana() = isNotEmpty() && all { it.isHiragana() || it.isKatakana() }

fun String.toHiragana() = buildString(length) {
    for (c in this@toHiragana) append(if (c in 'ァ'..'ヶ') c - 0x60 else c)
}

private val halfWidthKatakana = Regex("[\uFF61-\uFF9F]+")

/** ﾃﾞｰﾀ -> データ. Other characters are left as they are, so ① or … survive. */
fun String.widenHalfWidthKatakana(): String =
    halfWidthKatakana.replace(this) { Normalizer.normalize(it.value, Normalizer.Form.NFKC) }
