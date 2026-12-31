package io.github.erstinn.kamomemo.core

import kotlinx.cinterop.ExperimentalForeignApi
import kotlinx.cinterop.refTo
import platform.CoreCrypto.CC_SHA256
import platform.CoreCrypto.CC_SHA256_DIGEST_LENGTH

@OptIn(ExperimentalForeignApi::class)
internal actual fun sha256(bytes: ByteArray): ByteArray {
    val digest = UByteArray(CC_SHA256_DIGEST_LENGTH)
    CC_SHA256(if (bytes.isEmpty()) null else bytes.refTo(0), bytes.size.toUInt(), digest.refTo(0))
    return digest.asByteArray()
}
