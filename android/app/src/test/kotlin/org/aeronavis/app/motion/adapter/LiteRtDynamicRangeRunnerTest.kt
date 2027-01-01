package org.aeronavis.app.motion.adapter

import com.aeronavis.app.trip.assistance.DeviceEligibilityInput
import com.aeronavis.app.trip.assistance.PerDeviceAssistancePolicy
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.tensorflow.lite.DataType

class LiteRtDynamicRangeRunnerTest {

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

    private fun fillWindow(adapter: MotionWindowAdapter) {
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
    fun tensorSpecAcceptsFloat32DynamicRangeAndRejectsFullInt8Io() {
        assertTrue(DynamicRangeTensorSpec.validateInputTensor(intArrayOf(1, 200, 6), DataType.FLOAT32))
        assertTrue(DynamicRangeTensorSpec.validateOutputTensor(intArrayOf(1, 2), DataType.FLOAT32))
        assertFalse(DynamicRangeTensorSpec.validateInputTensor(intArrayOf(1, 200, 6), DataType.INT8))
        assertFalse(DynamicRangeTensorSpec.validateOutputTensor(intArrayOf(1, 2), DataType.INT8))
        assertFalse(DynamicRangeTensorSpec.validateInputTensor(intArrayOf(1, 20, 6), DataType.FLOAT32))
    }

    @Test
    fun unreadyBackendAndOutOfBoundsOutputsFallBackToBaseline() {
        val adapter = MotionWindowAdapter()
        fillWindow(adapter)

        val unreadyBackend = object : DynamicRangeInferenceBackend {
            override val isLoaded: Boolean = false
            override fun runFloat32(flatValues: FloatArray): FloatArray? = null
            override fun close() = Unit
        }
        val unreadySession = DynamicRangeTcnSession(PerDeviceAssistancePolicy(), adapter, unreadyBackend)
        val unreadyResult = unreadySession.step(eligibleInput(), 3_000_000_000L)
        assertTrue(unreadyResult is DynamicRangeStepResult.BaselineOnly)
        assertEquals("MODEL_NOT_LOADED", (unreadyResult as DynamicRangeStepResult.BaselineOnly).reason)

        val invalidOutBackend = object : DynamicRangeInferenceBackend {
            override val isLoaded: Boolean = true
            override fun runFloat32(flatValues: FloatArray): FloatArray = floatArrayOf(Float.NaN, 0.5f)
            override fun close() = Unit
        }
        val invalidSession = DynamicRangeTcnSession(PerDeviceAssistancePolicy(), adapter, invalidOutBackend)
        val invalidResult = invalidSession.step(eligibleInput(), 3_000_000_000L)
        assertTrue(invalidResult is DynamicRangeStepResult.BaselineOnly)
        assertEquals("NON_FINITE_OUTPUT", (invalidResult as DynamicRangeStepResult.BaselineOnly).reason)
    }

    @Test
    fun validDynamicRangeInferenceIsolatesSigmaAndClosesCleanly() {
        val adapter = MotionWindowAdapter()
        fillWindow(adapter)
        var closed = false

        val backend = object : DynamicRangeInferenceBackend {
            override val isLoaded: Boolean = true
            override fun runFloat32(flatValues: FloatArray): FloatArray {
                assertEquals(1200, flatValues.size)
                return floatArrayOf(1.15f, 0.42f)
            }
            override fun close() {
                closed = true
            }
        }
        val session = DynamicRangeTcnSession(PerDeviceAssistancePolicy(), adapter, backend)
        val result = session.step(eligibleInput(), 3_000_000_000L)
        assertTrue(result is DynamicRangeStepResult.ExperimentalPrediction)
        result as DynamicRangeStepResult.ExperimentalPrediction
        assertFalse(result.sigmaCalibratedForFusion)
        assertEquals(1.15, result.observation.deltaVForwardMps, 1e-5)
        assertEquals(0.42, result.observation.sigmaMps, 1e-5)

        session.close()
        assertTrue(closed)
    }
}
