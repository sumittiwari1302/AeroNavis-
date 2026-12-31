package org.aeronavis.app

import android.Manifest.permission.ACCESS_COARSE_LOCATION
import android.Manifest.permission.ACCESS_FINE_LOCATION
import android.Manifest.permission.POST_NOTIFICATIONS
import android.location.Location
import android.location.LocationListener
import android.location.LocationManager
import android.os.Looper
import com.aeronavis.core.fusion.measurements.GnssCandidate
import com.aeronavis.core.fusion.nominal.EnuOrigin
import com.aeronavis.core.navigation.quality.FixQualityState
import com.aeronavis.core.navigation.quality.QualityConfig
import org.aeronavis.app.trip.coordinator.localPosition
import org.aeronavis.app.trip.estimator.TripEstimatorOwner
import java.util.concurrent.ArrayBlockingQueue
import java.util.concurrent.TimeUnit
import android.os.Build
import android.os.SystemClock
import androidx.activity.compose.setContent
import androidx.compose.ui.test.*
import org.aeronavis.app.trip.coordinator.Stage
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.test.platform.app.InstrumentationRegistry
import androidx.test.rule.GrantPermissionRule
import kotlinx.coroutines.runBlocking
import org.aeronavis.regions.AllIndiaCatalog
import org.junit.Assert.*
import org.junit.Assume.assumeTrue
import org.junit.Rule
import org.junit.Test

/** Run each method separately in the disposable .journey build. Never change normal app history. */
class JourneyDeviceTest {
    private val args get() = InstrumentationRegistry.getArguments()
    private val isolated = BuildConfig.APPLICATION_ID == "org.aeronavis.app.journey" &&
        BuildConfig.LAB_CATALOG.isNotEmpty()

    @get:Rule(order = 0)
    val permissions = if (isolated) GrantPermissionRule.grant(*buildList {
        add(ACCESS_COARSE_LOCATION)
        add(ACCESS_FINE_LOCATION)
        if (Build.VERSION.SDK_INT >= 33) add(POST_NOTIFICATIONS)
    }.toTypedArray()) else org.junit.rules.TestRule { base, _ -> base }

    @get:Rule(order = 1) val ui = createAndroidComposeRule<MainActivity>()

    private fun text(label: String, partial: Boolean = false): SemanticsNodeInteraction {
        ui.waitUntil(15000) { ui.onAllNodesWithText(label, partial).fetchSemanticsNodes().isNotEmpty() }
        return ui.onNodeWithText(label, partial)
    }

    private fun tap(label: String, partial: Boolean = false) {
        text(label, partial).performScrollTo().performClick()
    }

    private fun search(field: String, query: String, result: String) {
        ui.onNode(hasSetTextAction() and hasText(field)).performScrollTo().performTextInput(query)
        tap(result, true)
    }

    private fun selectRoute(save: Boolean): LoadedIndiaRegion {
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        val app = instrumentation.targetContext
        val entry = AllIndiaCatalog.load {
            java.util.Base64.getDecoder().decode(BuildConfig.LAB_CATALOG).inputStream()
        }.single()
        val region = runBlocking {
            IndiaRegionController(verifier = IndiaPublisher(BuildConfig.INDIA_PUBLISHER_SPKI))
                .importRegion(entry, app.filesDir.toPath()) {
                    instrumentation.context.assets.open("${entry.regionId}/${entry.version}/pack.zip")
                }
        }
        assertTrue(region is RegionSelectionState.Ready)
        tap("Trip history and privacy")
        text("No saved trip summaries.")
        val toggle = ui.onNode(isToggleable() and hasText("Save optional trip summaries"))
        toggle.assertIsOff()
        if (save) {
            toggle.performClick()
            ui.waitUntil(5000) { ui.onAllNodes(isOn()).fetchSemanticsNodes().isNotEmpty() }
        }
        text("Back").performClick()
        tap("Check local pack", true)
        text("Search offline or tap", true)
        search("Preview start", "Punjab Bhawan", "Punjab Bhawan · road point")
        search("Destination", "Copernicus Marg", "road point 28.6223817, 77.2316893")
        text("Preview · 35 m").assertExists()
        return (region as RegionSelectionState.Ready).region
    }

