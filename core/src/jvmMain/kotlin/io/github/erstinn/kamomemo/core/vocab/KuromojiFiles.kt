package io.github.erstinn.kamomemo.core.vocab

import com.atilika.kuromoji.ipadic.Tokenizer as Kuromoji

/** The tables inside the kuromoji-ipadic library. */
object KuromojiFiles : TokenizerFiles {
    override fun read(name: String): ByteArray =
        checkNotNull(Kuromoji::class.java.getResourceAsStream(name)) { "$name is missing" }.use { it.readBytes() }
}
