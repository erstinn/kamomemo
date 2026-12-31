package io.github.erstinn.kamomemo.ocr

import android.content.Context
import io.github.erstinn.kamomemo.core.ocr.OnnxNetwork

/** Android runs the networks with ONNX Runtime, straight from the app's assets. */
private class AssetNetworks(private val context: Context) : OcrFiles {
    private fun bytes(name: String) = context.assets.open("ocr/$name").use { it.readBytes() }
    override fun text(name: String) = bytes(name).decodeToString()
    override fun network(name: String, threads: Int) = OnnxNetwork(bytes(name), threads)
}

fun JapaneseTextReader(context: Context) = JapaneseTextReader(AssetNetworks(context), Runtime.getRuntime().availableProcessors())
