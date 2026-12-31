package org.aeronavis.app

import android.Manifest.permission.ACCESS_COARSE_LOCATION
import android.Manifest.permission.ACCESS_FINE_LOCATION
import android.app.Application
import android.content.Intent
import android.os.Bundle
import android.os.SystemClock
import androidx.lifecycle.Lifecycle
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.ensureActive
import android.provider.Settings
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.viewModels
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import com.aeronavis.core.voice.VoiceLanguage
import com.aeronavis.core.voice.VoiceGateway
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import androidx.room.Room
import com.google.gson.JsonParser
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.aeronavis.maps.search.LocalSearch
import org.aeronavis.maps.search.Point
import org.aeronavis.preview.LocationRequirement
import org.aeronavis.preview.PreviewAction
import org.aeronavis.preview.PreviewController
import org.aeronavis.preview.PreviewPhase
import org.aeronavis.preview.PreviewScreen
import org.aeronavis.preview.PreviewState
import org.aeronavis.regions.LocalMap
import org.aeronavis.regions.PilotCatalog
import org.aeronavis.storage.regions.RegionDatabase
import org.aeronavis.storage.regions.RegionLease
import org.aeronavis.storage.regions.RegionRepository
import java.nio.file.Files
import kotlin.io.path.readText

/** Debug-only route preview screen wired to #31 lease, #32 search, and #33 LocalCarRouter. */
class PreviewActivity : ComponentActivity() {
    private val model by viewModels<PreviewModel>()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContent {
            val state by model.state.collectAsState()
            val locationPermission = rememberLauncherForActivityResult(
                ActivityResultContracts.RequestMultiplePermissions()
            ) { /* User may retry Start guidance after updating permission. */ }

            MaterialTheme {
                val trip by trips.state.collectAsState()
                val journey = trip.journey
                var translate by remember(state.route?.requestId, trip.id) { mutableStateOf(false) }
                val language = deviceTranslationLanguage()
                var speak by remember { mutableStateOf(false) }
                val proxy = BuildConfig.VOICE_PROXY_ORIGIN
                var token by remember { mutableStateOf("") }
                val gateway = remember(proxy, token) {
                    if (proxy.isEmpty() || !VoiceGateway.validToken(token)) null else VoiceGateway(proxy, token)
                }
                fun start(parkedAtNs: Long? = null) {
                    model.requestStartGuidance(
                        currentLocationRequirement(), state.route?.requestId, language.takeIf { translate }, gateway, parkedAtNs
                    ) { lifecycle.currentState == Lifecycle.State.RESUMED }
                }
                if (journey != null) {
                    if (speak) SpokenGuidance(journey, gateway?.speech) { online() }
                    ActiveDrive(journey)
                } else if (!historyPanel()) PreviewScreen(state, beforeStart = {
                    if (proxy.isNotEmpty()) {
                        GatewayCredential(proxy, token) { token = it }
                    }
                    if (state.routePhase == PreviewPhase.READY) {
                        androidx.compose.material3.TextButton(onClick = { start(SystemClock.elapsedRealtimeNanos()) }) {
                            androidx.compose.material3.Text(
                                "I’m parked with the phone mounted. Start guidance and check the gyro. Stay still for 5 seconds."
                            )
                        }
                        androidx.compose.material3.TextButton(onClick = { speak = !speak }) {
                            androidx.compose.material3.Text(if (speak) "Mute directions" else if (gateway == null)
                                "Speak directions locally" else "Speak directions via Sarvam when online or locally offline")
                        }
                    } else if (gateway != null) VoiceQuery(gateway, language) {
                        model.confirmVoiceQuery(it)
                    }
                    if (gateway != null && language != null && state.routePhase == PreviewPhase.READY) {
                        TranslationOption(language, translate) { translate = it }
                    }
                }) { action ->
                    when (action) {
                        PreviewAction.Back -> finish()
                        PreviewAction.RequestPermission -> locationPermission.launch(
                            arrayOf(ACCESS_FINE_LOCATION, ACCESS_COARSE_LOCATION)
                        )
                        PreviewAction.OpenLocationSettings -> startActivity(
                            Intent(Settings.ACTION_LOCATION_SOURCE_SETTINGS)
                        )
                        PreviewAction.StartGuidance -> start()
                        else -> model.handle(action)
                    }
                }
            }
        }
    }

    private fun currentLocationRequirement(): LocationRequirement = when (locationAccess()) {
        Access.DENIED -> LocationRequirement.DENIED
        Access.APPROXIMATE -> LocationRequirement.APPROXIMATE
        Access.DISABLED -> LocationRequirement.DISABLED
        Access.READY -> LocationRequirement.READY_NO_LIVE_FIX
    }
}

