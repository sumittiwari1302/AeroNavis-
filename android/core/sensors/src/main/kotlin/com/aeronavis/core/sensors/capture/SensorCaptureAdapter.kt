package com.aeronavis.core.sensors.capture

import android.Manifest
import android.annotation.SuppressLint
import android.content.Context
import android.content.pm.PackageManager
import androidx.core.content.ContextCompat
import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorEventListener
import android.hardware.SensorManager
import android.location.GnssStatus
import android.location.Location
import android.location.LocationListener
import android.location.LocationManager
import android.os.Looper
import android.os.SystemClock

/**
 * Trip-lifecycle-bound capture adapter for 100 Hz (10,000 us) IMU, GNSS fixes,
 * and satellite health. Performs zero file I/O, resampling, or UI work in callbacks.
 */
class SensorCaptureAdapter(
    private val context: Context,
    queueCapacity: Int = 2048,
    private val onImu: ((CapturedImuSample) -> Unit)? = null,
    private val onRotation: ((Long, DoubleArray) -> Unit)? = null,
    private val onImuUnavailable: ((Long) -> Unit)? = null
) : SensorEventListener, LocationListener {

    companion object {
        const val REQUESTED_INTERVAL_US = 10_000 // 100 Hz (no HIGH_SAMPLING_RATE_SENSORS needed)
    }

    val imuQueue = BoundedCaptureQueue<CapturedImuSample>(queueCapacity)
    val gnssQueue = BoundedCaptureQueue<CapturedGnssFix>(256)
    val healthQueue = BoundedCaptureQueue<CapturedSatelliteHealth>(256)

    @Volatile private var isStarted = false
    private var locationRegistered = false
    private var gnssStatusCallback: GnssStatus.Callback? = null

    @SuppressLint("MissingPermission")
    fun start(looper: Looper = Looper.getMainLooper(), imuOnly: Boolean = false) {
        if (isStarted) return
        isStarted = true

        val sensorManager = context.getSystemService(Context.SENSOR_SERVICE) as? SensorManager
        val handler = android.os.Handler(looper)
        fun registerImu(type: Int): Boolean {
            val sensor = sensorManager?.getDefaultSensor(type) ?: return false
            return sensorManager.registerListener(this, sensor, REQUESTED_INTERVAL_US, handler)
        }
        val accel = registerImu(Sensor.TYPE_ACCELEROMETER)
        val gyro = registerImu(Sensor.TYPE_GYROSCOPE)
        if (!accel || !gyro) onImuUnavailable?.invoke(SystemClock.elapsedRealtimeNanos())

        if (onRotation != null) sensorManager?.getDefaultSensor(Sensor.TYPE_ROTATION_VECTOR)?.let {
            sensorManager.registerListener(this, it, SensorManager.SENSOR_DELAY_GAME, android.os.Handler(looper))
        }
        if (imuOnly) return
        val hasFineLocation = ContextCompat.checkSelfPermission(
            context,
            Manifest.permission.ACCESS_FINE_LOCATION
        ) == PackageManager.PERMISSION_GRANTED
        val locationManager = context.getSystemService(Context.LOCATION_SERVICE) as? LocationManager
        if (hasFineLocation && locationManager != null && locationManager.isProviderEnabled(LocationManager.GPS_PROVIDER)) {
            locationManager.requestLocationUpdates(LocationManager.GPS_PROVIDER, 1000L, 0f, this, looper)
            locationRegistered = true
            val cb = object : GnssStatus.Callback() {
                override fun onSatelliteStatusChanged(status: GnssStatus) {
                    val arrivalNs = SystemClock.elapsedRealtimeNanos()
                    var used = 0
                    var irnssObs = 0
                    var irnssUsed = 0
                    var cn0Sum = 0.0
                    for (i in 0 until status.satelliteCount) {
                        if (status.usedInFix(i)) used++
                        cn0Sum += status.getCn0DbHz(i)
                        if (status.getConstellationType(i) == GnssStatus.CONSTELLATION_IRNSS) {
                            irnssObs++
                            if (status.usedInFix(i)) irnssUsed++
                        }
                    }
                    val meanCn0 = if (status.satelliteCount > 0) (cn0Sum / status.satelliteCount).toFloat() else null
                    healthQueue.offer(
                        CapturedSatelliteHealth(
                            measurementTimeNs = arrivalNs,
                            arrivalTimeNs = arrivalNs,
                            totalCount = status.satelliteCount,
                            usedInFixCount = used,
                            irnssObservedCount = irnssObs,
                            irnssUsedInFixCount = irnssUsed,
                            meanCn0DbHz = meanCn0
                        )
                    )
                }
            }
            gnssStatusCallback = cb
            locationManager.registerGnssStatusCallback(cb, null)
        }
    }

    fun stop() {
        if (!isStarted) return
        isStarted = false
        val sensorManager = context.getSystemService(Context.SENSOR_SERVICE) as? SensorManager
        sensorManager?.unregisterListener(this)

        val locationManager = context.getSystemService(Context.LOCATION_SERVICE) as? LocationManager
        if (locationRegistered) locationManager?.removeUpdates(this)
        locationRegistered = false
        gnssStatusCallback?.let { locationManager?.unregisterGnssStatusCallback(it) }
        gnssStatusCallback = null
    }

    override fun onSensorChanged(event: SensorEvent) {
        val arrivalNs = SystemClock.elapsedRealtimeNanos()
        if (!isStarted) return
        if (event.sensor.type == Sensor.TYPE_ROTATION_VECTOR) {
            if (event.accuracy >= SensorManager.SENSOR_STATUS_ACCURACY_MEDIUM && event.values.size >= 3) {
                val q = FloatArray(4)
                SensorManager.getQuaternionFromVector(q, event.values)
                onRotation?.invoke(event.timestamp, DoubleArray(4) { q[it].toDouble() })
            } else onRotation?.invoke(event.timestamp, doubleArrayOf())
            return
        }
        val source = when (event.sensor.type) {
            Sensor.TYPE_ACCELEROMETER -> ImuSource.ACCEL
            Sensor.TYPE_GYROSCOPE -> ImuSource.GYRO
            else -> return
        }
        val sample = CapturedImuSample(
                source = source,
                measurementTimeNs = event.timestamp,
                arrivalTimeNs = arrivalNs,
                values = event.values.copyOf(),
                accuracy = event.accuracy
            )
        if (onImu != null) onImu.invoke(sample) else imuQueue.offer(sample)
    }

    override fun onAccuracyChanged(sensor: Sensor?, accuracy: Int) {
        if (!isStarted) return
        // Accuracy callbacks have no measurement timestamp. Revoke trust at receipt,
        // even if the affected sensor never delivers another sample.
        when (sensor?.type) {
            Sensor.TYPE_ACCELEROMETER, Sensor.TYPE_GYROSCOPE ->
                if (accuracy <= SensorManager.SENSOR_STATUS_UNRELIABLE) {
                    onImuUnavailable?.invoke(SystemClock.elapsedRealtimeNanos())
                }
            Sensor.TYPE_ROTATION_VECTOR ->
                if (accuracy < SensorManager.SENSOR_STATUS_ACCURACY_MEDIUM) {
                    onRotation?.invoke(SystemClock.elapsedRealtimeNanos(), doubleArrayOf())
                }
        }
    }

    override fun onLocationChanged(location: Location) {
        val arrivalNs = SystemClock.elapsedRealtimeNanos()
        gnssQueue.offer(
            CapturedGnssFix(
                measurementTimeNs = location.elapsedRealtimeNanos,
                arrivalTimeNs = arrivalNs,
                latitudeDeg = location.latitude,
                longitudeDeg = location.longitude,
                altitudeM = if (location.hasAltitude()) location.altitude else null,
                accuracyM = if (location.hasAccuracy()) location.accuracy else null,
                speedMps = if (location.hasSpeed()) location.speed else null,
                bearingDeg = if (location.hasBearing()) location.bearing else null
            )
        )
    }
}
