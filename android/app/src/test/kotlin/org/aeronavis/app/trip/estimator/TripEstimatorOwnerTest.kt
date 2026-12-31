package org.aeronavis.app.trip.estimator

import com.aeronavis.core.fusion.measurements.GnssCandidate
import com.aeronavis.core.fusion.nominal.EnuOrigin
import com.aeronavis.core.navigation.quality.FixQualityState
import com.aeronavis.core.sensors.capture.CapturedImuSample
import com.aeronavis.core.sensors.capture.ImuSource
import com.aeronavis.core.sensors.health.HealthEvent
import com.aeronavis.core.sensors.health.HealthReason
import com.aeronavis.core.sensors.health.ThermalLevel
import com.aeronavis.core.sensors.health.TrackingValidity
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class TripEstimatorOwnerTest {
    private val origin = EnuOrigin(28.6139, 77.2090, 216.0)
    private val s = 1_000_000_000L
    private val ms = 1_000_000L

    private fun gnss(session: String, epoch: String, tNs: Long, e: Double, n: Double, accM: Double = 4.0) =
        EstimatorEvent.GnssFix(
            sessionId = session,
            bootEpoch = epoch,
            measurementTimeNs = tNs,
            candidate = GnssCandidate(
                observationTimeNs = tNs,
                posEnu = doubleArrayOf(e, n),
                horizAccuracyM = accM,
                speedMps = 5.0,
                courseRad = 0.0
            )
        )

    private fun imu(
        session: String,
        epoch: String,
        tNs: Long,
        ax: Double = 0.0,
        ay: Double = 0.0,
        az: Double = 9.80665,
        gz: Double = 0.0,
        yawResolved: Boolean = true,
        mountStable: Boolean = true
    ) = EstimatorEvent.ImuPair(
        sessionId = session,
        bootEpoch = epoch,
        measurementTimeNs = tNs,
        accelMps2 = doubleArrayOf(ax, ay, az),
        gyroRadPerSec = doubleArrayOf(0.0, 0.0, gz),
        yawResolved = yawResolved,
        mountStable = mountStable
    )

    @Test
    fun fusedCarTraceAccountsForEveryEventAndProducesFiniteBounds() {
        val owner = TripEstimatorOwner("trip-1", origin, alignedAtStart = true)
        val seed = owner.processEvent(gnss("trip-1", "boot-1", 10 * s, 0.0, 0.0))
        assertTrue(seed.poseValid)
        assertEquals(EstimatorMode.FUSED_CAR, seed.mode)
        assertFalse(seed.optionalAssistanceEnabled)
        assertTrue(EstimatorReason.ASSISTANCE_DISABLED in seed.reasonCodes)

        var t = 10 * s
        repeat(50) {
            t += 10 * ms
            val p = owner.processEvent(imu("trip-1", "boot-1", t))
            assertTrue(p.poseValid)
            assertTrue(p.positionEnu!!.all { it.isFinite() })
            assertTrue(p.velocityEnu!!.all { it.isFinite() })
            assertNotNull(p.horizontalBoundM)
            assertTrue(p.horizontalBoundM!! > 0.0 && p.horizontalBoundM!!.isFinite())
        }
        val finalFix = owner.processEvent(gnss("trip-1", "boot-1", t + 10 * ms, 0.0, 2.5))
        assertTrue(finalFix.authorizesExactManeuver)
        assertEquals(FixQualityState.GOOD, finalFix.fixQuality)

        val c = owner.counters
        assertTrue("Expected all events accounted: $c", c.allEventsAccounted)
        assertEquals(52L, c.totalSubmitted)
        assertEquals(50L, c.consumedImu)
        assertEquals(2L, c.consumedGnss)
        assertEquals(2L, c.acceptedGnss)
        assertEquals(50L, c.nhcApplied)
    }

    @Test
    fun slowUiConsumerNeverDropsEstimatorSamples() = runBlocking {
        val owner = TripEstimatorOwner("trip-ui", origin, alignedAtStart = true)
        val uiObserved = mutableListOf<Long>()
        val collector = launch {
            owner.uiPoseFlow.collect { pose ->
                uiObserved.add(pose.version)
                delay(15) // simulate slow/stalled UI consumer
            }
        }

        owner.processEvent(gnss("trip-ui", "boot-1", 10 * s, 0.0, 0.0))
        repeat(199) { i ->
            owner.processEvent(imu("trip-ui", "boot-1", 10 * s + (i + 1) * 10 * ms))
        }
        delay(40)
        collector.cancel()

        val c = owner.counters
        assertEquals(200L, c.totalSubmitted)
        assertTrue(c.allEventsAccounted)
        assertEquals(199L, c.consumedImu)
        assertEquals(1L, c.consumedGnss)
        // UI stream conflates safely: observed fewer updates than submitted, latest version present.
        assertTrue(uiObserved.size < 200)
        assertEquals(200L, owner.uiPoseFlow.value.version)
    }

    @Test
    fun staleSessionRejectedAndBootEpochChangeResetsSafely() {
        val owner = TripEstimatorOwner("trip-active", origin, alignedAtStart = true)
        owner.processEvent(gnss("trip-active", "boot-1", 10 * s, 0.0, 0.0))
        val afterStale = owner.processEvent(gnss("trip-old", "boot-1", 11 * s, 500.0, 500.0))
        assertEquals(1L, owner.counters.rejectedStaleSession)
        assertEquals(0.0, afterStale.positionEnu!![0], 1e-6)

        val reset = owner.processEvent(imu("trip-active", "boot-2", 1 * s))
        assertEquals(EstimatorMode.RESET_REQUIRED, reset.mode)
        assertFalse(reset.poseValid)
        assertFalse(reset.authorizesExactManeuver)
        assertNull(reset.positionEnu)
        assertEquals(1L, owner.counters.epochResets)
        assertTrue(EstimatorReason.BOOT_EPOCH_RESET in reset.reasonCodes)
        assertTrue(owner.counters.allEventsAccounted)
    }

    @Test
    fun satelliteOnlyModeWhenHealthInvalidAndMountLoss() {
        val owner = TripEstimatorOwner("trip-sat", origin, alignedAtStart = true)
        owner.processEvent(gnss("trip-sat", "boot-1", 10 * s, 10.0, 20.0))
        val badHealth = HealthEvent(
            timestampNs = 10 * s + 50 * ms,
            thermalLevel = ThermalLevel.SEVERE,
            targetRenderFps = 15,
            renderingDegraded = true,
            optionalInferenceSuspended = true,
            trackingValidity = TrackingValidity.INVALID_STALLED,
            trackingInvalid = true,
            accelAgeNs = 150 * ms,
            gyroAgeNs = 150 * ms,
            accelRateHz = null,
            gyroRateHz = null,
            captureOverflowDelta = 0L,
            timelineOverflowDelta = 0L,
            timelineGapDelta = 0L,
            reasons = setOf(HealthReason.GYRO_STALLED, HealthReason.THERMAL_SEVERE_OR_HIGHER)
        )
        val degraded = owner.processEvent(EstimatorEvent.HealthUpdate("trip-sat", "boot-1", 10 * s + 50 * ms, badHealth))
        assertEquals(EstimatorMode.SATELLITE_ONLY, degraded.mode)
        assertTrue(EstimatorReason.THERMAL_OR_HEALTH_INVALID in degraded.reasonCodes)
        assertFalse(EstimatorReason.HEALTHY_FUSED in degraded.reasonCodes)
        assertTrue(EstimatorReason.HEALTHY_SATELLITE_ONLY in degraded.reasonCodes)

        // IMU event arrives while health invalid — must NOT propagate inertially.
        val posBefore = degraded.positionEnu!!.copyOf()
        val ignoredImu = owner.processEvent(imu("trip-sat", "boot-1", 10 * s + 60 * ms, ax = 25.0))
        assertEquals(EstimatorMode.SATELLITE_ONLY, ignoredImu.mode)
        assertEquals(posBefore[0], ignoredImu.positionEnu!![0], 1e-9)

        // Fresh GNSS still updates safely in SATELLITE_ONLY mode
        val satFix = owner.processEvent(gnss("trip-sat", "boot-1", 11 * s, 15.0, 25.0))
        assertEquals(EstimatorMode.SATELLITE_ONLY, satFix.mode)
        assertTrue(satFix.poseValid)
        assertEquals(15.0, satFix.positionEnu!![0], 1e-6)

        // Mount loss emits MOUNT_OR_ALIGNMENT_LOST and stays safe
        val mountLost = owner.processEvent(
            EstimatorEvent.MountStatus("trip-sat", "boot-1", 11 * s + 10 * ms, yawResolved = false, mountStable = false)
        )
        assertTrue(EstimatorReason.MOUNT_OR_ALIGNMENT_LOST in mountLost.reasonCodes)
        assertEquals(1L, owner.counters.mountLossEvents)
        assertTrue(owner.counters.allEventsAccounted)
    }

    @Test
    fun sensorGapNonFiniteAndMahalanobisSpikeFailClosed() {
        val owner = TripEstimatorOwner("trip-guard", origin, alignedAtStart = true)
        owner.processEvent(gnss("trip-guard", "boot-1", 10 * s, 0.0, 0.0))

        // Huge GNSS multipath jump -> Mahalanobis rejected, pose stays safe
        val spike = owner.processEvent(gnss("trip-guard", "boot-1", 10 * s + 10 * ms, 200.0, 200.0, accM = 2.0))
        assertEquals(1L, owner.counters.rejectedGnss)
        assertTrue(EstimatorReason.MAHALANOBIS_REJECTED in spike.reasonCodes)
        assertFalse(EstimatorReason.HEALTHY_FUSED in spike.reasonCodes)
        assertTrue(spike.positionEnu!![0] < 5.0)

        // Sensor gap resets safely and blocks exact maneuvers
        val afterGap = owner.processEvent(EstimatorEvent.Gap("trip-guard", "boot-1", 12 * s, gapNs = 2_000_000_000L))
        assertFalse(afterGap.poseValid)
        assertFalse(afterGap.authorizesExactManeuver)
        assertEquals(1L, owner.counters.gapResets)

        // Re-seed then inject NaN IMU -> fails closed immediately
        owner.processEvent(gnss("trip-guard", "boot-1", 13 * s, 1.0, 1.0))
        val afterNan = owner.processEvent(imu("trip-guard", "boot-1", 13 * s + 10 * ms, ax = Double.NaN))
        assertFalse(afterNan.poseValid)
        assertFalse(afterNan.authorizesExactManeuver)
        assertEquals(1L, owner.counters.nonFiniteResets)
        assertTrue(EstimatorReason.NON_FINITE_GUARD in afterNan.reasonCodes)
        assertTrue(owner.counters.allEventsAccounted)
    }

    @Test fun satelliteRejectsTeleportAndDuplicateWhileRealPairsReachOwner() {
        val owner = TripEstimatorOwner("live",origin)
        val seed = owner.processEvent(gnss("live","live",s,0.0,0.0))
        val motion = TripMotion(owner,origin)
        motion.anchor(seed,0.0)
        motion.orientation(s,doubleArrayOf(1.0,0.0,0.0,0.0))
        for (i in 1..70) {
            val t = s + i*10*ms
            for (source in com.aeronavis.core.sensors.capture.ImuSource.entries) {
                val v = if (source.name == "ACCEL") floatArrayOf(0f,0f,9.80665f) else FloatArray(3)
                motion.accept(com.aeronavis.core.sensors.capture.CapturedImuSample(source,t,t,v,3))
            }
        }
        assertEquals(100,motion.health.pairHz)
        assertTrue(motion.health.predictions > 50)
        val delayed = owner.observe(gnss("live","live",s + 620 * ms,1.0,0.0).candidate) { s + 680 * ms }
        assertEquals(FixQualityState.GOOD,delayed.fixQuality)
        motion.checkHealth(s + 700 * ms, com.aeronavis.core.sensors.health.ThermalLevel.CRITICAL)
        assertTrue(motion.status!!.trackingInvalid)
        assertEquals(100.0,motion.status!!.gyroRateHz!!,0.1)
        assertTrue(owner.counters.consumedImu > 50)
        owner.processEvent(gnss("live","live",s,0.0,0.0))
        val spike = owner.processEvent(gnss("live","live",2*s,300.0,0.0))
        assertFalse(spike.authorizesExactManeuver)
        assertEquals(1.0,spike.positionEnu!![0],0.0)
        assertEquals(2L,owner.counters.rejectedGnss)
    }

    @Test fun interruptionCountsOnceAndAnUnreliableBurstCannotRestoreCadence() {
        val owner = TripEstimatorOwner("cadence", origin)
        val motion = TripMotion(owner, origin)
        fun pair(i: Int, accuracy: Int = 3) {
            val t = s + i * 10 * ms
            for (source in ImuSource.entries) {
                motion.accept(CapturedImuSample(source, t, t, FloatArray(3), accuracy))
            }
        }
        for (i in 0..30) pair(i)
        for (i in 61..80) pair(i)
        assertEquals(1L, motion.health.gaps)
        assertEquals(100, motion.health.pairHz)
        for (i in 81..90) pair(i, 0)
        assertEquals(2L, motion.health.gaps)
        assertEquals(0, motion.health.pairHz)
        // Five pairs are still inside the ordering buffer from before the failure.
        pair(91)
        assertEquals(0, motion.health.pairHz)
        for (i in 92..110) pair(i)
        assertEquals(2L, motion.health.gaps)
        assertEquals(100, motion.health.pairHz)
    }

    @Test fun staleSatellitePoseCannotBePublishedAsValidByALaterImuPair() {
        val owner = TripEstimatorOwner("stale", origin)
        owner.processEvent(gnss("stale", "boot", s, 0.0, 0.0))
        val expired = owner.processEvent(imu("stale", "boot", 4*s, yawResolved = false, mountStable = false))
        assertEquals(FixQualityState.OUTAGE, expired.fixQuality)
        assertFalse(expired.poseValid)
        assertFalse(expired.authorizesExactManeuver)
        assertNull(expired.positionEnu)
    }

    @Test fun northboundSeedDoesNotTreatForwardSpeedAsSidewaysDrift() {
        val owner = TripEstimatorOwner("north", origin, alignedAtStart = true)
        owner.processEvent(gnss("north", "boot", s, 0.0, 0.0))
        var pose = owner.uiPoseFlow.value
        repeat(50) { i ->
            pose = owner.processEvent(imu("north", "boot", s + (i + 1) * 10 * ms))
        }
        assertEquals(5.0, pose.velocityEnu!![1], 1e-6)
        assertEquals(2.5, pose.positionEnu!![1], 1e-6)
        assertEquals(0.0, pose.positionEnu!![0], 1e-6)
        assertEquals(50L, owner.counters.nhcApplied)
    }

    @Test
    fun alignedMountWaitsForMovingCourseBeforeUsingVehicleConstraints() {
        val seed = gnss("wait", "boot", s, 0.0, 0.0)
        for (fix in listOf(seed.candidate.copy(courseRad = null), seed.candidate.copy(speedMps = 0.2))) {
            val owner = TripEstimatorOwner("wait", origin, alignedAtStart = true)
            assertEquals(EstimatorMode.SATELLITE_ONLY, owner.processEvent(seed.copy(candidate = fix)).mode)
            val sample = owner.processEvent(imu("wait", "boot", s + 10 * ms))
            assertFalse(sample.mode == EstimatorMode.FUSED_CAR)
            val moving = owner.processEvent(gnss("wait", "boot", 2 * s, 0.0, 5.0))
            assertEquals(EstimatorMode.FUSED_CAR, moving.mode)
        }
    }

    @Test fun delayedGnssCannotRewindFusedPositionOrCountAsRecoveryEvidence() {
        val owner = TripEstimatorOwner("lag", origin, alignedAtStart = true)
        owner.processEvent(gnss("lag", "lag", s, 0.0, 0.0))
        val prior = owner.processEvent(imu("lag", "lag", s + 50 * ms))
        val delayed = gnss("lag", "lag", s + 20 * ms, 10.0, 0.0).candidate
        val blocked = owner.observe(delayed) { s + 80 * ms }
        assertFalse(blocked.authorizesExactManeuver)
        assertTrue(requireNotNull(prior.positionEnu).contentEquals(blocked.positionEnu))
        assertEquals(1L, owner.counters.acceptedGnss)
        assertEquals(1L, owner.counters.rejectedGnss)
        val next = owner.observe(gnss("lag", "lag", s + 90 * ms, 0.0, 0.45).candidate) { s + 100 * ms }
        assertEquals(2L, owner.counters.acceptedGnss)
        assertEquals(EstimatorMode.FUSED_CAR, next.mode)
    }

    @Test fun callbackSpikesAndDelayedFixesCannotEstablishMount() {
        val q = doubleArrayOf(1.0, 0.0, 0.0, 0.0)
        for (delay in listOf(0L, 150 * ms)) {
            val frame = MountedFrame(doubleArrayOf(0.0, 0.0, 1.0), DoubleArray(3))
            for (i in 0..500) {
                val time = s + i * 10 * ms
                val y = if (delay > 0 || i % 100 == 0) 1.0 else 0.0
                frame.pair(time, doubleArrayOf(0.0, y, 9.80665), DoubleArray(3), q)
                if (i % 100 == 0) frame.observe(time + delay, 3.0 + i / 100.0, 0.0, 0.0)
                assertFalse(frame.aligned)
            }
        }
    }

    @Test
    fun mountedPairsRequireIndependentForwardFixesThenRevokeOnTilt() {
        val owner = TripEstimatorOwner("mounted", origin)
        val motion = TripMotion(owner, origin, parkedAtNs = s)
        // Vehicle faces north along phone +Y. A stationary gyro has a known offset.
        for (i in 0..1210) {
            val t = s + i * 10 * ms
            val q = if (i < 1200) doubleArrayOf(1.0, 0.0, 0.0, 0.0)
                else doubleArrayOf(0.8, 0.6, 0.0, 0.0)
            motion.orientation(t, q)
            val acceleration = if (i > 600) 1f else 0f
            motion.accept(CapturedImuSample(ImuSource.GYRO, t, t, floatArrayOf(0f, 0f, 0.01f), 3))
            motion.accept(CapturedImuSample(ImuSource.ACCEL, t, t, floatArrayOf(0f, acceleration, 9.80665f), 3))
            if (i % 100 == 0 && i > 0) {
                motion.checkHealth(t, ThermalLevel.NONE)
                if (i in 600..1100) {
                    val dt = (i - 600) / 100.0
                    val speed = 3.0 + dt
                    val c = GnssCandidate(t, doubleArrayOf(0.0, 3*dt + dt*dt/2), 2.0, speed, 0.0)
                    val pose = owner.observe(c) { t }
                    motion.anchor(pose, 0.0, speed, 0.0)
                    assertEquals("mount at $i", i >= 900, motion.mounted)
                    if (i >= 1000) assertEquals(EstimatorMode.FUSED_CAR, pose.mode)
                }
            }
            if (i == 1090) {
                val pose = owner.uiPoseFlow.value
                assertEquals(EstimatorMode.FUSED_CAR, pose.mode)
                assertTrue(requireNotNull(pose.velocityEnu)[1] > 7.5)
                assertEquals(0.0, requireNotNull(pose.velocityEnu)[0], 0.05)
            }
        }
        assertFalse(motion.mounted)
        assertEquals(EstimatorMode.SATELLITE_ONLY, owner.uiPoseFlow.value.mode)
    }

    @Test
    fun parkedCheckUsesOrderedPairsWithoutGrantingVehicleAlignment() {
        val owner = TripEstimatorOwner("park", origin)
        val motion = TripMotion(owner, origin, parkedAtNs = s)
        fun feed(i: Int) {
            val time = s + i * 10 * ms
            motion.accept(CapturedImuSample(ImuSource.GYRO, time, time, floatArrayOf(0f, 0f, 0.01f), 3))
            motion.accept(CapturedImuSample(ImuSource.ACCEL, time, time, floatArrayOf(0f, 0f, 9.80665f), 3))
        }
        for (i in 0..490) {
            feed(i)
            if (i > 0 && i % 100 == 0) motion.checkHealth(s + i * 10 * ms, ThermalLevel.NONE)
        }
        assertEquals(ParkedCheck.COLLECTING, motion.parkedCheck)
        for (i in 491..520) feed(i)
        assertEquals(ParkedCheck.READY, motion.parkedCheck)
        val seed = owner.processEvent(gnss("park", "park", 7 * s, 0.0, 0.0))
        motion.anchor(seed, 0.0)
        motion.orientation(7 * s, doubleArrayOf(1.0, 0.0, 0.0, 0.0))
        for (i in 521..615) feed(i)
        assertTrue(motion.health.predictions > 0)
        assertEquals(0.01, motion.diagnosticBiasRadPerSec()!![2], 1e-7)
        assertEquals(EstimatorMode.SATELLITE_ONLY, owner.uiPoseFlow.value.mode)
        assertEquals(0L, owner.counters.nhcApplied)
        val t = 8 * s
        motion.accept(CapturedImuSample(ImuSource.GYRO, t, t, FloatArray(3), 0))
        assertEquals(ParkedCheck.REJECTED, motion.parkedCheck)
        assertNull(motion.diagnosticBiasRadPerSec())
    }

    @Test
    fun parkedCheckRequiresFreshConsentAndRejectsMovementOrInterruption() {
        val owner = TripEstimatorOwner("park", origin)
        assertEquals(ParkedCheck.OFF, TripMotion(owner, origin).parkedCheck)
        val moving = TripMotion(owner, origin, s)
        moving.reportSpeed(2.0)
        assertEquals(ParkedCheck.REJECTED, moving.parkedCheck)
        val stale = TripMotion(owner, origin, s)
        stale.accept(CapturedImuSample(ImuSource.ACCEL, 20 * s, 20 * s, FloatArray(3), 3))
        assertEquals(ParkedCheck.REJECTED, stale.parkedCheck)
        val stopped = TripMotion(owner, origin, s)
        stopped.stop()
        stopped.accept(CapturedImuSample(ImuSource.GYRO, s, s, FloatArray(3), 3))
        stopped.checkHealth(2 * s, ThermalLevel.NONE)
        assertEquals(ParkedCheck.REJECTED, stopped.parkedCheck)
        assertNull(stopped.status)
        val stalled = TripMotion(owner, origin, s)
        stalled.checkHealth(2 * s, ThermalLevel.NONE)
        assertEquals(ParkedCheck.REJECTED, stalled.parkedCheck)
    }
}
