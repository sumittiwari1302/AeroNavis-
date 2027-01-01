package org.aeronavis.app.motion.adapter

import android.content.res.AssetManager
import com.aeronavis.app.trip.assistance.AssistanceDecision
import com.aeronavis.app.trip.assistance.AssistanceMode
import com.aeronavis.app.trip.assistance.DeviceEligibilityInput
import com.aeronavis.app.trip.assistance.PerDeviceAssistancePolicy
import org.tensorflow.lite.DataType
import org.tensorflow.lite.Interpreter
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.concurrent.atomic.AtomicBoolean

object DynamicRangeTensorSpec {
    val EXPECTED_INPUT_SHAPE = intArrayOf(1, 200, 6)
    val EXPECTED_OUTPUT_SHAPE = intArrayOf(1, 2)
    const val INPUT_FLOAT_COUNT = 1200
    const val OUTPUT_FLOAT_COUNT = 2

    fun validateInputTensor(shape: IntArray, dataType: DataType): Boolean =
        shape.contentEquals(EXPECTED_INPUT_SHAPE) && dataType == DataType.FLOAT32

    fun validateOutputTensor(shape: IntArray, dataType: DataType): Boolean =
        shape.contentEquals(EXPECTED_OUTPUT_SHAPE) && dataType == DataType.FLOAT32
}

interface DynamicRangeInferenceBackend : AutoCloseable {
    val isLoaded: Boolean
    fun runFloat32(flatValues: FloatArray): FloatArray?
}

/**
 * LiteRT interpreter wrapper for Dynamic-Range INT8 (`tcn_speed_change_v1_dyn_int8.tflite`):
 * INT8 weights with Float32 `[1, 200, 6]` input and Float32 `[1, 2]` output.
 * Must be initialized and invoked off the main thread.
 */
class GoogleLiteRtBackend(
    private val numThreads: Int = 1
) : DynamicRangeInferenceBackend {
    private val lock = Any()
    private val closed = AtomicBoolean(false)
    private var interpreter: Interpreter? = null

    override val isLoaded: Boolean
        get() = !closed.get() && interpreter != null

    fun loadFromAsset(assetManager: AssetManager, assetPath: String): Boolean = synchronized(lock) {
        if (closed.get()) return@synchronized false
        return@synchronized runCatching {
            val bytes = assetManager.open(assetPath).use { it.readBytes() }
            val buffer = ByteBuffer.allocateDirect(bytes.size).order(ByteOrder.nativeOrder())
            buffer.put(bytes)
            buffer.rewind()

            val options = Interpreter.Options().apply { setNumThreads(numThreads) }
            val interp = Interpreter(buffer, options)
            val inTensor = interp.getInputTensor(0)
            val outTensor = interp.getOutputTensor(0)
            if (!DynamicRangeTensorSpec.validateInputTensor(inTensor.shape(), inTensor.dataType()) ||
                !DynamicRangeTensorSpec.validateOutputTensor(outTensor.shape(), outTensor.dataType())
            ) {
                interp.close()
                return@runCatching false
            }
            interpreter?.close()
            interpreter = interp
            true
        }.getOrDefault(false)
    }

    override fun runFloat32(flatValues: FloatArray): FloatArray? = synchronized(lock) {
        val interp = interpreter
        if (closed.get() || interp == null || flatValues.size != DynamicRangeTensorSpec.INPUT_FLOAT_COUNT) {
            return@synchronized null
        }
        return@synchronized runCatching {
            val input = Array(1) { t ->
                Array(200) { row ->
                    FloatArray(6) { col -> flatValues[row * 6 + col] }
                }
            }[0].let { arrayOf(it) }
            val output = Array(1) { FloatArray(DynamicRangeTensorSpec.OUTPUT_FLOAT_COUNT) }
            interp.run(input, output)
            output[0]
        }.getOrNull()
    }

    override fun close() {
        synchronized(lock) {
            closed.set(true)
            runCatching { interpreter?.close() }
            interpreter = null
        }
    }
}

sealed class DynamicRangeStepResult {
    data class BaselineOnly(val decision: AssistanceDecision, val reason: String) : DynamicRangeStepResult()
    data class ExperimentalPrediction(
        val observation: ExperimentalMotionObservation,
        val sigmaCalibratedForFusion: Boolean = false
    ) : DynamicRangeStepResult()
}

/**
 * Policy-gated Dynamic-Range INT8 inference session.
 * Keeps uncalibrated `sigma_mps` isolated from fusion covariance and preserves fallback.
 */
class DynamicRangeTcnSession(
    private val policy: PerDeviceAssistancePolicy,
    private val adapter: MotionWindowAdapter,
    private val backend: DynamicRangeInferenceBackend
) : AutoCloseable {

    fun step(eligibility: DeviceEligibilityInput, currentTimeNs: Long): DynamicRangeStepResult {
        val decision = policy.evaluate(eligibility)
        if (decision.mode != AssistanceMode.MODEL_ASSISTED) {
            return DynamicRangeStepResult.BaselineOnly(decision, decision.reasonCode.name)
        }
        if (!backend.isLoaded) {
            return DynamicRangeStepResult.BaselineOnly(decision, "MODEL_NOT_LOADED")
        }
        val window = when (val built = adapter.buildWindow(quantization = null)) {
            is WindowBuildResult.ReadyFloat32 -> built
            is WindowBuildResult.Invalid -> {
                return DynamicRangeStepResult.BaselineOnly(decision, built.reason)
            }
            is WindowBuildResult.ReadyInt8 -> {
                return DynamicRangeStepResult.BaselineOnly(decision, "UNEXPECTED_INT8_IO_WINDOW")
            }
        }
        val rawOutput = backend.runFloat32(window.flatValues)
            ?: return DynamicRangeStepResult.BaselineOnly(decision, "INFERENCE_FAILED")
        if (rawOutput.size != DynamicRangeTensorSpec.OUTPUT_FLOAT_COUNT) {
            return DynamicRangeStepResult.BaselineOnly(decision, "INVALID_OUTPUT_SHAPE")
        }

        return when (
            val decoded = adapter.decodeAndRouteFloatOutput(
                schemaVersion = "1.0.0",
                preprocessingVersion = "1.0.0",
                windowEndTimeNs = window.windowEndTimeNs,
                currentTimeNs = currentTimeNs,
                deltaVForwardMps = rawOutput[0].toDouble(),
                sigmaMps = rawOutput[1].toDouble()
            )
        ) {
            is AdapterOutputResult.Accepted -> DynamicRangeStepResult.ExperimentalPrediction(
                observation = decoded.observation,
                sigmaCalibratedForFusion = false
            )
            is AdapterOutputResult.Dropped -> DynamicRangeStepResult.BaselineOnly(decision, decoded.reason)
        }
    }

    override fun close() {
        backend.close()
    }
}
