package org.aeronavis.app

import android.os.SystemClock
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import org.aeronavis.driving.Marker
import org.aeronavis.driving.Diagram
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.StateFlow
import org.aeronavis.app.trip.coordinator.Journey
import org.aeronavis.driving.DrivingScreen
import org.aeronavis.app.trip.estimator.ParkedCheck

/** Shared by preview and notification re-entry. The service alone owns the trip. */
@Composable
internal fun ActiveDrive(journey: StateFlow<Journey>) {
    val live by journey.collectAsState()
    val now by produceState(SystemClock.elapsedRealtimeNanos(), live.lastReliableNs) {
        while (true) {
            val time = SystemClock.elapsedRealtimeNanos()
            value = time
            val age = (time - (live.lastReliableNs ?: time)).coerceAtLeast(0L)
            delay(1000L - (age / 1_000_000L) % 1000L)
        }
    }
    val view = live.drivingView(maxOf(now, SystemClock.elapsedRealtimeNanos()))
    val motion = trips.motion(live.tripId)
    val health = motion?.health
    androidx.compose.foundation.layout.Column {
        val rate = if (health != null && now - health.lastNs in 0..300_000_000L && health.pairHz > 0)
            "IMU ${health.pairHz} Hz · gaps ${health.gaps} · dropped ${health.drops}" else "IMU unavailable"
        val quality = trips.activeTrip(live.tripId)?.qualityState()
        val fused = trips.activeTrip(live.tripId)?.fused() == true
        val mode = if (fused) "Mounted IMU + satellite" else "Satellite only"
        androidx.compose.material3.Text("$mode · ${quality ?: "Waiting"} · $rate")
        val check = when (motion?.parkedCheck) {
            ParkedCheck.COLLECTING -> "Checking gyro · remain parked"
            ParkedCheck.READY -> if (fused) null else "Waiting for verified forward motion"
            ParkedCheck.REJECTED -> "Gyro check unavailable · no correction applied"
            else -> null
        }
        if (check != null) androidx.compose.material3.Text(check)
        val region = trips.activeTrip(live.tripId)?.mapRegion
        val content: (@Composable (Modifier) -> Unit)? = if (region == null) null else { modifier ->
            Column(modifier) {
                val route = live.route?.geometryNodes.orEmpty()
                OfflineMap(region, Modifier.weight(1f).fillMaxWidth(), route, route.lastOrNull(),
                    position = view.point.takeIf { view.marker == Marker.LIVE },
                    fallback = { Diagram(view, Modifier.weight(1f)) })
                androidx.compose.material3.Text(view.map.credits)
            }
        }
        DrivingScreen(view, content) { trips.stop(live.tripId) }
    }
}
