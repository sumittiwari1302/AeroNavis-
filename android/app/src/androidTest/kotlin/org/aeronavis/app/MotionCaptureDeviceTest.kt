package org.aeronavis.app

import android.os.Bundle
import android.os.HandlerThread
import android.os.SystemClock
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.test.platform.app.InstrumentationRegistry
import com.aeronavis.core.fusion.nominal.EnuOrigin
import com.aeronavis.core.sensors.capture.SensorCaptureAdapter
import com.aeronavis.core.sensors.health.AndroidThermalAdapter
import org.aeronavis.app.trip.estimator.ParkedCheck
import org.aeronavis.app.trip.estimator.TripEstimatorOwner
import org.aeronavis.app.trip.estimator.TripMotion
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Rule
import org.junit.Test

/** Stationary hardware check. No GPS, raw samples, or position estimates are exported. */
class MotionCaptureDeviceTest {
    @get:Rule val ui = createAndroidComposeRule<MainActivity>()

    @Test fun physicalImuPairsReachEstimator() {
        assumeTrue(InstrumentationRegistry.getArguments().getString("liveImu") == "true")
        checkCapture(1, false)
    }

    @Test fun sustainedStationaryCalibration() {
        assumeTrue(InstrumentationRegistry.getArguments().getString("stationaryImu") == "true")
        checkCapture(12, true)
    }

    private fun checkCapture(windows: Int, parked: Boolean) {
        ui.waitForIdle()
        ui.runOnIdle { ui.activity.window.addFlags(android.view.WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON) }
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        // Only an inert coordinate frame. No position or heading is supplied.
        val origin = EnuOrigin(0.0, 0.0, 0.0)
        val owner = TripEstimatorOwner("imu-check", origin)
        val motion = TripMotion(owner, origin, if (parked) SystemClock.elapsedRealtimeNanos() else null)
        val capture = SensorCaptureAdapter(instrumentation.targetContext,
            onImu = motion::accept, onRotation = motion::orientation,
            onImuUnavailable = motion::imuUnavailable)
        val thermal = AndroidThermalAdapter(instrumentation.targetContext)
        val worker = HandlerThread("ImuDeviceCheck")
        worker.start()
        try {
            capture.start(worker.looper, imuOnly = true)
            SystemClock.sleep(2000)
            var start = owner.counters.consumedImu
            var before = SystemClock.elapsedRealtimeNanos()
            repeat(windows) {
                repeat(5) {
                    SystemClock.sleep(1000)
                    motion.checkHealth(SystemClock.elapsedRealtimeNanos(), thermal.currentLevel())
                    assertTrue("Timing invalid: ${motion.status?.reasons}",
                        motion.timingValid(SystemClock.elapsedRealtimeNanos()))
                }
                val health = motion.health
                val end = SystemClock.elapsedRealtimeNanos()
                val pairs = owner.counters.consumedImu - start
                val hz = pairs * 1e9 / (end - before)
                instrumentation.sendStatus(2, Bundle().apply {
                    putString("stream", "IMU pairs=$pairs meanHz=$hz gaps=${health.gaps} drops=${health.drops}\n")
                })
                assertTrue("Measured pair rate $hz Hz", hz in 50.0..250.0)
                assertTrue("No recent pair", end - health.lastNs in 0..150_000_000L)
                assertTrue("Timeline dropped samples", health.drops == 0L)
                assertFalse(motion.mounted)
                assertFalse(owner.uiPoseFlow.value.authorizesExactManeuver)
                if (parked) {
                    assertEquals(0L, health.gaps)
                    assertEquals(ParkedCheck.READY, motion.parkedCheck)
                }
                start += pairs
                before = end
            }
        } finally {
            capture.stop()
            motion.stop()
            worker.quitSafely()
            worker.join(2000)
        }
        assertFalse(worker.isAlive)
    }
}
