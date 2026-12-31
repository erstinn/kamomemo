package io.github.erstinn.kamomemo.core

import com.atilika.kuromoji.ipadic.Tokenizer as Kuromoji
import io.github.erstinn.kamomemo.core.text.widenHalfWidthKatakana
import java.text.Normalizer
import kotlin.random.Random
import org.junit.Assert.assertEquals
import org.junit.Test

/** The app's own versions of Java code must give what the original gives. */
class TokenizerTest {
    private val kuromoji = Kuromoji()

    private fun check(text: String) = assertEquals(
        text,
        kuromoji.tokenize(text).map { it.surface + " " + it.allFeaturesArray.joinToString(",") },
        TestData.tokenizer.tokenize(text).map { it.surface + " " + it.features },
    )

    @Test
    fun `splits text like Kuromoji, unknown words included`() {
        check("")
        check("。")
        check("二十四時間以内にスマホ決済アプリKamoPay2で振り込めない場合は、ググってください！🦆ﾃｽﾄ〜①")
        check("すもももももももものうち。、。東京都に住む　Android Studio 2026, foo_bar@example.jp…")
    }

    @Test
    fun `splits every kind of word like Kuromoji`() {
        // Every hundredth spelling in the dictionary, with something before and after it.
        val spellings = mutableListOf<String>()
        openDictionary().query("SELECT DISTINCT text FROM form WHERE entry_id % 100 = 0", emptyList()) { spellings += it.string(0) }
        assertEquals(true, spellings.size > 1000)
        for (spelling in spellings) check("彼の${spelling}を見ました")
    }

    @Test
    fun `splits nonsense like Kuromoji`() {
        val random = Random(1)
        val characters = "のはがをにでとしたいうあんーっゃ日本人大一二十年月東京行来見食口座アイスデータンabcXYZ019１２ Ａ・、。！？「」…々〆ヶ①🦆ﾃﾞ"
        repeat(5000) {
            check(String(CharArray(random.nextInt(1, 40)) { characters[random.nextInt(characters.length)] }))
        }
    }

    @Test
    fun `widens katakana like Unicode says`() {
        val narrow = '\uFF61'..'\uFF9F'
        for (a in narrow) for (b in narrow) for (c in listOf("", "ﾞ", "ﾟ", "カ", "ﾞﾞ")) {
            val text = "$a$b$c"
            assertEquals(text, Normalizer.normalize(text, Normalizer.Form.NFKC), text.widenHalfWidthKatakana())
        }
        assertEquals("ガ①…カﾞ".dropLast(1) + "\u3099", "ガ①…カﾞ".widenHalfWidthKatakana())
    }
}
