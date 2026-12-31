package org.aeronavis.app

import android.app.Notification
import android.app.NotificationManager
import android.content.Intent
import android.graphics.RectF
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import android.os.SystemClock
import kotlin.math.abs
import kotlinx.coroutines.Dispatchers
import org.aeronavis.app.trip.coordinator.Pause
import org.aeronavis.app.trip.coordinator.Stage
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import android.view.View
import android.view.ViewGroup
import androidx.activity.compose.setContent
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.test.platform.app.InstrumentationRegistry
import java.nio.file.Files
import kotlinx.coroutines.runBlocking
import org.aeronavis.regions.AllIndiaCatalog
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Rule
import org.junit.Test
import org.maplibre.android.maps.MapView

/** Uses only the isolated lab build and a private test install. Run in airplane mode. */
class OfflineMapDeviceTest {
    @get:Rule val ui = createAndroidComposeRule<MainActivity>()

    private fun findMap(view: View): MapView? {
        if (view is MapView) return view
        if (view is ViewGroup) for (i in 0 until view.childCount) {
            findMap(view.getChildAt(i))?.let { return it }
        }
        return null
    }

    private fun withDelhi(block: (LoadedIndiaRegion) -> Unit) {
        assumeTrue(BuildConfig.LAB_CATALOG.isNotEmpty())
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        val catalog = AllIndiaCatalog.load {
            java.util.Base64.getDecoder().decode(BuildConfig.LAB_CATALOG).inputStream()
        }
        val entry = catalog.single()
        val scratch = Files.createTempDirectory(instrumentation.targetContext.cacheDir.toPath(), "osm-map")
        try {
            val result = runBlocking {
                IndiaRegionController(verifier = IndiaPublisher(BuildConfig.INDIA_PUBLISHER_SPKI))
                    .importRegion(entry, scratch) {
                        instrumentation.context.assets.open("${entry.regionId}/${entry.version}/pack.zip")
                    }
            }
            val region = (result as RegionSelectionState.Ready).region
            block(region)
        } finally {
            ui.runOnIdle { ui.activity.setContent {} }
            ui.waitForIdle()
            scratch.toFile().deleteRecursively()
        }
    }

    private val instrumentation get() = InstrumentationRegistry.getInstrumentation()

    @Test fun failedGuidanceLaunchExplainsReturnToBrowse() = withDelhi { region ->
        val preview = requireNotNull(region.preview("9006449827", "6345186416"))
        ui.runOnIdle {
            val id = requireNotNull(trips.startGuidance(preview.plan, true, Dispatchers.Main.immediate,
                SystemClock::elapsedRealtimeNanos) { Access.READY })
            trips.stop(id, failed = true)
        }
        ui.onNodeWithText("Guidance could not start", substring = true).assertExists()
        ui.onNodeWithText("Dismiss").performScrollTo().performClick()
        ui.onNodeWithText("Guidance could not start", substring = true).assertDoesNotExist()
    }

    /** Exercise real service teardown without changing system permissions or saving test history. */
    @Test fun guidanceInterruptionShowsSummary() = withDelhi { region ->
        assumeTrue(InstrumentationRegistry.getArguments().getString("liveJourney") == "true")
        val app = ui.activity.applicationContext
        assumeTrue(!runBlocking { LocalHistory.open(app).settingsState.historyEnabled })
        val manager = requireNotNull(app.getSystemService(NotificationManager::class.java))
        fun notices() = manager.activeNotifications.filter { it.notification.channelId == TRIP_CHANNEL }
        val preview = requireNotNull(region.preview("9006449827", "6345186416"))
        val id = ui.runOnIdle {
            requireNotNull(trips.startGuidance(preview.plan, true, Dispatchers.Main.immediate,
                SystemClock::elapsedRealtimeNanos, ui.activity::locationAccess))
        }
        try {
            ui.runOnIdle {
                ui.activity.startForegroundService(Intent(ui.activity, TripService::class.java).apply {
                    action = TripService.START
                    putExtra(TripService.EXTRA_ID, id)
                })
            }
            ui.waitUntil(15000) { trips.state.value.phase == Phase.ACTIVE && notices().size == 1 }
            val text = notices().single().notification.extras.getCharSequence(Notification.EXTRA_TEXT)
            assertTrue(text.toString().contains("Offline navigation"))
            ui.runOnIdle { trips.checkAccess(id, Access.DISABLED) }
            ui.waitUntil(10000) {
                notices().isEmpty() && ui.onAllNodesWithText("Trip interrupted").fetchSemanticsNodes().isNotEmpty()
            }
            assertEquals("Interrupted", LocalHistory.completion.value?.endReason)
            ui.onNodeWithText("Done").performScrollTo().performClick()
            ui.onNodeWithText("Trip history and privacy").assertExists()
        } finally {
            ui.runOnIdle { trips.stop(id) }
        }
    }

