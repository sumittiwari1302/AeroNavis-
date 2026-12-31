package org.aeronavis.app.trip.estimator

import com.aeronavis.core.fusion.car.CarConstraintGateInput
import com.aeronavis.core.fusion.car.CarConstraintResult
import com.aeronavis.core.fusion.car.CarMotionConstraint
import com.aeronavis.core.fusion.confidence.CalibrationProfile
import com.aeronavis.core.fusion.confidence.HorizontalBoundResult
import com.aeronavis.core.fusion.confidence.HorizontalConfidenceCalculator
import com.aeronavis.core.fusion.confidence.HorizontalCovariance2x2
import com.aeronavis.core.fusion.covariance.CovarianceMatrix15
import com.aeronavis.core.fusion.covariance.CovarianceValidationResult
import com.aeronavis.core.fusion.covariance.ErrorStateCovariance
import com.aeronavis.core.fusion.measurements.GnssMeasurementFuser
import com.aeronavis.core.fusion.nominal.EnuOrigin
import com.aeronavis.core.fusion.nominal.NominalPosePropagator
import com.aeronavis.core.fusion.nominal.NominalState
import com.aeronavis.core.navigation.quality.FixQualityState
import com.aeronavis.core.navigation.quality.GnssQualityStateMachine
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlin.math.sqrt

/**
 * Single estimator owner for one active trip session.
 *
 * Connects ordered sensor events, alignment/mount gating, GNSS quality,
 * ES-EKF prediction/correction, conditional Car NHC, horizontal bounds,
 * and health state (#47). Mapping, persistence, and optional ML stay outside.
 *
 * Only [uiPoseFlow] is conflated (via StateFlow); [processEvent] accounts for
 * every submitted event synchronously without silent drops.
 */
