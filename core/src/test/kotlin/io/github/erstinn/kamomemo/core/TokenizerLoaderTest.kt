package io.github.erstinn.kamomemo.core

import com.atilika.kuromoji.dict.CharacterDefinitions
import com.atilika.kuromoji.ipadic.Tokenizer
import com.atilika.kuromoji.util.SimpleResourceResolver
import io.github.erstinn.kamomemo.core.vocab.TokenizerLoader
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Test

class TokenizerLoaderTest {
    @Test
    fun `the character table is the one Kuromoji reads`() {
        val expected = CharacterDefinitions.newInstance(SimpleResourceResolver(Tokenizer::class.java))
        val actual = TokenizerLoader.characterDefinitions()
        for (char in Char.MIN_VALUE..Char.MAX_VALUE) {
            val categories = expected.lookupCategories(char)
            assertArrayEquals("character ${char.code}", categories, actual.lookupCategories(char))
            for (category in categories) {
                assertArrayEquals("category $category", expected.lookupDefinition(category), actual.lookupDefinition(category))
            }
        }
        // The names of the categories are only used to look them up here.
        for (table in listOf(expected, actual)) table.setCategories('・', arrayOf("SYMBOL", "KATAKANA"))
        assertArrayEquals(expected.lookupCategories('・'), actual.lookupCategories('・'))
    }

    @Test
    fun `it splits text the same way, unknown words included`() {
        val text = "二十四時間以内にスマホ決済アプリKamoPay2で振り込めない場合は、ググってください！🦆ﾃｽﾄ〜①"
        val features = { tokenizer: Tokenizer -> tokenizer.tokenize(text).map { it.surface + " " + it.allFeatures } }
        assertEquals(features(Tokenizer()), features(TokenizerLoader.load()))
    }
}
