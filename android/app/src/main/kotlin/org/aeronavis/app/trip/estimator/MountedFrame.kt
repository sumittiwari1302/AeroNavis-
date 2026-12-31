package org.aeronavis.app.trip.estimator

import com.aeronavis.core.fusion.alignment.motion.MotionSample
import com.aeronavis.core.fusion.alignment.motion.VehicleYawVerifier
import kotlin.math.*

/** Phone axes to forward/left/up. A gravity measurement alone cannot resolve yaw. */
internal class MountedFrame(private val up: DoubleArray, private val bias: DoubleArray) {
    private fun dot(a: DoubleArray, b: DoubleArray) = a[0]*b[0] + a[1]*b[1] + a[2]*b[2]
    private fun cross(a: DoubleArray, b: DoubleArray) = doubleArrayOf(
        a[1]*b[2]-a[2]*b[1], a[2]*b[0]-a[0]*b[2], a[0]*b[1]-a[1]*b[0])
    private val x = run {
        val axis = if (abs(up[0]) < 0.9) 0 else 1
        DoubleArray(3) { ((if (it == axis) 1.0 else 0.0) - up[it]*up[axis]) / sqrt(1-up[axis]*up[axis]) }
    }
    private val y = cross(up, x)
    private var forward: DoubleArray? = null
    private var confirmations = 0
    private var lastFix = -1L
    private var lastSpeed = 0.0
    private var lastCourse = 0.0
    private var sample: MotionSample? = null
    private var rotation: DoubleArray? = null
    // Integrate measured acceleration between GNSS observations. A single impulse
    // near the callback must not stand in for sustained vehicle acceleration.
    private var integratedX = 0.0
    private var integratedY = 0.0
    private var durationNs = 0L
    private var peakYawRate = 0.0

    private fun resetInterval() {
        integratedX = 0.0
        integratedY = 0.0
        durationNs = 0L
        peakYawRate = 0.0
    }

    val aligned get() = confirmations >= 3

    fun clear() {
        resetInterval()
        forward = null
        confirmations = 0
        lastFix = -1
        sample = null
        rotation = null
    }

    /** Rotation vector maps phone into magnetic ENU. Compare measured up with parked up. */
    fun pair(t: Long, a: DoubleArray, g: DoubleArray, q: DoubleArray?): Pair<DoubleArray, DoubleArray>? {
        if (q == null || (lastFix >= 0 && t - lastFix > 1_500_000_000L)) {
            clear()
            return null
        }
        val (w, i, j, k) = q
        val vertical = doubleArrayOf(2*(i*k-w*j), 2*(j*k+w*i), 1-2*(i*i+j*j))
        val rate = DoubleArray(3) { g[it] - bias[it] }
        if (dot(up, vertical) < cos(0.10) || dot(rate, rate) > 1.0) {
            clear()
            return null
        }
        rotation = q
        val current = MotionSample(t, doubleArrayOf(dot(x,a), dot(y,a)), dot(up,rate), null, null)
        val previous = sample
        if (previous != null && lastFix >= 0 && !aligned) {
            val dt = t - previous.measurementTimeNs
            if (dt !in 1..100_000_000L) {
                clear()
                return null
            }
            val (ax, ay) = current.accelHorizPhoneMps2
            val (px, py) = previous.accelHorizPhoneMps2
            integratedX += (ax + px) * 0.5 * dt
            integratedY += (ay + py) * 0.5 * dt
            durationNs += dt
            peakYawRate = maxOf(peakYawRate, abs(current.gyroYawRateRadPerSec))
        }
        sample = current
        val f = forward ?: return null
        if (!aligned) return null
        val left = cross(up, f)
        fun transform(v: DoubleArray) = doubleArrayOf(dot(f,v), dot(left,v), dot(up,v))
        return transform(a) to transform(rate)
    }

    /** Require three independent straight accelerations consistent with speed AND true course. */
    fun observe(t: Long, speed: Double, course: Double, declination: Double) {
        val reading = sample ?: return clear()
        val q = rotation ?: return clear()
        if (t <= lastFix || t - reading.measurementTimeNs !in 0..100_000_000L ||
            !speed.isFinite() || speed < 3 || !course.isFinite() || !declination.isFinite()) return clear()
        val interval = t - lastFix
        val delta = speed - lastSpeed
        val straight = cos(course - lastCourse) >= cos(0.08)
        val first = lastFix < 0
        lastSpeed = speed
        lastCourse = course
        lastFix = t
        if (first) return
        if (interval !in 500_000_000L..1_500_000_000L) return clear()
        if (!aligned) {
            if (durationNs <= 0 || abs(durationNs - interval) > 100_000_000L) return clear()
            val ax = integratedX / durationNs
            val ay = integratedY / durationNs
            if (!straight || abs(hypot(ax,ay) - delta * 1e9 / interval) > 0.5) return clear()
            val estimate = VehicleYawVerifier().process(reading.copy(
                accelHorizPhoneMps2 = doubleArrayOf(ax, ay),
                gyroYawRateRadPerSec = peakYawRate,
                gnssSpeedMps = speed, gnssSpeedDeltaMps = delta))
            resetInterval()
            val angle = estimate.yawOffsetRad ?: return clear()
            val candidate = DoubleArray(3) { cos(angle)*x[it] - sin(angle)*y[it] }
            if (forward?.let { dot(it,candidate) < cos(0.10) } == true) return clear()
            if (forward == null) forward = candidate
            confirmations++
        }
        val f = forward ?: return clear()
        val (w, i, j, k) = q
        val east = dot(f, doubleArrayOf(1-2*(j*j+k*k), 2*(i*j-w*k), 2*(i*k+w*j)))
        val north = dot(f, doubleArrayOf(2*(i*j+w*k), 1-2*(i*i+k*k), 2*(j*k-w*i)))
        if (cos(atan2(east, north) + declination - course) < cos(0.18)) clear()
    }
}
