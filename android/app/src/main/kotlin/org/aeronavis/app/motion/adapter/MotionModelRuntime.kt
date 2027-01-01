package org.aeronavis.app.motion.adapter

import com.aeronavis.app.trip.assistance.AssistanceDecision
import com.aeronavis.app.trip.assistance.AssistanceMode
import com.aeronavis.app.trip.assistance.DeviceEligibilityInput
import com.aeronavis.app.trip.assistance.PerDeviceAssistancePolicy

/**
 * Runtime abstraction for experimental TCN `[1, 200, 6]` Float32 inference.
 * Implementations must be thread-safe and release native resources on [close].
 */
interface MotionModelRuntime : AutoCloseable {
    val isReady: Boolean

    /**
     * Runs inference on a 1,200-element `[1, 200, 6]` Float32 window and returns
     * `[delta_v_forward_mps, sigma_mps]`, or `null` when unavailable/failed.
     */
    fun inferFloat32(flatValues: FloatArray): FloatArray?
}

/**
 * Fail-closed default runtime used until a verified `.tflite` artifact and LiteRT
 * interpreter are bundled and qualified on physical Android hardware.
 */
object DisabledMotionModelRuntime : MotionModelRuntime {
    override val isReady: Boolean = false

    override fun inferFloat32(flatValues: FloatArray): FloatArray? = null

    override fun close() = Unit
}

sealed class ExperimentalInferenceOutcome {
    data class BaselineFallback(val decision: AssistanceDecision, val reason: String) : ExperimentalInferenceOutcome()
    data class ExperimentalEstimate(
        val observation: ExperimentalMotionObservation,
        val sigmaCalibratedForFusion: Boolean = false
    ) : ExperimentalInferenceOutcome()
}

/**
 * Gates experimental motion inference behind [PerDeviceAssistancePolicy] and [MotionWindowAdapter].
 * Uncalibrated `sigma_mps` is never forwarded to fusion covariance.
 */
class GatedExperimentalMotionBridge(
    private val policy: PerDeviceAssistancePolicy,
    private val adapter: MotionWindowAdapter,
    private val runtime: MotionModelRuntime = DisabledMotionModelRuntime
) : AutoCloseable {

    fun evaluateAndInfer(
        eligibility: DeviceEligibilityInput,
        currentTimeNs: Long
    ): ExperimentalInferenceOutcome {
        val decision = policy.evaluate(eligibility)
        if (decision.mode != AssistanceMode.MODEL_ASSISTED) {
            return ExperimentalInferenceOutcome.BaselineFallback(decision, decision.reasonCode.name)
        }
        if (!runtime.isReady) {
            return ExperimentalInferenceOutcome.BaselineFallback(decision, "RUNTIME_NOT_READY")
        }
        val window = when (val built = adapter.buildWindow(quantization = null)) {
            is WindowBuildResult.ReadyFloat32 -> built
            is WindowBuildResult.Invalid -> {
                return ExperimentalInferenceOutcome.BaselineFallback(decision, built.reason)
            }
            is WindowBuildResult.ReadyInt8 -> {
                return ExperimentalInferenceOutcome.BaselineFallback(decision, "UNSUPPORTED_INT8_WINDOW")
            }
        }
        if (window.flatValues.size != 1200) {
            return ExperimentalInferenceOutcome.BaselineFallback(decision, "INVALID_INPUT_TENSOR_SIZE")
        }

        val rawOutput = runCatching { runtime.inferFloat32(window.flatValues) }.getOrNull()
            ?: return ExperimentalInferenceOutcome.BaselineFallback(decision, "INFERENCE_UNAVAILABLE")
        if (rawOutput.size != 2) {
            return ExperimentalInferenceOutcome.BaselineFallback(decision, "INVALID_OUTPUT_SHAPE")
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
            is AdapterOutputResult.Accepted -> ExperimentalInferenceOutcome.ExperimentalEstimate(
                observation = decoded.observation,
                sigmaCalibratedForFusion = false
            )
            is AdapterOutputResult.Dropped -> ExperimentalInferenceOutcome.BaselineFallback(decision, decoded.reason)
        }
    }

    override fun close() {
        runtime.close()
    }
}
