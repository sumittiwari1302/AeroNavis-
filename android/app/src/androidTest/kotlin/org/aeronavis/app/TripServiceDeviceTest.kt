package org.aeronavis.app

import android.Manifest.permission.ACCESS_COARSE_LOCATION
import android.Manifest.permission.ACCESS_FINE_LOCATION
import android.Manifest.permission.POST_NOTIFICATIONS
import android.app.NotificationManager
import android.os.Build
import android.content.Intent
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.Assume.assumeTrue
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isToggleable
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.test.rule.GrantPermissionRule
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test

class TripServiceDeviceTest {
    @get:Rule(order = 0)
    val permissions: GrantPermissionRule = GrantPermissionRule.grant(
        *buildList {
            add(ACCESS_COARSE_LOCATION)
            add(ACCESS_FINE_LOCATION)
            if (Build.VERSION.SDK_INT >= 33) add(POST_NOTIFICATIONS)
        }.toTypedArray(),
    )

    @get:Rule(order = 1)
    val ui = createAndroidComposeRule<MainActivity>()

    private fun tap(label: Int) {
        ui.onNodeWithText(ui.activity.getString(label)).performScrollTo().performClick()
    }

    /** Opt-in stationary callback check. No coordinates are recorded. */
    @Test fun foregroundServiceReceivesLiveGps() {
        assumeTrue(BuildConfig.LAB_CATALOG.isNotEmpty() &&
            InstrumentationRegistry.getArguments().getString("liveGps") == "true")
        val id = ui.runOnIdle {
            assertEquals(Access.READY, ui.activity.locationAccess())
            trips.preview()
            requireNotNull(trips.start(Access.READY, true))
        }
        try {
            ui.runOnIdle {
                ui.activity.startForegroundService(Intent(ui.activity, TripService::class.java).apply {
                    action = TripService.START
                    putExtra(TripService.EXTRA_ID, id)
                })
            }
            ui.waitUntil(5000) { trips.state.value.phase != Phase.STARTING }
            ui.waitUntil(120_000) {
                val state = trips.state.value
                assertEquals(Phase.ACTIVE, state.phase)
                assertEquals(id, state.id)
                state.receivedFix
            }
        } finally {
            ui.runOnIdle { trips.stop(id) }
        }
    }

    @Test fun historyIsReachableFromBrowse() {
        ui.onNodeWithText("Trip history and privacy").performScrollTo().performClick()
        ui.waitUntil(10000) {
            ui.onAllNodesWithText("Save optional trip summaries").fetchSemanticsNodes().isNotEmpty()
        }
        val toggle = ui.onNode(isToggleable() and hasText("Save optional trip summaries") and
            hasText("Off by default", substring = true))
        toggle.performScrollTo().assertExists()
        ui.onNodeWithText("Back").performClick()
        ui.onNodeWithText("Trip history and privacy").assertExists()
    }

    /** Run only on a disposable emulator with pilot-1 installed and mock locations enabled. */
    @Suppress("DEPRECATION")
    @Test fun offlinePilotPausesAndRecoversOnIndependentFixes() {
        val args = androidx.test.platform.app.InstrumentationRegistry.getArguments()
        org.junit.Assume.assumeTrue(args.getString("syntheticPilot") == "true" &&
            Build.MODEL.contains("Android SDK"))
        val manager = requireNotNull(ui.activity.getSystemService(android.location.LocationManager::class.java))
        val gps = android.location.LocationManager.GPS_PROVIDER
        fun click(text: String) {
            ui.waitUntil(10000) { ui.onAllNodesWithText(text).fetchSemanticsNodes().isNotEmpty() }
            ui.onNodeWithText(text).performScrollTo().performClick()
        }
        fun stage() = trips.state.value.journey?.value?.stage
        val guiding = org.aeronavis.app.trip.coordinator.Stage.GUIDING
        val paused = org.aeronavis.app.trip.coordinator.Stage.PAUSED
        fun station() {
            manager.setTestProviderLocation(gps, android.location.Location(gps).apply {
                longitude = 77.257
                latitude = 28.6292083333
                accuracy = 4f
                time = System.currentTimeMillis()
                elapsedRealtimeNanos = android.os.SystemClock.elapsedRealtimeNanos()
            })
            android.os.SystemClock.sleep(1100)
        }
        manager.addTestProvider(gps,false,true,false,false,true,true,true,
            android.location.Criteria.POWER_LOW,android.location.Criteria.ACCURACY_FINE)
        try {
            manager.setTestProviderEnabled(gps,true)
            click(ui.activity.getString(R.string.debug_routes))
            click("Preview route")
            ui.waitUntil(10000) { ui.onAllNodesWithText("Proceed from B to C").fetchSemanticsNodes().isNotEmpty() }
            click("Start guidance")
            ui.waitUntil(10000) { trips.state.value.phase == Phase.ACTIVE }
            repeat(4) { station() }
            assertEquals(guiding,stage())
            ui.waitUntil(6000) { stage() == paused }
            org.junit.Assert.assertNull(trips.state.value.journey?.value?.instruction)
            repeat(2) {
                station()
                assertEquals(paused,stage())
            }
            station()
            assertEquals(guiding,stage())
            ui.onNodeWithText("Stop").performClick()
            ui.waitUntil(10000) { ui.onAllNodesWithText("Trip stopped").fetchSemanticsNodes().isNotEmpty() }
            assertEquals(Phase.BROWSE,trips.state.value.phase)
            ui.onNodeWithText("Done").performClick()
        } finally {
            ui.runOnIdle { trips.state.value.id?.let { trips.stop(it) } }
            manager.removeTestProvider(gps)
        }
    }

    @Test
    fun recreateThenStopUsingPublishedNotification() {
        val manager = requireNotNull(ui.activity.getSystemService(NotificationManager::class.java))
        fun notices() = manager.activeNotifications.filter { it.notification.channelId == TRIP_CHANNEL }
        assertEquals(Access.READY, ui.activity.locationAccess())
        assertEquals(Phase.BROWSE, trips.state.value.phase)
        tap(R.string.preview)
        tap(R.string.start)
        tap(R.string.confirm)
        try {
            ui.waitUntil(15_000) { trips.state.value.phase == Phase.ACTIVE && notices().size == 1 }
            val id = requireNotNull(trips.state.value.id)
            ui.activityRule.scenario.recreate()
            ui.waitForIdle()
            assertEquals(id, trips.state.value.id)
            val action = notices().single().notification.actions.single()
            assertEquals(ui.activity.getString(R.string.stop), action.title.toString())
            action.actionIntent.send()
            ui.waitUntil(10_000) { trips.state.value.phase == Phase.BROWSE && notices().isEmpty() }
        } finally {
            ui.runOnIdle { trips.state.value.id?.let { trips.stop(it) } }
        }
    }
}
