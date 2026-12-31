package org.aeronavis.app.trip.estimator

import com.aeronavis.core.fusion.alignment.rest.RestAlignmentEstimator
import com.aeronavis.core.fusion.alignment.rest.RestImuSample
import com.aeronavis.core.fusion.nominal.*
import com.aeronavis.core.sensors.capture.*
import com.aeronavis.core.sensors.health.*
import com.aeronavis.core.sensors.timeline.*
import kotlin.math.*

internal data class MotionHealth(val pairHz: Int = 0, val gaps: Long = 0, val drops: Long = 0,
    val lastNs: Long = -1, val predictions: Long = 0)

internal enum class ParkedCheck { OFF, COLLECTING, READY, REJECTED }

/** One attempt per trip. GNSS speed arrives on the control dispatcher. */
private class ParkedWindow(private val confirmedNs: Long?) {
    private val samples = ArrayList<RestImuSample>()
    @Volatile var status = if (confirmedNs == null) ParkedCheck.OFF else ParkedCheck.COLLECTING
        private set
    var frame: MountedFrame? = null
        private set
    var bias: DoubleArray? = null
        private set

    fun invalidate() {
        if (status == ParkedCheck.OFF) return
        samples.clear()
        frame = null
        bias = null
        status = ParkedCheck.REJECTED
    }

    fun reportSpeed(speed: Double?) {
        if (status == ParkedCheck.COLLECTING && speed != null &&
            (!speed.isFinite() || speed < 0.0 || speed >= 0.5)) invalidate()
    }

    fun expired(now: Long) = confirmedNs != null && now - confirmedNs !in 0..10_000_000_000L

    fun add(time: Long, force: DoubleArray, rate: DoubleArray) {
        if (status != ParkedCheck.COLLECTING || confirmedNs == null || time < confirmedNs) return
        // Five seconds at the monitor's 250 Hz ceiling plus one endpoint.
        if (samples.size >= 1251 || expired(time)) return invalidate()
        samples.add(RestImuSample(time, force, rate))
        if (time - samples.first().measurementTimeNs < 5_000_000_000L) return
        val result = RestAlignmentEstimator().estimate(samples, driverConfirmedParked = true)
        samples.clear()
        bias = result.gyroBiasRadPerSec ?: return invalidate()
        frame = MountedFrame(result.gravityUnitVector ?: return invalidate(), requireNotNull(bias))
        status = ParkedCheck.READY
    }
}

