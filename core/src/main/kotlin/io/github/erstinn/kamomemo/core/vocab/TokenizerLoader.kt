package io.github.erstinn.kamomemo.core.vocab

import com.atilika.kuromoji.dict.CharacterDefinitions
import com.atilika.kuromoji.dict.ConnectionCosts
import com.atilika.kuromoji.dict.InsertedDictionary
import com.atilika.kuromoji.dict.TokenInfoDictionary
import com.atilika.kuromoji.dict.UnknownDictionary
import com.atilika.kuromoji.ipadic.Tokenizer
import com.atilika.kuromoji.trie.DoubleArrayTrie
import com.atilika.kuromoji.util.ResourceResolver
import java.io.ByteArrayInputStream
import java.io.DataInputStream
import java.nio.ByteBuffer

/**
 * Loads the same tokenizer as `Tokenizer()`, only faster. Kuromoji opens a new stream for each of the
 * 65,000 rows of its character table, which took most of the loading time on Android.
 */
internal object TokenizerLoader {
    private val resources = ResourceResolver { name ->
        checkNotNull(Tokenizer::class.java.getResourceAsStream(name)) { "$name is missing" }
    }

    fun load(): Tokenizer = Builder().build()

    /** The steps of Tokenizer.Builder. The penalties it also sets only matter for its search mode. */
    private class Builder : Tokenizer.Builder() {
        override fun loadDictionaries() {
            penalties = emptyList()
            doubleArrayTrie = DoubleArrayTrie.newInstance(resources)
            connectionCosts = ConnectionCosts.newInstance(resources)
            tokenInfoDictionary = TokenInfoDictionary.newInstance(resources)
            characterDefinitions = characterDefinitions()
            unknownDictionary = UnknownDictionary.newInstance(resources, characterDefinitions, totalFeatures)
            insertedDictionary = InsertedDictionary(totalFeatures)
        }
    }

    /** Reads the file that CharacterDefinitions.newInstance reads: two tables of numbers, then the category names. */
    fun characterDefinitions(): CharacterDefinitions {
        val bytes = resources.resolve(CharacterDefinitions.CHARACTER_DEFINITIONS_FILENAME).use { it.readBytes() }
        val numbers = ByteBuffer.wrap(bytes)
        val definitions = readTable(numbers)
        val mappings = readTable(numbers)
        val rest = DataInputStream(ByteArrayInputStream(bytes, numbers.position(), numbers.remaining()))
        return CharacterDefinitions(definitions, mappings, Array(rest.readInt()) { rest.readUTF() })
    }

    /** The number of rows, then each row as index, length and values. A negative index ends the table. */
    private fun readTable(numbers: ByteBuffer): Array<IntArray?> {
        val table = arrayOfNulls<IntArray>(numbers.getInt())
        while (true) {
            val index = numbers.getInt()
            if (index < 0) return table
            table[index] = IntArray(numbers.getInt()) { numbers.getInt() }
        }
    }
}
