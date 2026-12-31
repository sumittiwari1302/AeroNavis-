package org.aeronavis.app

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Intent
import android.content.pm.ServiceInfo
import android.location.Location
import android.location.LocationListener
import android.location.LocationManager
import android.net.Uri
import android.os.Bundle
import android.os.Handler
import android.os.IBinder
import android.os.Looper

class TripService : Service() {
    private val main = Handler(Looper.getMainLooper())
    private var owner: String? = null

    override fun onBind(intent: Intent): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        val id = intent?.getStringExtra(EXTRA_ID)
        when {
            id == null || id != trips.state.value.id -> Unit
            intent.action == STOP -> trips.stop(id)
            intent.action == START && trips.state.value.phase == Phase.STARTING -> begin(id)
        }
        // An obsolete notification may wake an idle service, but cannot stop a newer trip.
        if (owner == null) stopSelfResult(startId)
        return START_NOT_STICKY
    }

    private fun begin(id: String) {
        if (!trips.checkAccess(id, locationAccess())) return
        val manager = getSystemService(LocationManager::class.java)
            ?: return trips.stop(id, failed = true)
        val motion = trips.motion(id)
        val worker = motion?.let { android.os.HandlerThread("TripMotion") }
        val capture = motion?.let {
            com.aeronavis.core.sensors.capture.SensorCaptureAdapter(this,
                onImu = it::accept, onRotation = it::orientation, onImuUnavailable = it::imuUnavailable)
        }
        val listener = object : LocationListener {
            override fun onLocationChanged(location: Location) {
                val reliableCourse = location.hasSpeedAccuracy() && location.speedAccuracyMetersPerSecond in 0f..0.5f &&
                    location.hasBearingAccuracy() && location.bearingAccuracyDegrees in 0f..10f &&
                    location.hasSpeed() && location.hasBearing() && location.bearing.isFinite()
                trips.location(id, locationAccess(), location.elapsedRealtimeNanos,
                    location.latitude, location.longitude,
                    if (location.hasAccuracy()) location.accuracy.toDouble() else Double.NaN,
                    if (reliableCourse && location.latitude in -90.0..90.0 &&
                        location.longitude in -180.0..180.0) Math.toRadians(
                        android.hardware.GeomagneticField(location.latitude.toFloat(), location.longitude.toFloat(),
                            location.altitude.toFloat(), location.time).declination.toDouble()) else null,
                    location.speed.takeIf { location.hasSpeed() }?.toDouble(),
                    location.bearing.takeIf { reliableCourse }?.let { Math.toRadians(it.toDouble()) })
            }

            override fun onProviderDisabled(provider: String) {
                trips.checkAccess(id, Access.DISABLED)
            }

            override fun onProviderEnabled(provider: String) = Unit
            @Deprecated("Required on API 29")
            override fun onStatusChanged(provider: String?, status: Int, extras: Bundle?) = Unit
        }
        // Check even during a GPS outage, when no fix callbacks arrive.
        val thermal = com.aeronavis.core.sensors.health.AndroidThermalAdapter(this)
        var sensorHandler: Handler? = null
        val watch = object : Runnable {
            override fun run() {
                if (trips.checkAccess(id, locationAccess())) {
                    sensorHandler?.post {
                        motion?.checkHealth(android.os.SystemClock.elapsedRealtimeNanos(),thermal.currentLevel())
                    }
                    trips.tick(id)
                    val fix = trips.state.value.journey?.value?.lastReliableNs
                    val deadline = fix?.plus(com.aeronavis.core.navigation.quality.QualityConfig().outageTimeoutNs)
                    val remaining = deadline?.minus(android.os.SystemClock.elapsedRealtimeNanos()) ?: 0L
                    main.postDelayed(this, if (remaining > 0) minOf(1000L,(remaining+999999)/1000000) else 1000L)
                }
            }
        }
        val live = trips.activeTrip(id)
        val history = live?.let { LocalHistory.begin(applicationContext, id, it.startedAt) }
        val cleanup = {
            if (live != null && history != null) {
                val time = android.os.SystemClock.elapsedRealtimeNanos()
                LocalHistory.finish(history, time, live.totals(time))
            }
            owner = null
            main.removeCallbacks(watch)
            try { capture?.stop() } finally { worker?.quitSafely() }
            try {
                manager.removeUpdates(listener)
            } catch (_: SecurityException) {
                // The system can revoke access before cleanup runs.
            } finally {
                stopForeground(STOP_FOREGROUND_REMOVE)
                stopSelf()
            }
        }
        if (!trips.attach(id, cleanup)) return
        owner = id
        try {
            startForeground(NOTICE, notification(id, live != null), ServiceInfo.FOREGROUND_SERVICE_TYPE_LOCATION)
            worker?.start()
            if (worker != null) {
                sensorHandler = Handler(worker.looper)
                capture?.start(worker.looper, imuOnly = true)
            }
            manager.requestLocationUpdates(LocationManager.GPS_PROVIDER, 1000L, 0f, listener, main.looper)
            main.postDelayed(watch, 1000L)
        } catch (_: SecurityException) {
            trips.stop(id, failed = true)
        } catch (_: IllegalStateException) {
            trips.stop(id, failed = true)
        } catch (_: IllegalArgumentException) {
            trips.stop(id, failed = true)
        }
    }

    private fun notification(id: String, guidance: Boolean): Notification {
        val channel = NotificationChannel(
            TRIP_CHANNEL, getString(R.string.trip_channel), NotificationManager.IMPORTANCE_LOW,
        )
        getSystemService(NotificationManager::class.java)!!.createNotificationChannel(channel)
        val stop = Intent(this, TripService::class.java).apply {
            action = STOP
            data = Uri.fromParts("trip", id, null)
            putExtra(EXTRA_ID, id)
        }
        val stopAction = Notification.Action.Builder(
            null, getString(R.string.stop),
            PendingIntent.getService(this, 0, stop, PendingIntent.FLAG_IMMUTABLE),
        ).build()
        return Notification.Builder(this, TRIP_CHANNEL)
            .setSmallIcon(R.drawable.ic_direction)
            .setContentTitle(getString(R.string.app_name))
            .setContentText(getString(if (guidance) R.string.navigation_running else R.string.tracking))
            .setContentIntent(PendingIntent.getActivity(
                this, 0, Intent(this, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP),
                PendingIntent.FLAG_IMMUTABLE,
            ))
            .setOngoing(true)
            .addAction(stopAction)
            .build()
    }

    override fun onDestroy() {
        owner?.let { trips.stop(it, failed = true) }
        super.onDestroy()
    }

    companion object {
        const val START = "org.aeronavis.app.START"
        const val EXTRA_ID = "trip_id"
        private const val STOP = "org.aeronavis.app.STOP"
        private const val NOTICE = 11
    }
}
