package org.aeronavis.app.motion.adapter

import android.content.res.AssetManager
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.tensorflow.lite.DataType
import org.tensorflow.lite.Interpreter
import java.io.FileInputStream
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.channels.FileChannel

enum class LiteRtRuntimeState {
    AVAILABLE,
    LOADING,
    READY,
    DISABLED,
    FAILED,
}

data class MotionInferenceResult(
    val deltaVForwardMps: Float,
    val rawSigmaMps: Float,
    val sigmaCalibratedForFusion: Boolean = false,
)

/**
 * Offline-first LiteRT runtime for `tcn_speed_change_v1` (`[1, 200, 6]` -> `[1, 2]`).
 * Dynamically inspects tensor types/shapes and fails closed when the asset is missing.
 */
class LiteRtMotionModelRuntime(
    private val assetPath: String = "models/tcn_speed_change_v1_dyn_int8.tflite",
) : AutoCloseable {
    private val lock = Any()

    @Volatile
    var state: LiteRtRuntimeState = LiteRtRuntimeState.DISABLED
        private set

    private var interpreter: Interpreter? = null

    fun initialize(assets: AssetManager): LiteRtRuntimeState = synchronized(lock) {
        state = LiteRtRuntimeState.LOADING
        var interp: Interpreter? = null
        return@synchronized try {
            val buffer = assets.openFd(assetPath).use { afd ->
                FileInputStream(afd.fileDescriptor).use { fis ->
                    fis.channel.map(
                        FileChannel.MapMode.READ_ONLY,
                        afd.startOffset,
                        afd.declaredLength,
                    )
                }
            }
            interp = Interpreter(buffer)
            val inTensor = interp.getInputTensor(0)
            val outTensor = interp.getOutputTensor(0)
            require(inTensor.shape().contentEquals(intArrayOf(1, 200, 6))) {
                "Unexpected input shape: ${inTensor.shape().contentToString()}"
            }
            require(outTensor.shape().contentEquals(intArrayOf(1, 2))) {
                "Unexpected output shape: ${outTensor.shape().contentToString()}"
            }
            require(inTensor.dataType() == DataType.FLOAT32 && outTensor.dataType() == DataType.FLOAT32) {
                "Expected FLOAT32 I/O for Dynamic-Range model"
            }
            interpreter?.close()
            interpreter = interp
            state = LiteRtRuntimeState.READY
            state
        } catch (_: Throwable) {
            runCatching { interp?.close() }
            interpreter?.close()
            interpreter = null
            state = LiteRtRuntimeState.FAILED
            state
        }
    }

    suspend fun inferAsync(
        window200x6: FloatArray,
        dispatcher: CoroutineDispatcher = Dispatchers.Default,
    ): MotionInferenceResult? = withContext(dispatcher) {
        infer(window200x6)
    }

    fun infer(window200x6: FloatArray): MotionInferenceResult? = synchronized(lock) {
        val interp = interpreter ?: return@synchronized null
        if (state != LiteRtRuntimeState.READY || window200x6.size != 200 * 6) return@synchronized null
        if (window200x6.any { !it.isFinite() }) return@synchronized null

        val inBuf = ByteBuffer.allocateDirect(200 * 6 * 4).order(ByteOrder.nativeOrder())
        window200x6.forEach { inBuf.putFloat(it) }
        inBuf.rewind()

        val outArr = Array(1) { FloatArray(2) }
        val ran = runCatching { interp.run(inBuf, outArr) }.isSuccess
        if (!ran) return@synchronized null
        val dv = outArr[0][0]
        val sig = outArr[0][1]
        if (!dv.isFinite() || !sig.isFinite()) return@synchronized null
        return@synchronized MotionInferenceResult(
            deltaVForwardMps = dv,
            rawSigmaMps = sig,
            sigmaCalibratedForFusion = false,
        )
    }

    override fun close() = synchronized(lock) {
        runCatching { interpreter?.close() }
        interpreter = null
        state = LiteRtRuntimeState.DISABLED
    }
}
