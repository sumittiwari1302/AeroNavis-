package org.aeronavis.app.motion.adapter

import com.aeronavis.app.trip.assistance.DeviceEligibilityInput
import com.aeronavis.app.trip.assistance.PerDeviceAssistancePolicy
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class MotionModelRuntimeTest {

    private fun eligibleInput(modelFilePresent: Boolean = true) = DeviceEligibilityInput(
        promotedCandidateExists = true,
        deviceSupported = true,
        modelFilePresent = modelFilePresent,
        manifestValid = true,
        modelIntegrityValid = true,
        mountValid = true,
        timingValid = true,
        thermalHealthy = true
    )

    private fun fill200Samples(adapter: MotionWindowAdapter) {
        for (i in 0 until 200) {
            adapter.ingestSample(
                sample = VehicleImuSample(
                    measurementTimeNs = 1_000_000_000L + i * 10_000_000L,
                    bootEpoch = "boot-1",
                    accelMps2 = floatArrayOf(0.1f, 0.0f, 9.81f),
                    gyroRads = floatArrayOf(0.0f, 0.0f, 0.01f)
                ),
                yawResolved = true,
                mountStable = true
            )
        }
    }

    @Test
    fun missingModelOrDisabledRuntimeFallsBackToBaseline() {
        val adapter = MotionWindowAdapter()
        fill200Samples(adapter)
        val bridge = GatedExperimentalMotionBridge(
            policy = PerDeviceAssistancePolicy(),
            adapter = adapter,
            runtime = DisabledMotionModelRuntime
        )

        val missingArtifact = bridge.evaluateAndInfer(eligibleInput(modelFilePresent = false), 3_000_000_000L)
        assertTrue(missingArtifact is ExperimentalInferenceOutcome.BaselineFallback)

        val notReady = bridge.evaluateAndInfer(eligibleInput(modelFilePresent = true), 3_000_000_000L)
        assertTrue(notReady is ExperimentalInferenceOutcome.BaselineFallback)
        assertEquals("RUNTIME_NOT_READY", (notReady as ExperimentalInferenceOutcome.BaselineFallback).reason)
        bridge.close()
    }

    @Test
    fun readyRuntimeProducesExperimentalEstimateWithUncalibratedSigmaIsolated() {
        val adapter = MotionWindowAdapter()
        fill200Samples(adapter)
        var closed = false
        val fakeRuntime = object : MotionModelRuntime {
            override val isReady: Boolean = true
            override fun inferFloat32(flatValues: FloatArray): FloatArray {
                assertEquals(1200, flatValues.size)
                return floatArrayOf(1.25f, 0.45f)
            }
            override fun close() {
                closed = true
            }
        }

        val bridge = GatedExperimentalMotionBridge(PerDeviceAssistancePolicy(), adapter, fakeRuntime)
        val outcome = bridge.evaluateAndInfer(eligibleInput(), 3_000_000_000L)
        assertTrue(outcome is ExperimentalInferenceOutcome.ExperimentalEstimate)
        outcome as ExperimentalInferenceOutcome.ExperimentalEstimate
        assertFalse(outcome.sigmaCalibratedForFusion)
        assertEquals(1.25, outcome.observation.deltaVForwardMps, 1e-5)
        assertEquals(0.45, outcome.observation.sigmaMps, 1e-5)

        bridge.close()
        assertTrue(closed)
    }
}
