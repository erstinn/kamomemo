package io.github.erstinn.kamomemo.core.vocab

import kotlinx.cinterop.ExperimentalForeignApi
import kotlinx.cinterop.addressOf
import kotlinx.cinterop.usePinned
import platform.Foundation.NSData
import platform.Foundation.dataWithContentsOfFile
import platform.posix.memcpy

/** The tables from kuromoji-ipadic, copied into a folder of the app. */
class FolderTokenizerFiles(private val folder: String) : TokenizerFiles {
    override fun read(name: String): ByteArray =
        checkNotNull(NSData.dataWithContentsOfFile("$folder/$name")) { "$name is missing" }.toByteArray()
}

@OptIn(ExperimentalForeignApi::class)
fun NSData.toByteArray(): ByteArray {
    val copy = ByteArray(length.toInt())
    if (copy.isNotEmpty()) copy.usePinned { memcpy(it.addressOf(0), bytes, length) }
    return copy
}
