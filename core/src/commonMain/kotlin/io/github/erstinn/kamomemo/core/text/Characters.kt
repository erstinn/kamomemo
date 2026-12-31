package io.github.erstinn.kamomemo.core.text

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

/** The wide forms of U+FF61 to U+FF9F. The last two are the marks that turn カ into ガ and ハ into パ. */
private const val WIDE_KATAKANA =
    "。「」、・ヲァィゥェォャュョッーアイウエオカキクケコサシスセソタチツテトナニヌネノハヒフヘホマミムメモヤユヨラリルレロワン\u3099\u309A"

/** ﾃﾞｰﾀ -> データ. Other characters are left as they are, so ① or … survive. */
fun String.widenHalfWidthKatakana(): String {
    if (none { it in '\uFF61'..'\uFF9F' }) return this
    return buildString(length) {
        var previousWasNarrow = false
        for (c in this@widenHalfWidthKatakana) {
            val narrow = c in '\uFF61'..'\uFF9F'
            val marked = if (narrow && previousWasNarrow) withMark(last(), c) else null
            if (marked != null) set(length - 1, marked)
            else append(if (narrow) WIDE_KATAKANA[c - '\uFF61'] else c)
            previousWasNarrow = narrow
        }
    }
}

private fun withMark(kana: Char, mark: Char): Char? = when (mark) {
    'ﾞ' -> when (kana) {
        'ウ' -> 'ヴ'
        'ワ' -> 'ヷ'
        'ヲ' -> 'ヺ'
        in "カキクケコサシスセソタチツテトハヒフヘホ" -> kana + 1
        else -> null
    }
    'ﾟ' -> if (kana in "ハヒフヘホ") kana + 2 else null
    else -> null
}
