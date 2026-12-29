package io.github.erstinn.kamomemo.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class DictionaryTest {
    private val dictionary = TestDictionary.dictionary

    @Test
    fun `finds an entry by kanji and by kana`() {
        assertTrue(dictionary.lookup("口座振替").single().senses.first().glosses.contains("direct debit"))
        assertTrue(dictionary.lookup("こうざふりかえ").any { entry -> entry.kanji.any { it.text == "口座振替" } })
        assertTrue(dictionary.lookup("存在しない言葉").isEmpty())
    }

    @Test
    fun `knows the JLPT level`() {
        assertEquals(5, dictionary.lookup("学校").single().jlpt)
        assertEquals(1, dictionary.lookup("同意").single().jlpt)
        assertEquals(null, dictionary.lookup("口座振替").single().jlpt)
    }

    @Test
    fun `input is never treated as SQL`() = assertTrue(dictionary.lookup("' OR 1=1 --").isEmpty())

    @Test
    fun `senses are limited to the spelling and reading they belong to`() {
        val entry = dictionary.lookup("明日").first { entry -> entry.kana.any { it.text == "あした" } }
        val near = entry.sensesFor("明日", "あした")
        val all = entry.sensesFor("明日", "あす")
        assertTrue("${near.size} < ${all.size}", near.size < all.size)
    }

    @Test
    fun `reports the JMdict version`() = assertTrue(Regex("""\d{4}-\d\d-\d\d""").matches(dictionary.jmdictDate()))
}