class PreviewModel(private val app: Application) : AndroidViewModel(app) {
    val state = MutableStateFlow(
        PreviewState(
            routePhase = PreviewPhase.EMPTY,
            errorTitle = null,
            errorExplanation = null
        )
    )
    private var controller: PreviewController? = null
    private var repository: RegionRepository? = null
    private var startJob: kotlinx.coroutines.Job? = null
    private val releases = mutableListOf<CompletableDeferred<Unit>>()

    init {
        viewModelScope.launch {
            val root = app.noBackupFilesDir.toPath().resolve("region-demo")
            val staging = root.resolve("staging")
            var repo: RegionRepository? = null
            var lease: RegionLease? = null
            try {
                withContext(Dispatchers.IO) {
                    val r = RegionRepository.open(
                        root.resolve("catalog"),
                        staging,
                        PilotCatalog.verifier,
                        builder = { Room.databaseBuilder(app, RegionDatabase::class.java, it.toString()) },
                        checks = LocalMap.Companion::verify
                    )
                    repo = r
                    lease = r.pin(PilotCatalog.offers.first().region)
                }
                repository = repo
                val pinnedLease = lease
                if (pinnedLease == null) {
                    state.value = PreviewState(
                        routePhase = PreviewPhase.EMPTY,
                        errorTitle = "No offline region installed",
                        errorExplanation = "Open Manage offline maps first to install a verified pilot pack."
                    )
                    return@launch
                }

                val snapshot = pinnedLease.snapshot
                val graph = withContext(Dispatchers.IO) { PilotGraph(snapshot) }
                val (rings, credits, placeNodes) = withContext(Dispatchers.IO) {
                    val dir = snapshot.directory
                    val manifest = JsonParser.parseString(dir.resolve("manifest.json").readText()).asJsonObject
                    val rings = manifest["coverage_polygon"].asJsonArray.map { ring ->
                        ring.asJsonArray.map { pair ->
                            val arr = pair.asJsonArray
                            Point(arr[0].asDouble, arr[1].asDouble)
                        }
                    }
                    val credits = dir.resolve("ATTRIBUTION.txt").readText().trim()
                    val placeNodes = readPlaceNodes(dir.resolve("search/names.json"))
                    Triple(rings, credits, placeNodes)
                }
                val search = LocalSearch.open(pinnedLease, canDisplay = { true }) { _, node -> graph.points[node] }
                val ctrl = PreviewController(
                    scope = viewModelScope,
                    snapshot = snapshot,
                    search = search,
                    planner = graph.planner,
                    nodePoints = graph.points,
                    credits = credits,
                    coverageRings = rings,
                    placeNodes = placeNodes
                )
                // Explicitly labelled sample planning endpoints. Live routing never reads this start.
                ctrl.selectManualStart(graph.points.getValue("B"), "Sample station", "B")
                ctrl.dropDestinationPin(graph.points.getValue("A"), "Pragati Maidan", "A")
                controller = ctrl
                ctrl.state.collect { state.value = it }
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                state.value = PreviewState(
                    routePhase = PreviewPhase.FAILED,
                    errorTitle = "Preview unavailable",
                    errorExplanation = "Could not open the pinned offline region for route preview."
                )
            } finally {
                withContext(NonCancellable + Dispatchers.IO) {
                    startJob?.join()
                    controller?.close()
                    lease?.close()
                    releases.forEach { it.await() }
                    repo?.close()
                }
                controller = null
            }
        }
    }