class TripEstimatorOwner(
    val sessionId: String,
    private val origin: EnuOrigin,
    private val maxImuGapNs: Long = 100_000_000L, // 100 ms
    private val propagator: NominalPosePropagator = NominalPosePropagator(),
    private val gnssFuser: GnssMeasurementFuser = GnssMeasurementFuser(),
    private val calibrationProfile: CalibrationProfile = CalibrationProfile("default", "baseline", 1.0, true),
    private val optionalAssistanceEnabled: Boolean = false,
    alignedAtStart: Boolean = false
) {
    private var versionSeq = 0L
    private var currentBootEpoch: String? = null
    private var nominalState: NominalState? = null
    private var covariance: CovarianceMatrix15 = defaultCovariance()
    private var qualityMachine = GnssQualityStateMachine()

    private var lastObservationNs = -1L
    private var healthTrackingInvalid = false
    private var mountStable = alignedAtStart
    private var yawResolved = alignedAtStart
    // Vehicle-to-ENU heading and phone-to-vehicle mounting are separate requirements.
    private var headingInitialized = false
    private var latestReasons = linkedSetOf(EstimatorReason.NO_GNSS_FIX)

    @Volatile var counters = EstimatorCounters()
        private set

    private val uiFlow = MutableStateFlow(
        PublishedPose(
            version = 0L,
            sessionId = sessionId,
            bootEpoch = "",
            timestampNs = 0L,
            mode = EstimatorMode.UNINITIALIZED,
            poseValid = false,
            authorizesExactManeuver = false,
            fixQuality = FixQualityState.WAITING,
            reasonCodes = setOf(EstimatorReason.NO_GNSS_FIX, EstimatorReason.ASSISTANCE_DISABLED),
            optionalAssistanceEnabled = optionalAssistanceEnabled
        )
    )
    /** Conflated UI stream: a slow UI collector never drops estimator samples. */
    val uiPoseFlow: StateFlow<PublishedPose> = uiFlow.asStateFlow()

    // Read callback age under the same lock as worker updates. The measurement time
    // remains in the candidate. The filter clock also advances during a GNSS outage.
    @Synchronized
    fun observe(candidate: com.aeronavis.core.fusion.measurements.GnssCandidate, now: () -> Long): PublishedPose =
        processEvent(EstimatorEvent.GnssFix(sessionId, sessionId, now(), candidate))

    /** A weak fix is quality evidence only. Never seed or correct position from it. */
    @Synchronized
    fun rejectWeakFix(time: Long, accuracy: Double, now: () -> Long) {
        val at = now()
        if (time <= lastObservationNs || time > at) return
        lastObservationNs = time
        qualityMachine.onObservation(at, time, acceptedByGate = false, horizAccuracyM = accuracy)
        publish(at, EstimatorMode.PAUSED_UNSAFE, poseValid = false, boundM = null)
    }

    /** Expire the published pose even when both sensor streams stop. */
    @Synchronized
    fun tick(nowNs: Long) {
        val quality = qualityMachine.tick(nowNs).state
        val current = uiFlow.value
        // A live inertial stream can cross the outage deadline before the watchdog.
        // Recheck the propagation clock even when quality has already changed.
        val stalled = nominalState?.let { nowNs - it.timestampNs > maxImuGapNs } == true
        if (quality == FixQualityState.OUTAGE &&
            (current.fixQuality != quality || (current.poseValid && stalled))
        ) {
            publish(nowNs, EstimatorMode.PAUSED_UNSAFE, poseValid = false, boundM = null)
        }
    }

    @Synchronized
    fun processEvent(event: EstimatorEvent): PublishedPose {
        counters = counters.copy(totalSubmitted = counters.totalSubmitted + 1)

        // 1. Reject messages belonging to old/foreign sessions immediately.
        if (event.sessionId != sessionId) {
            counters = counters.copy(rejectedStaleSession = counters.rejectedStaleSession + 1)
            return uiFlow.value
        }

        // 2. Detect reboot / boot-epoch transition and fail-closed reset.
        val prevEpoch = currentBootEpoch
        if (event is EstimatorEvent.EpochReset || (prevEpoch != null && prevEpoch != event.bootEpoch)) {
            currentBootEpoch = event.bootEpoch
            resetFilterState(EstimatorReason.BOOT_EPOCH_RESET)
            counters = counters.copy(epochResets = counters.epochResets + 1)
            return publish(
                timestampNs = event.measurementTimeNs,
                mode = EstimatorMode.RESET_REQUIRED,
                poseValid = false,
                boundM = null
            )
        }
        currentBootEpoch = event.bootEpoch

        return when (event) {
            is EstimatorEvent.Gap -> handleGap(event)
            is EstimatorEvent.HealthUpdate -> handleHealth(event)
            is EstimatorEvent.MountStatus -> handleMount(event)
            is EstimatorEvent.ImuPair -> handleImu(event)
            is EstimatorEvent.GnssFix -> handleGnss(event)
            is EstimatorEvent.EpochReset -> uiFlow.value // handled above
        }
    }

    private fun handleGap(event: EstimatorEvent.Gap): PublishedPose {
        resetFilterState(EstimatorReason.SENSOR_GAP)
        counters = counters.copy(gapResets = counters.gapResets + 1)
        return publish(
            timestampNs = event.measurementTimeNs,
            mode = EstimatorMode.PAUSED_UNSAFE,
            poseValid = false,
            boundM = null
        )
    }

    private fun handleHealth(event: EstimatorEvent.HealthUpdate): PublishedPose {
        counters = counters.copy(consumedHealth = counters.consumedHealth + 1)
        healthTrackingInvalid = event.event.trackingInvalid
        if (healthTrackingInvalid) {
            headingInitialized = false
            latestReasons.add(EstimatorReason.THERMAL_OR_HEALTH_INVALID)
            latestReasons.add(EstimatorReason.IMU_UNAVAILABLE_OR_UNRELIABLE)
        } else {
            latestReasons.remove(EstimatorReason.THERMAL_OR_HEALTH_INVALID)
            if (mountStable && yawResolved) {
                latestReasons.remove(EstimatorReason.IMU_UNAVAILABLE_OR_UNRELIABLE)
            }
        }
        val state = nominalState
        val mode = when {
            state == null -> EstimatorMode.UNINITIALIZED
            healthTrackingInvalid && qualityMachine.currentStatus().state == FixQualityState.GOOD ->
                EstimatorMode.SATELLITE_ONLY
            healthTrackingInvalid -> EstimatorMode.PAUSED_UNSAFE
            mountStable && yawResolved && headingInitialized -> EstimatorMode.FUSED_CAR
            else -> EstimatorMode.SATELLITE_ONLY
        }
        val poseValid = state != null && mode != EstimatorMode.PAUSED_UNSAFE && mode != EstimatorMode.RESET_REQUIRED
        val bound = if (poseValid) computeBoundM() else null
        return publish(event.measurementTimeNs, mode, poseValid, bound)
    }

    private fun handleMount(event: EstimatorEvent.MountStatus): PublishedPose {
        counters = counters.copy(consumedMount = counters.consumedMount + 1)
        val lost = (mountStable && !event.mountStable) || (yawResolved && !event.yawResolved)
        mountStable = event.mountStable
        yawResolved = event.yawResolved
        if (lost || !mountStable || !yawResolved) {
            headingInitialized = false
            counters = counters.copy(mountLossEvents = counters.mountLossEvents + 1)
            latestReasons.add(EstimatorReason.MOUNT_OR_ALIGNMENT_LOST)
        } else {
            latestReasons.remove(EstimatorReason.MOUNT_OR_ALIGNMENT_LOST)
        }
        val state = nominalState
        val mode = when {
            state == null -> EstimatorMode.UNINITIALIZED
            !mountStable || !yawResolved -> {
                if (qualityMachine.currentStatus().state == FixQualityState.GOOD) EstimatorMode.SATELLITE_ONLY
                else EstimatorMode.PAUSED_UNSAFE
            }
            healthTrackingInvalid || !headingInitialized -> EstimatorMode.SATELLITE_ONLY
            else -> EstimatorMode.FUSED_CAR
        }
        val poseValid = state != null && mode != EstimatorMode.PAUSED_UNSAFE && mode != EstimatorMode.RESET_REQUIRED
        val bound = if (poseValid) computeBoundM() else null
        return publish(event.measurementTimeNs, mode, poseValid, bound)
    }

    private fun handleImu(event: EstimatorEvent.ImuPair): PublishedPose {
        if (event.accelMps2.size != 3 || event.gyroRadPerSec.size != 3 ||
            event.accelMps2.any { !it.isFinite() } || event.gyroRadPerSec.any { !it.isFinite() }
        ) {
            resetFilterState(EstimatorReason.NON_FINITE_GUARD)
            counters = counters.copy(nonFiniteResets = counters.nonFiniteResets + 1)
            return publish(event.measurementTimeNs, EstimatorMode.PAUSED_UNSAFE, poseValid = false, boundM = null)
        }

        val state = nominalState
        // Do not propagate inertially without GNSS seed, healthy IMU, or stable alignment.
        val alignmentOk = mountStable && yawResolved && event.mountStable && event.yawResolved
        if (!alignmentOk) headingInitialized = false
        if (!alignmentOk && (mountStable && yawResolved)) {
            counters = counters.copy(mountLossEvents = counters.mountLossEvents + 1)
            latestReasons.add(EstimatorReason.MOUNT_OR_ALIGNMENT_LOST)
        }
        if (state == null || healthTrackingInvalid || !alignmentOk || !headingInitialized) {
            counters = counters.copy(consumedImu = counters.consumedImu + 1)
            val mode = when {
                state == null -> EstimatorMode.UNINITIALIZED
                qualityMachine.currentStatus().state == FixQualityState.GOOD -> EstimatorMode.SATELLITE_ONLY
                else -> EstimatorMode.PAUSED_UNSAFE
            }
            val poseValid = state != null && mode == EstimatorMode.SATELLITE_ONLY
            return publish(event.measurementTimeNs, mode, poseValid, if (poseValid) computeBoundM() else null)
        }

        val dtNs = event.measurementTimeNs - state.timestampNs
        if (dtNs <= 0L || dtNs > maxImuGapNs) {
            resetFilterState(EstimatorReason.SENSOR_GAP)
            counters = counters.copy(gapResets = counters.gapResets + 1)
            return publish(event.measurementTimeNs, EstimatorMode.PAUSED_UNSAFE, poseValid = false, boundM = null)
        }

        counters = counters.copy(consumedImu = counters.consumedImu + 1)
        val propagated = try {
            propagator.propagate(state, event.measurementTimeNs, event.accelMps2, event.gyroRadPerSec)
        } catch (_: IllegalArgumentException) {
            resetFilterState(EstimatorReason.NON_FINITE_GUARD)
            counters = counters.copy(
                consumedImu = counters.consumedImu - 1,
                nonFiniteResets = counters.nonFiniteResets + 1
            )
            return publish(event.measurementTimeNs, EstimatorMode.PAUSED_UNSAFE, poseValid = false, boundM = null)
        }

        val rot3x3 = quaternionToRotationMatrix(propagated.quaternionWxyz)
        // Linearize about the same debiased inputs as the nominal integrator.
        val force = DoubleArray(3) { event.accelMps2[it] - state.accelBiasMps2[it] }
        val omega = DoubleArray(3) { event.gyroRadPerSec[it] - state.gyroBiasRadPerSec[it] }
        val covResult = ErrorStateCovariance.propagate(
            covariance = covariance,
            rotationBodyToNav3x3 = rot3x3,
            specificForceBody = force,
            angularRateBody = omega,
            dtSeconds = dtNs / 1e9
        )
        if (covResult is CovarianceValidationResult.Invalid) {
            resetFilterState(EstimatorReason.NON_FINITE_GUARD)
            counters = counters.copy(
                consumedImu = counters.consumedImu - 1,
                nonFiniteResets = counters.nonFiniteResets + 1
            )
            return publish(event.measurementTimeNs, EstimatorMode.PAUSED_UNSAFE, poseValid = false, boundM = null)
        }
        var nextCov = (covResult as CovarianceValidationResult.Valid).matrix
        var corrected = propagated

        // Conditional Car NHC: apply strictly when mount & alignment are valid.
        val gate = CarConstraintGateInput(
            yawResolved = yawResolved && event.yawResolved,
            mountStable = mountStable && event.mountStable,
            slipDetected = event.slipDetected,
            reverseUncertain = event.reverseUncertain,
            roughRoadScore = event.roughRoadScore,
            angularRateBodyRads = omega
        )
        val nhcResult = CarMotionConstraint.applySoftCarConstraint(
            velocityEnu = propagated.velocityEnu,
            covariance = nextCov,
            rotationBodyToNav3x3 = rot3x3,
            phoneOffsetBodyM = event.phoneOffsetBodyM,
            gate = gate
        )
        when (nhcResult) {
            is CarConstraintResult.Applied -> {
                corrected = propagator.inject(propagated, nhcResult.errorState)
                nextCov = nhcResult.updatedCovariance
                counters = counters.copy(nhcApplied = counters.nhcApplied + 1)
                latestReasons.add(EstimatorReason.NHC_APPLIED)
                latestReasons.remove(EstimatorReason.NHC_SKIPPED)
            }
            is CarConstraintResult.Skipped -> {
                counters = counters.copy(nhcSkipped = counters.nhcSkipped + 1)
                latestReasons.add(EstimatorReason.NHC_SKIPPED)
                latestReasons.remove(EstimatorReason.NHC_APPLIED)
            }
        }

        nominalState = corrected
        covariance = nextCov
        latestReasons.remove(EstimatorReason.NO_GNSS_FIX)
        latestReasons.remove(EstimatorReason.SENSOR_GAP)
        latestReasons.remove(EstimatorReason.BOOT_EPOCH_RESET)
        qualityMachine.tick(event.measurementTimeNs)

        // Only aligned, healthy samples reach propagation.
        return publish(event.measurementTimeNs, EstimatorMode.FUSED_CAR, poseValid = true, boundM = computeBoundM())
    }

    private fun handleGnss(event: EstimatorEvent.GnssFix): PublishedPose {
        val c = event.candidate
        counters = counters.copy(consumedGnss = counters.consumedGnss + 1)
        val existing = nominalState
        val t = c.observationTimeNs
        val satellite = healthTrackingInvalid || !mountStable || !yawResolved || !headingInitialized
        fun reject(): PublishedPose {
            counters = counters.copy(rejectedGnss = counters.rejectedGnss + 1)
            latestReasons.add(EstimatorReason.MAHALANOBIS_REJECTED)
            qualityMachine.onObservation(event.measurementTimeNs, t, false, c.horizAccuracyM)
            return publish(event.measurementTimeNs, EstimatorMode.PAUSED_UNSAFE, existing != null, computeBoundM())
        }
        if (!gnssFuser.valid(c, event.measurementTimeNs) || t <= (existing?.lastGnssNs ?: -1L) ||
            (existing != null && t < existing.timestampNs)) return reject()
        if (t <= lastObservationNs) return reject()
        lastObservationNs = t
        val dt = (t - (existing?.timestampNs ?: t)) * 1e-9
        if (existing != null && satellite) {
            // No inertial prior. Bound reachable displacement and retain the full fix uncertainty.
            val distance = kotlin.math.hypot(c.posEnu[0] - existing.positionEnu[0], c.posEnu[1] - existing.positionEnu[1])
            val noise = sqrt(maxOf(covariance[0,0], covariance[1,1]) + c.horizAccuracyM * c.horizAccuracyM)
            if (distance > 60.0 * dt + 3.0 * noise) return reject()
        }
        if (existing == null || satellite) {
            val sigma = c.horizAccuracyM.coerceAtLeast(1.0)
            val speed = c.speedMps
            val course = c.courseRad
            val halfYaw = if (speed != null && speed >= 1.5 && course != null) {
                // Clockwise from north to counterclockwise from east, level vehicle FLU.
                (Math.PI / 2 - course) / 2
            } else null
            headingInitialized = halfYaw != null && mountStable && yawResolved && !healthTrackingInvalid
            val seededVel = if (speed != null && halfYaw != null && course != null) {
                doubleArrayOf(speed * kotlin.math.sin(course), speed * kotlin.math.cos(course), 0.0)
            } else {
                doubleArrayOf(0.0, 0.0, 0.0)
            }
            nominalState = NominalState(
                timestampNs = c.observationTimeNs, lastGnssNs = t,
                origin = origin,
                positionEnu = doubleArrayOf(c.posEnu[0], c.posEnu[1], existing?.positionEnu?.getOrNull(2) ?: 0.0),
                velocityEnu = seededVel,
                quaternionWxyz = if (headingInitialized && halfYaw != null) {
                    doubleArrayOf(kotlin.math.cos(halfYaw), 0.0, 0.0, kotlin.math.sin(halfYaw))
                } else doubleArrayOf(1.0, 0.0, 0.0, 0.0)
            )
            val varH = sigma * sigma
            covariance = defaultCovariance(varH, varH)
            qualityMachine.onObservation(event.measurementTimeNs, c.observationTimeNs, acceptedByGate = true, horizAccuracyM = c.horizAccuracyM)
            counters = counters.copy(acceptedGnss = counters.acceptedGnss + 1)
            latestReasons.remove(EstimatorReason.NO_GNSS_FIX)
            latestReasons.remove(EstimatorReason.BOOT_EPOCH_RESET)
            latestReasons.remove(EstimatorReason.SENSOR_GAP)
            latestReasons.remove(EstimatorReason.MAHALANOBIS_REJECTED)
            val satMode = if (headingInitialized) EstimatorMode.FUSED_CAR else EstimatorMode.SATELLITE_ONLY
            val boundM = computeBoundM() ?: sqrt(HorizontalConfidenceCalculator.CHI_SQUARE_95_2DOF * varH)
            return publish(event.measurementTimeNs, satMode, poseValid = true, boundM = boundM)
        }

        // Short constant-velocity bridge to observation time, F = I + dt * dPosition/dVelocity.
        if (dt > 0.1) return reject()
        val prediction = existing.copy(timestampNs = t, positionEnu = DoubleArray(3) {
            existing.positionEnu[it] + dt * existing.velocityEnu[it]
        })
        val p = covariance.copy()
        for (i in 0..14) for (j in 0..14) {
            if (i < 3) p[i,j] += dt * covariance[i+3,j]
            if (j < 3) p[i,j] += dt * covariance[i,j+3]
            if (i < 3 && j < 3) p[i,j] += dt * dt * covariance[i+3,j+3]
        }
        val (updated, posterior, decision) = gnssFuser.correct(prediction, event.measurementTimeNs, p, c)
        qualityMachine.onObservation(
            nowNs = event.measurementTimeNs,
            obsTimeNs = c.observationTimeNs,
            acceptedByGate = decision.accepted,
            horizAccuracyM = c.horizAccuracyM
        )
        if (decision.accepted) {
            nominalState = updated
            covariance = posterior
            counters = counters.copy(acceptedGnss = counters.acceptedGnss + 1)
            latestReasons.remove(EstimatorReason.MAHALANOBIS_REJECTED)
        } else {
            counters = counters.copy(rejectedGnss = counters.rejectedGnss + 1)
            latestReasons.add(EstimatorReason.MAHALANOBIS_REJECTED)
        }
        return publish(event.measurementTimeNs, EstimatorMode.FUSED_CAR, poseValid = true, boundM = computeBoundM())
    }

    private fun computeBoundM(): Double? {
        val hCov = HorizontalCovariance2x2.fromCovariance15(covariance)
        return when (val r = HorizontalConfidenceCalculator.computeEnclosingRadius(hCov, calibrationProfile)) {
            is HorizontalBoundResult.Valid -> r.calibratedRadiusM
            is HorizontalBoundResult.Unavailable -> null
        }
    }

    private fun resetFilterState(reason: EstimatorReason) {
        nominalState = null
        headingInitialized = false
        lastObservationNs = -1L
        covariance = defaultCovariance()
        qualityMachine = GnssQualityStateMachine()
        latestReasons.clear()
        latestReasons.add(reason)
        if (!optionalAssistanceEnabled) {
            latestReasons.add(EstimatorReason.ASSISTANCE_DISABLED)
        }
    }

    private fun publish(
        timestampNs: Long,
        mode: EstimatorMode,
        poseValid: Boolean,
        boundM: Double?
    ): PublishedPose {
        val state = nominalState
        val quality = qualityMachine.tick(timestampNs).state
        val finiteOk = state == null || (
            state.positionEnu.all { it.isFinite() } &&
                state.velocityEnu.all { it.isFinite() } &&
                state.quaternionWxyz.all { it.isFinite() } &&
                (boundM == null || boundM.isFinite())
            )
        if (!finiteOk) {
            resetFilterState(EstimatorReason.NON_FINITE_GUARD)
            counters = counters.copy(nonFiniteResets = counters.nonFiniteResets + 1)
        }
        // A non-GNSS callback may itself cross the outage boundary. A satellite
        // state has no new position evidence even when that callback is fresh.
        val expired = quality == FixQualityState.OUTAGE && (mode != EstimatorMode.FUSED_CAR ||
            state == null || timestampNs - state.timestampNs > maxImuGapNs)
        // A mode change does not roll a predicted state back to the last GNSS fix.
        // Retain it internally for gating but withhold it until a fresh fix is accepted.
        val unconfirmed = !headingInitialized && state != null &&
            state.timestampNs != state.lastGnssNs
        val finalValid = poseValid && finiteOk && state != null && !expired && !unconfirmed
        // Health is a property of this publication. Never carry it across a
        // rejected fix, an outage or a transition to satellite-only tracking.
        if (mode != EstimatorMode.FUSED_CAR || !finalValid) {
            latestReasons.remove(EstimatorReason.NHC_APPLIED)
            latestReasons.remove(EstimatorReason.NHC_SKIPPED)
        }
        val reasons = latestReasons.toMutableSet()
        if (finalValid && quality == FixQualityState.GOOD && EstimatorReason.MAHALANOBIS_REJECTED !in reasons) {
            when (mode) {
                EstimatorMode.FUSED_CAR -> reasons.add(EstimatorReason.HEALTHY_FUSED)
                EstimatorMode.SATELLITE_ONLY -> reasons.add(EstimatorReason.HEALTHY_SATELLITE_ONLY)
                else -> Unit
            }
        }
        if (!optionalAssistanceEnabled) reasons.add(EstimatorReason.ASSISTANCE_DISABLED)
        val authorizesManeuver = finalValid &&
            boundM != null &&
            (mode == EstimatorMode.FUSED_CAR || mode == EstimatorMode.SATELLITE_ONLY) &&
            quality == FixQualityState.GOOD && EstimatorReason.MAHALANOBIS_REJECTED !in reasons

        val pose = PublishedPose(
            version = ++versionSeq,
            sessionId = sessionId,
            bootEpoch = currentBootEpoch.orEmpty(),
            timestampNs = timestampNs,
            mode = if (finiteOk && !expired) mode else EstimatorMode.PAUSED_UNSAFE,
            poseValid = finalValid,
            authorizesExactManeuver = authorizesManeuver,
            positionEnu = if (finalValid) state!!.positionEnu.copyOf() else null,
            velocityEnu = if (finalValid) state!!.velocityEnu.copyOf() else null,
            quaternionWxyz = if (finalValid) state!!.quaternionWxyz.copyOf() else null,
            horizontalBoundM = if (finalValid) boundM else null,
            fixQuality = quality,
            reasonCodes = reasons,
            optionalAssistanceEnabled = optionalAssistanceEnabled
        )
        uiFlow.value = pose
        return pose
    }

    private fun quaternionToRotationMatrix(q: DoubleArray): DoubleArray {
        val (w, x, y, z) = q
        return doubleArrayOf(
            1.0 - 2.0 * (y * y + z * z), 2.0 * (x * y - w * z), 2.0 * (x * z + w * y),
            2.0 * (x * y + w * z), 1.0 - 2.0 * (x * x + z * z), 2.0 * (y * z - w * x),
            2.0 * (x * z - w * y), 2.0 * (y * z + w * x), 1.0 - 2.0 * (x * x + y * y)
        )
    }

    private fun defaultCovariance(varE: Double = 25.0, varN: Double = 25.0): CovarianceMatrix15 =
        CovarianceMatrix15.diagonal(
            doubleArrayOf(
                varE, varN, 25.0,
                4.0, 4.0, 4.0,
                0.05, 0.05, 0.05,
                0.01, 0.01, 0.01,
                0.001, 0.001, 0.001
            )
        )
}
