package io.github.erstinn.kamomemo.core.ocr

import ai.onnxruntime.OnnxTensor
import ai.onnxruntime.OrtEnvironment
import ai.onnxruntime.OrtSession
import java.nio.FloatBuffer

/** Runs a network with ONNX Runtime, on the processor. */
class OnnxNetwork(model: ByteArray, threads: Int) : Network, AutoCloseable {
    private val environment = OrtEnvironment.getEnvironment()
    private val session = OrtSession.SessionOptions().use { options ->
        options.setIntraOpNumThreads(threads)
        // Without this, idle threads spin while they wait for work, which only warms the phone.
        options.addConfigEntry("session.intra_op.allow_spinning", "0")
        // Otherwise it keeps all the memory it ever needed, and that once for every size of picture.
        options.setMemoryPatternOptimization(false)
        options.setCPUArenaAllocator(false)
        environment.createSession(model, options)
    }
    private val input = session.inputNames.first()

    override fun run(input: FloatArray, shape: IntArray): List<FloatArray> {
        val size = LongArray(shape.size) { shape[it].toLong() }
        return OnnxTensor.createTensor(environment, FloatBuffer.wrap(input), size).use { tensor ->
            session.run(mapOf(this.input to tensor)).use { result ->
                result.map { (_, value) ->
                    val floats = (value as OnnxTensor).floatBuffer
                    FloatArray(floats.remaining()).also(floats::get)
                }
            }
        }
    }

    override fun close() = session.close()
}