    /** Controlled UI replay. Replace only the service launch so real GPS cannot mix with replay. */
    @Test fun searchPreviewArriveAndSave() {
        assumeTrue(isolated && args.getString("journey") == "save")
        // Dispose the existing launch composition before installing a new root.
        ui.runOnIdle { ui.activity.setContent {} }
        ui.waitForIdle()
        ui.runOnIdle {
            val activity = ui.activity
            activity.setContent {
                activity.LaunchScreen { id ->
                    val owner = requireNotNull(trips.activeTrip(id))
                    val capture = LocalHistory.begin(activity.applicationContext, id, owner.startedAt)
                    check(trips.attach(id) {
                        val time = SystemClock.elapsedRealtimeNanos()
                        LocalHistory.finish(capture, time, owner.totals(time))
                    })
                }
            }
        }
        val region = selectRoute(save = true)
        try {
            tap("Start guidance")
            val id = requireNotNull(trips.state.value.id)
            val journey = requireNotNull(trips.state.value.journey)
            fun fix(node: String) {
                val point = region.places.getValue(node)
                SystemClock.sleep(1000)
                ui.runOnIdle {
                    trips.location(id, Access.READY, SystemClock.elapsedRealtimeNanos(), point.lat, point.lon, 1.5)
                }
            }
            repeat(3) { fix("10255259256") }
            ui.waitUntil(5000) { journey.value.stage == Stage.GUIDING }
            assertEquals(listOf("10255259256", "10255259262"), journey.value.route?.geometryNodes)
            // Let the position expire without a service tick, then check independent recovery.
            SystemClock.sleep(3100)
            text("Position unavailable").assertExists()
            fix("10255259256")
            text("Verifying GPS recovery").assertExists()
            assertNull(journey.value.instruction)
            assertNull(journey.value.nextDistanceM)
            fix("10255259256")
            assertEquals(Stage.PAUSED, journey.value.stage)
            fix("10255259256")
            assertEquals(Stage.GUIDING, journey.value.stage)
            assertNotNull(journey.value.instruction)
            repeat(3) { fix("10255259262") }
            assertEquals(Stage.ARRIVED, journey.value.stage)
            text("Stop").performClick()
            text("Destination reached").assertExists()
            tap("Done")
            tap("Trip history and privacy")
            text("Saved Summaries (1)").assertExists()
            text("Arrived").assertExists()
        } finally {
            ui.runOnIdle { trips.state.value.id?.let { trips.stop(it) } }
        }
    }

    @Test fun realServiceSurvivesRecreation() {
        assumeTrue(isolated && args.getString("journey") == "live")
        selectRoute(save = false)
        try {
            tap("Start guidance")
            ui.waitUntil(10000) { trips.state.value.phase == Phase.ACTIVE }
            val id = requireNotNull(trips.state.value.id)
            val owner = requireNotNull(trips.activeTrip(id))
            ui.activityRule.scenario.recreate()
            ui.runOnIdle { assertSame(owner, trips.activeTrip(id)) }
            if (args.getString("sustained") == "true") checkCallbacks(id)
            text("Stop").performClick()
            text("Trip stopped").assertExists()
            tap("Done")
            tap("Trip history and privacy")
            text("No saved trip summaries.").assertExists()
        } finally {
            ui.runOnIdle { trips.state.value.id?.let { trips.stop(it) } }
        }
    }

    // Stationary service continuity only. Never store coordinates or infer navigation accuracy.
    private fun checkCallbacks(id: String) {
        var first = -1L
        var last = -1L
        var count = 0
        val deadline = SystemClock.elapsedRealtime() + 150_000
        while (SystemClock.elapsedRealtime() < deadline) {
            val stamp = ui.runOnIdle { requireNotNull(trips.activeTrip(id)).lastCallbackTime }
            if (stamp > last) {
                if (last < 0 || stamp - last > 3_000_000_000L) {
                    first = stamp
                    count = 0
                }
                last = stamp
                count++
                if (count >= 25 && last - first >= 30_000_000_000L) return
            }
            SystemClock.sleep(200)
        }
        fail("No continuous 30 s of GPS callbacks. Latest run had $count distinct timestamps.")
    }