    @Test fun signedDelhiRoadsAndRouteAreRendered() = withDelhi { region ->
        val preview = requireNotNull(region.preview("9006449827", "6345186416"))
        val route = preview.route.geometryNodes
        ui.runOnIdle {
            ui.activity.setContent {
                OfflineMap(region.tripMap(), Modifier.fillMaxSize(), route, route.last(), onPin = { _, _ -> })
            }
        }
        var rendered = false
        ui.waitUntil(30_000) {
            instrumentation.runOnMainSync {
                val view = findMap(ui.activity.window.decorView) ?: return@runOnMainSync
                val bounds = RectF(0f, 0f, view.width.toFloat(), view.height.toFloat())
                view.getMapAsync { map ->
                    if (map.style?.isFullyLoaded == true) {
                        rendered = listOf("roads", "route", "destination").all {
                            map.queryRenderedFeatures(bounds, it).isNotEmpty()
                        }
                    }
                }
            }
            rendered
        }
        assertTrue(rendered)
    }

    /** Replay at the controller boundary. Never replace the device location provider. */
    @Test fun offlineJourneyTracksReroutesAndArrives() = withDelhi { region ->
        val a = "10255351901"
        val b = "6153253304"
        val c = "10255351897"
        val detour = "267197829"
        val preview = requireNotNull(region.preview(a, c))
        val id = ui.runOnIdle {
            requireNotNull(trips.startGuidance(preview.plan, true, Dispatchers.Main.immediate,
                SystemClock::elapsedRealtimeNanos) { Access.READY }).also {
                check(trips.attach(it) {})
            }
        }
        try {
            val journey = requireNotNull(trips.state.value.journey)
            fun fix(node: String) {
                val point = region.places.getValue(node)
                SystemClock.sleep(900)
                instrumentation.runOnMainSync {
                    trips.location(id, Access.READY, SystemClock.elapsedRealtimeNanos(), point.lat, point.lon, 1.5)
                }
            }
            fun checkCamera(node: String) {
                val point = region.places.getValue(node)
                var seen = false
                ui.waitUntil(5000) {
                    instrumentation.runOnMainSync {
                        val view = findMap(ui.activity.window.decorView) ?: return@runOnMainSync
                        view.getMapAsync { map ->
                            val target = map.cameraPosition.target
                            val bounds = RectF(0f, 0f, view.width.toFloat(), view.height.toFloat())
                            seen = map.style?.isFullyLoaded == true && target != null &&
                                abs(target.latitude - point.lat) < 0.00001 &&
                                abs(target.longitude - point.lon) < 0.00001 &&
                                map.queryRenderedFeatures(bounds, "position").isNotEmpty()
                        }
                    }
                    seen
                }
            }
            repeat(3) { fix(a) }
            ui.waitUntil(3000) { journey.value.stage == Stage.GUIDING }
            val initial = requireNotNull(journey.value.route)
            assertEquals(listOf(a, b, c), initial.geometryNodes)
            checkCamera(a)
            fix(b)
            checkCamera(b)
            fix(detour)
            assertEquals(Stage.PAUSED, journey.value.stage)
            assertEquals(Pause.OFF_ROUTE, journey.value.reason)
            assertNull(journey.value.instruction)
            repeat(2) { fix(detour) }
            ui.waitUntil(3000) { journey.value.stage == Stage.GUIDING }
            val replacement = requireNotNull(journey.value.route)
            assertTrue(replacement.requestId > initial.requestId)
            assertEquals(listOf(detour, b, c), replacement.geometryNodes)
            checkCamera(detour)
            fix(b)
            fix(c)
            assertEquals(Stage.PAUSED, journey.value.stage)
            assertEquals(Pause.ARRIVAL_CHECK, journey.value.reason)
            repeat(2) { fix(c) }
            assertEquals(Stage.ARRIVED, journey.value.stage)
        } finally {
            ui.runOnIdle { trips.stop(id) }
        }
    }
}
