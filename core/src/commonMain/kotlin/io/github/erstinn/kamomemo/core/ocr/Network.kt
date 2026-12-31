package io.github.erstinn.kamomemo.core.ocr

/** A neural network that is loaded and ready. Each phone runs it in its own way. */
fun interface Network {
    /** One picture in, whatever the network has to say about it out. May be called from several threads. */
    fun run(input: FloatArray, shape: IntArray): List<FloatArray>
}

/** The colours as numbers around 0, each colour in a layer of its own. */
internal inline fun Pixels.layers(redFirst: Boolean, change: (value: Int, layer: Int) -> Float): FloatArray {
    val size = width * height
    val out = FloatArray(size * 3)
    val red = if (redFirst) 0 else 2
    for (i in 0 until size) {
        val color = colors[i]
        out[size * red + i] = change(color shr 16 and 0xFF, red)
        out[size + i] = change(color shr 8 and 0xFF, 1)
        out[size * (2 - red) + i] = change(color and 0xFF, 2 - red)
    }
    return out
}