    @Test fun reopenAfterRestartAndDelete() {
        assumeTrue(isolated && args.getString("journey") == "reopen")
        assertEquals(TripState(), trips.state.value)
        tap("Trip history and privacy")
        text("Saved Summaries (1)").assertExists()
        text("Offline guidance").assertExists()
        text("Arrived").assertExists()
        tap("Delete")
        text("No saved trip summaries.").assertExists()
        ui.onNode(isToggleable() and hasText("Save optional trip summaries")).assertIsOn().performClick()
        ui.waitUntil(5000) { ui.onAllNodes(isOn()).fetchSemanticsNodes().isEmpty() }
    }
    /** Real stationary fixes with deliberately withheld observations. No provider or radio changes. */
    @Test fun repeatedRecoveryFromLiveSamples() {
        assumeTrue(isolated && args.getString("journey") == "recovery")
        val manager = requireNotNull(ui.activity.getSystemService(LocationManager::class.java))
        val samples = ArrayBlockingQueue<Location>(8)
        val listener = object : LocationListener {
            override fun onLocationChanged(location: Location) { samples.offer(location) }
            override fun onProviderDisabled(provider: String) = Unit
            override fun onProviderEnabled(provider: String) = Unit
            @Deprecated("API 29")
            override fun onStatusChanged(provider: String?, status: Int, extras: android.os.Bundle?) = Unit
        }
        val config = QualityConfig()
        val now = SystemClock::elapsedRealtimeNanos
        val deadline = SystemClock.elapsedRealtime() + 180_000L
        var last = now()
        var received = 0
        var usable = 0
        fun sample(): Location {
            while (SystemClock.elapsedRealtime() < deadline) {
                val next = samples.poll(1, TimeUnit.SECONDS) ?: continue
                if (next.elapsedRealtimeNanos <= last || androidx.core.location.LocationCompat.isMock(next) ||
                    now() - next.elapsedRealtimeNanos !in 0 until config.outageTimeoutNs) continue
                last = next.elapsedRealtimeNanos
                received++
                return next
            }
            throw AssertionError("GPS recovery deadline reached after $received fresh samples, $usable within accuracy limit")
        }
        manager.requestLocationUpdates(LocationManager.GPS_PROVIDER, 1000L, 0f, listener, Looper.getMainLooper())
        try {
            fun Location.usable(): Boolean {
                if (!hasAccuracy() || accuracy <= 0 || !accuracy.isFinite() || accuracy > config.maxGoodAccuracyM) return false
                usable++
                return true
            }
            var first = sample()
            while (!first.usable()) first = sample()
            val origin = EnuOrigin(first.latitude, first.longitude, 0.0)
            val owner = TripEstimatorOwner("stationary", origin)
            fun accept(fix: Location) = owner.observe(GnssCandidate(fix.elapsedRealtimeNanos,
                localPosition(origin, fix.latitude, fix.longitude), fix.accuracy.toDouble()), now)
            assertTrue(accept(first).authorizesExactManeuver)
            repeat(2) {
                SystemClock.sleep(config.outageTimeoutNs / 1_000_000L + 100)
                owner.tick(now())
                assertEquals(FixQualityState.OUTAGE, owner.uiPoseFlow.value.fixQuality)
                assertFalse(owner.uiPoseFlow.value.authorizesExactManeuver)
                samples.clear()
                last = now()
                var streak = 0
                while (streak < config.recoveryRequiredFixes) {
                    val previous = last
                    val fix = sample()
                    if (last - previous >= config.outageTimeoutNs) streak = 0
                    if (!fix.usable()) {
                        owner.rejectWeakFix(last, fix.accuracy.toDouble(), now)
                        assertFalse(owner.uiPoseFlow.value.authorizesExactManeuver)
                        streak = 0
                        continue
                    }
                    val count = owner.counters.acceptedGnss
                    val pose = accept(fix)
                    streak = if (owner.counters.acceptedGnss > count) streak + 1 else 0
                    if (streak < config.recoveryRequiredFixes) assertFalse(pose.authorizesExactManeuver)
                    else assertTrue(pose.authorizesExactManeuver)
                }
            }
        } finally {
            manager.removeUpdates(listener)
            samples.clear()
        }
    }
}