/** Single capture looper. Only qualified alignment can influence guidance. */
internal class TripMotion(
    private val owner: TripEstimatorOwner,
    private val origin: EnuOrigin,
    parkedAtNs: Long? = null
) {
    private val window = ParkedWindow(parkedAtNs)
    @Volatile var mounted = false
        private set
    private var lastAnchorNs = -1L
    fun timingValid(now: Long): Boolean {
        val h = health
        return status?.trackingInvalid == false && h.pairHz in 50..250 && now - h.lastNs in 0..150_000_000L
    }

    private fun updateMount(time: Long) {
        val ready = window.frame?.aligned == true
        if (ready == mounted) return
        mounted = ready
        owner.processEvent(EstimatorEvent.MountStatus(owner.sessionId, owner.sessionId, time, ready, ready))
    }

    val parkedCheck get() = window.status
    @Synchronized fun reportSpeed(speed: Double?) = window.reportSpeed(speed)
    @Synchronized fun diagnosticBiasRadPerSec() = prediction?.gyroBiasRadPerSec?.copyOf()

    private val timeline = SensorTimeline()
    private val cadence = ImuSource.entries.associateWith { CadenceTracker() }
    private val monitor = SensorHealthMonitor()
    @Volatile var status: HealthEvent? = null
        private set

    private var stopped = false

    // Serialize teardown with the capture looper. quitSafely can drain queued callbacks.
    @Synchronized fun stop() {
        stopped = true
        window.invalidate()
        mounted = false
        prediction = null
        anchor = null
        rotations.clear()
        accel = null
        gyro = null
    }

    @Synchronized fun checkHealth(now: Long, level: ThermalLevel) {
        if (stopped) return
        val a = cadence.getValue(ImuSource.ACCEL)
        val g = cadence.getValue(ImuSource.GYRO)
        val event = monitor.evaluate(HealthInputSnapshot(now,level,a.lastTimestampNs(),g.lastTimestampNs(),
            a.rateHz(now),g.rateHz(now),timelineOverflowCount = health.drops,
            timelineGapCount = health.gaps,alignmentValid = window.frame != null,
            freshSamplesObserved = freshPairs))
        status = event
        if (event.trackingInvalid || (parkedCheck == ParkedCheck.COLLECTING && window.expired(now))) {
            window.invalidate()
            prediction = null
        }
        updateMount(now)
        owner.processEvent(EstimatorEvent.HealthUpdate(owner.sessionId,owner.sessionId,now,event))
    }
    private var accel: CapturedImuSample? = null
    private var gyro: CapturedImuSample? = null
    private var rotationInvalidThroughNs = -1L
    private val rotations = ArrayDeque<Pair<Long, DoubleArray>>()
    private var interrupted = false
    private var discardThroughNs = -1L
    private var freshPairs = 0
    private var first = -1L
    private var count = 0
    private val propagator = NominalPosePropagator()
    private var prediction: NominalState? = null
    @Volatile var health = MotionHealth()
        private set
    private data class Anchor(val pose: PublishedPose, val declination: Double)
    private var anchor: Anchor? = null

    @Synchronized fun anchor(pose: PublishedPose, declinationRad: Double?, speed: Double? = null, course: Double? = null) {
        if (stopped) return
        anchor = if (pose.authorizesExactManeuver && declinationRad != null && declinationRad.isFinite())
            Anchor(pose, declinationRad) else null
        val fix = anchor
        if (fix != null && speed != null && course != null && timingValid(pose.timestampNs)) {
            window.frame?.observe(pose.timestampNs, speed, course, fix.declination)
            lastAnchorNs = pose.timestampNs
        } else window.frame?.clear()
        updateMount(pose.timestampNs)
    }

    @Synchronized fun orientation(t: Long, q: DoubleArray) {
        if (stopped) return
        if (t <= rotationInvalidThroughNs) return
        if (q.size != 4 || abs(q.sumOf { it*it } - 1.0).let { !it.isFinite() || it > 0.001 }) {
            rotationInvalidThroughNs = t
            rotations.clear()
            window.frame?.clear()
            updateMount(t)
            prediction = null
        } else if (t > (rotations.lastOrNull()?.first ?: -1)) {
            if (rotations.size == 32) rotations.removeFirst()
            rotations.addLast(t to q)
        }
    }

    @Synchronized fun imuUnavailable(receivedNs: Long) {
        if (stopped) return
        discardThroughNs = maxOf(discardThroughNs, receivedNs)
        rotationInvalidThroughNs = maxOf(rotationInvalidThroughNs, receivedNs)
        interrupt()
    }

    private fun interrupt() {
        // A timeline gap, pair timeout and burst of invalid readings can all
        // describe one interruption. Only a newly paired observation ends it.
        if (!interrupted) health = health.copy(pairHz = 0, gaps = health.gaps + 1)
        window.invalidate()
        updateMount(health.lastNs.coerceAtLeast(0))
        rotations.clear()
        interrupted = true
        freshPairs = 0
        cadence.values.forEach { it.clear() }
        accel = null
        gyro = null
        count = 0
        first = -1
        prediction = null
    }

    @Synchronized fun accept(s: CapturedImuSample) {
        if (stopped) return
        val t = s.measurementTimeNs
        if (parkedCheck == ParkedCheck.COLLECTING && window.expired(s.arrivalTimeNs)) window.invalidate()
        if (t < 0 || t > s.arrivalTimeNs || s.arrivalTimeNs - t > 200_000_000 ||
            s.accuracy <= 0 || s.values.size < 3 || s.values.any { !it.isFinite() }) {
            // Older samples can still be queued inside the ordering window.
            // Never let an invalid future timestamp suppress later valid input.
            imuUnavailable(minOf(t, s.arrivalTimeNs))
            return
        }
        val source = if (s.source == ImuSource.ACCEL) TimelineSource.ACCEL else TimelineSource.GYRO
        val batch = timeline.ingest(TimelineOutput.Sample(source, owner.sessionId, t, s))
        val stats = timeline.counters
        val drops = stats.overflowCount + stats.lateRejectedCount
        if (drops > health.drops) {
            interrupt()
            health = health.copy(drops = drops)
        }
        for (item in batch) {
            if (item !is TimelineOutput.Sample) {
                interrupt()
                continue
            }
            if (item.measurementTimeNs <= discardThroughNs) continue
            val sample = item.payload as CapturedImuSample
            cadence.getValue(sample.source).record(sample.measurementTimeNs)
            if (sample.source == ImuSource.ACCEL) accel = sample else gyro = sample
            val a = accel ?: continue
            val g = gyro ?: continue
            if (abs(a.measurementTimeNs - g.measurementTimeNs) > 10_000_000L) continue
            val time = item.measurementTimeNs
            if (time <= health.lastNs) continue
            if (health.lastNs >= 0 && time - health.lastNs > 100_000_000) interrupt()
            accel = null
            gyro = null
            interrupted = false
            if (freshPairs < Int.MAX_VALUE) freshPairs++
            if (first < 0) first = time
            count++
            val hz = if (time == first) 0 else ((count-1)*1e9/(time-first)).roundToInt()
            health = health.copy(pairHz = hz, lastNs = time)
            if (time-first >= 1_000_000_000L) {
                count = 1
                first = time
            }
            val force = DoubleArray(3) { a.values[it].toDouble() }
            val rate = DoubleArray(3) { g.values[it].toDouble() }
            if (parkedCheck == ParkedCheck.COLLECTING) {
                window.add(time, force, rate)
                if (parkedCheck == ParkedCheck.READY) prediction = null
            }
            val id = owner.sessionId
            val frame = window.frame
            val vehicle = if (frame != null && timingValid(time)) {
                val rotation = rotations.lastOrNull { it.first <= time }?.takeIf { time - it.first <= 100_000_000L }
                frame.pair(time, force, rate, rotation?.second)
            } else {
                frame?.clear()
                null
            }
            updateMount(time)
            // The timeline deliberately lags GNSS. Do not replay pairs before the latest correction.
            if (!mounted || time > lastAnchorNs) {
                owner.processEvent(EstimatorEvent.ImuPair(id, id, time,
                    vehicle?.first ?: force, vehicle?.second ?: rate,
                    yawResolved = vehicle != null, mountStable = mounted))
            }
            predict(time, force, rate)
        }
    }

    // Device-frame mechanization only. Magnetic north is clockwise from true north.
    // No car constraints, maneuver authorization or display of this uncalibrated estimate.
    private fun predict(t: Long, a: DoubleArray, g: DoubleArray) {
        if (status?.trackingInvalid == true) return
        val fix = anchor ?: return
        val p = fix.pose
        if (t - p.timestampNs !in 1..2_000_000_000L) return
        var prior = prediction
        if (prior == null || prior.lastGnssNs != p.timestampNs) {
            val (at, q) = rotations.lastOrNull { it.first <= t } ?: return
            if (t - at !in 0..100_000_000L) return
            val c = cos(-fix.declination/2)
            val s = sin(-fix.declination/2)
            val enu = doubleArrayOf(c*q[0]-s*q[3], c*q[1]-s*q[2], c*q[2]+s*q[1], c*q[3]+s*q[0])
            prediction = NominalState(t, origin, p.positionEnu ?: return, p.velocityEnu ?: return,
                enu, gyroBiasRadPerSec = window.bias ?: DoubleArray(3), lastGnssNs = p.timestampNs)
            return
        }
        if (t - prior.timestampNs !in 1..100_000_000L) return interrupt()
        prediction = propagator.propagate(prior,t,a,g)
        health = health.copy(predictions = health.predictions + 1)
    }
}
