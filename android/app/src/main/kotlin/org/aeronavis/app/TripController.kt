package org.aeronavis.app

import java.util.UUID
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.flow.StateFlow
import org.aeronavis.app.trip.coordinator.Journey
import org.aeronavis.app.trip.coordinator.LivePlan
import org.aeronavis.app.trip.coordinator.TripCoordinator
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow

internal enum class Access { DENIED, APPROXIMATE, DISABLED, READY }
internal enum class Phase { BROWSE, PREVIEW, STARTING, ACTIVE }

internal data class TripState(
    val phase: Phase = Phase.BROWSE,
    val id: String? = null,
    val failed: Boolean = false,
    val receivedFix: Boolean = false,
    val journey: StateFlow<Journey>? = null,
)

// Activity events, service commands and location callbacks all run on the main thread.
// A fresh process always starts in Browse. Nothing replays a Start command.
internal class TripController {
    private val mutable = MutableStateFlow(TripState())
    val state = mutable.asStateFlow()
    private var release: (() -> Unit)? = null

    private var coordinator: TripCoordinator? = null

    fun startGuidance(
        plan: LivePlan, visible: Boolean, dispatcher: CoroutineDispatcher,
        now: () -> Long, access: () -> Access
    ): String? {
        if (!visible || access() != Access.READY || state.value.phase != Phase.BROWSE) return null
        val id = UUID.randomUUID().toString()
        val live = TripCoordinator(id, plan, dispatcher, now, {
            state.value.id == id && state.value.phase == Phase.ACTIVE && access() == Access.READY
        })
        coordinator = live
        mutable.value = TripState(Phase.STARTING, id, journey = live.state)
        return id
    }

    fun activeTrip(id: String) = coordinator?.takeIf { state.value.id == id }

    fun motion(id: String) = coordinator?.motion?.takeIf { state.value.id == id }

    fun location(id: String, access: Access, time: Long, lat: Double, lon: Double, accuracy: Double,
        declination: Double? = null, speed: Double? = null, course: Double? = null) {
        onFix(id, access)
        if (state.value.id == id && state.value.phase == Phase.ACTIVE) {
            coordinator?.location(time, lat, lon, accuracy, declination, speed, course)
        }
    }

    fun tick(id: String) {
        if (state.value.id == id) coordinator?.tick()
    }

    fun preview() {
        if (state.value.phase == Phase.BROWSE) mutable.value = TripState(Phase.PREVIEW)
    }

    fun start(access: Access, visible: Boolean): String? {
        if (!visible || access != Access.READY || state.value.phase != Phase.PREVIEW) return null
        val id = UUID.randomUUID().toString()
        mutable.value = TripState(Phase.STARTING, id)
        return id
    }

    fun attach(id: String, cleanup: () -> Unit): Boolean {
        val current = state.value
        if (current.id != id || current.phase != Phase.STARTING) return false
        release = cleanup
        mutable.value = current.copy(phase = Phase.ACTIVE)
        return true
    }

    fun checkAccess(id: String, access: Access): Boolean {
        if (state.value.id != id) return false
        if (access == Access.READY) return true
        stop(id, failed = true)
        return false
    }

    fun onFix(id: String, access: Access) {
        if (checkAccess(id, access) && state.value.phase == Phase.ACTIVE) {
            mutable.value = state.value.copy(receivedFix = true)
        }
    }

    fun dismissLaunchFailure() {
        val current = state.value
        if (current.phase == Phase.BROWSE && current.failed) mutable.value = current.copy(failed = false)
    }

    fun stop(id: String, failed: Boolean = false) {
        if (state.value.id != id) return
        val cleanup = release
        release = null
        val live = coordinator
        coordinator = null
        // Attached guidance reports interruptions in the final summary. A failed
        // launch before attachment has no history capture to produce that summary.
        mutable.value = when {
            failed && live == null -> TripState(Phase.PREVIEW, failed = true)
            else -> TripState(failed = failed && cleanup == null)
        }
        if (live == null) cleanup?.invoke() else live.stop(interrupted = failed) { cleanup?.invoke() }
    }
}

internal val trips = TripController()
