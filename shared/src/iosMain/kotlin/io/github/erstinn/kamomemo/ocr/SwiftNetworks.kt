package io.github.erstinn.kamomemo.ocr

import io.github.erstinn.kamomemo.core.ocr.Network
import io.github.erstinn.kamomemo.core.vocab.toByteArray
import kotlinx.cinterop.BetaInteropApi
import kotlinx.cinterop.ExperimentalForeignApi
import kotlinx.cinterop.addressOf
import kotlinx.cinterop.convert
import kotlinx.cinterop.usePinned
import platform.Foundation.NSBundle
import platform.Foundation.NSData
import platform.Foundation.NSProcessInfo
import platform.Foundation.create
import platform.Foundation.dataWithContentsOfURL
import platform.posix.memcpy

/** Written in Swift, because ONNX Runtime comes as a Swift package: iosApp/KamoMemo/OnnxNetworks.swift. */
interface SwiftNetworks {
    /** Loads a network from a file. Null when that fails. */
    fun load(path: String, threads: Int): SwiftNetwork?
}

interface SwiftNetwork {
    /** Numbers go in and come out as 32-bit floats. Null when it fails. May be called from several threads. */
    fun run(input: NSData, shape: List<Long>): List<NSData>?
}

fun JapaneseTextReader(swift: SwiftNetworks) =
    JapaneseTextReader(BundledNetworks(swift), NSProcessInfo.processInfo.activeProcessorCount.toInt())

private class BundledNetworks(private val swift: SwiftNetworks) : OcrFiles {
    private fun file(name: String) = checkNotNull(NSBundle.mainBundle.URLForResource("ios-data/$name", withExtension = null)) { "$name is missing" }

    override fun text(name: String) = checkNotNull(NSData.dataWithContentsOfURL(file(name))).toByteArray().decodeToString()

    override fun network(name: String, threads: Int): Network {
        val network = checkNotNull(swift.load(checkNotNull(file(name).path), threads)) { "$name could not be loaded" }
        return Network { input, shape ->
            checkNotNull(network.run(input.toNSData(), shape.map { it.toLong() })) { "Text recognition failed" }.map { it.toFloatArray() }
        }
    }
}

@OptIn(ExperimentalForeignApi::class, BetaInteropApi::class)
private fun FloatArray.toNSData(): NSData =
    usePinned { NSData.create(bytes = it.addressOf(0), length = (size * Float.SIZE_BYTES).convert()) }

@OptIn(ExperimentalForeignApi::class)
private fun NSData.toFloatArray(): FloatArray {
    val out = FloatArray((length / Float.SIZE_BYTES.convert()).toInt())
    if (out.isNotEmpty()) out.usePinned { memcpy(it.addressOf(0), bytes, length) }
    return out
}