    private fun readPlaceNodes(namesPath: java.nio.file.Path): Map<String, String> {
        if (!Files.isRegularFile(namesPath)) return emptyMap()
        val places = JsonParser.parseString(namesPath.readText()).asJsonObject["places"]?.asJsonArray ?: return emptyMap()
        val map = mutableMapOf<String, String>()
        for (el in places) {
            val row = el.asJsonObject
            val node = row["node"]?.takeIf { it.isJsonPrimitive }?.asString ?: continue
            val key = row["id"]?.takeIf { it.isJsonPrimitive }?.asString ?: node
            map[key] = node
        }
        return map
    }

    fun confirmVoiceQuery(text: String) = checkNotNull(controller).submitQuery(text)

    fun handle(action: PreviewAction) {
        val ctrl = controller ?: return
        when (action) {
            is PreviewAction.QueryChanged -> ctrl.submitQuery(action.query)
            is PreviewAction.SelectPlace -> ctrl.selectDestinationPlace(action.place)
            is PreviewAction.DropPin -> ctrl.dropDestinationPin(action.point, action.label)
            PreviewAction.PreviewRoute -> ctrl.requestRoutePreview()
            PreviewAction.DismissGuidanceGate -> ctrl.dismissGuidanceGate()
            else -> Unit
        }
    }

    fun requestStartGuidance(
        access: LocationRequirement, requestId: Long?, language: VoiceLanguage?,
        gateway: VoiceGateway?, parkedAtNs: Long?, visible: () -> Boolean
    ) {
        val ctrl = controller ?: return
        val repo = repository ?: return
        val preview = ctrl.state.value
        if (requestId == null || preview.routePhase != PreviewPhase.READY ||
            access != LocationRequirement.READY_NO_LIVE_FIX) {
            ctrl.requestStartGuidance(access)
            return
        }
        if (startJob?.isActive == true || trips.state.value.id != null) return
        startJob = viewModelScope.launch {
            var pin: RegionLease? = null
            var handedOff = false
            try {
                val graph = withContext(Dispatchers.IO) {
                    val acquired = requireNotNull(repo.pin(preview.regionId))
                    pin = acquired
                    PilotGraph(acquired.snapshot)
                }
                ensureActive()
                val acquired = requireNotNull(pin)
                val done = CompletableDeferred<Unit>()
                val plan = graph.plan(ctrl.state.value, requestId) {
                    try { acquired.close() } finally { done.complete(Unit) }
                } ?: error("Preview changed")
                val configured = plan.copy(translation = gateway?.let { session -> language?.let { app.tripTranslation(it, session) } }, parkedAtNs = parkedAtNs)
                val id = trips.startGuidance(configured, visible(), Dispatchers.Main.immediate,
                    SystemClock::elapsedRealtimeNanos, app::locationAccess) ?: return@launch
                handedOff = true
                releases.removeAll { it.isCompleted }
                releases.add(done)
                try {
                    checkNotNull(app.startForegroundService(Intent(app, TripService::class.java).apply {
                        action = TripService.START
                        putExtra(TripService.EXTRA_ID, id)
                    }))
                } catch (failure: RuntimeException) {
                    trips.stop(id, failed = true)
                    throw failure
                }
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                state.value = ctrl.state.value.copy(errorTitle = "Start unavailable",
                    errorExplanation = "Check the installed map and preview the route again.")
            } finally {
                if (!handedOff) withContext(NonCancellable + Dispatchers.IO) { pin?.close() }
            }
        }
    }
}
