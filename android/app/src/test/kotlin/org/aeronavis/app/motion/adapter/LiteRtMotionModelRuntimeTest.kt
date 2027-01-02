package org.aeronavis.app.motion.adapter

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Test

class LiteRtMotionModelRuntimeTest {
    @Test
    fun uninitializedRuntimeFailsClosedAndRejectsInvalidWindows() {
        val runtime = LiteRtMotionModelRuntime()
        assertEquals(LiteRtRuntimeState.DISABLED, runtime.state)
        assertNull(runtime.infer(FloatArray(200 * 6)))
        assertNull(runtime.infer(FloatArray(10)))
        val nonFinite = FloatArray(200 * 6) { if (it == 0) Float.NaN else 0f }
        assertNull(runtime.infer(nonFinite))
    }

    @Test
    fun inferenceResultMarksSigmaUncalibratedForFusion() {
        val result = MotionInferenceResult(deltaVForwardMps = 0.5f, rawSigmaMps = 0.05f)
        assertFalse(result.sigmaCalibratedForFusion)
    }

    @Test
    fun closeIsIdempotentAndResetsStateToDisabled() {
        val runtime = LiteRtMotionModelRuntime()
        runtime.close()
        runtime.close()
        assertEquals(LiteRtRuntimeState.DISABLED, runtime.state)
        assertNull(runtime.infer(FloatArray(200 * 6) { Float.NaN }))
    }
}
