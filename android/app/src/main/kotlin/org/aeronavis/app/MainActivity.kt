package org.aeronavis.app

import android.Manifest.permission.ACCESS_COARSE_LOCATION
import android.Manifest.permission.ACCESS_FINE_LOCATION
import android.Manifest.permission.POST_NOTIFICATIONS
import android.content.Intent
import android.location.Location
import android.location.LocationListener
import android.location.LocationManager
import androidx.compose.runtime.DisposableEffect
import androidx.lifecycle.LifecycleEventObserver
import android.os.Build
import android.os.SystemClock
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.key
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import android.os.Bundle
import android.provider.Settings
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.core.net.toUri
import androidx.lifecycle.Lifecycle
import java.util.Locale
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import org.aeronavis.regions.IndiaRegionEntry
import org.aeronavis.app.trip.coordinator.roadCues

class MainActivity : ComponentActivity() {
    private var access by mutableStateOf(Access.DENIED)
    private var speakLocally by mutableStateOf(false)
    private var notices by mutableStateOf(false)
    private val locationRequest = registerForActivityResult(
        ActivityResultContracts.RequestMultiplePermissions(),
    ) { refresh() }
    private val notificationRequest = registerForActivityResult(
        ActivityResultContracts.RequestPermission(),
    ) { refresh() }

    override fun onResume() {
        super.onResume()
        refresh()
    }

    private fun refresh() {
        access = locationAccess()
        notices = notificationsVisible()
        trips.state.value.id?.let { trips.checkAccess(it, access) }
    }

    private fun beginTrip() {
        refresh()
        val id = trips.start(access, lifecycle.currentState == Lifecycle.State.RESUMED) ?: return
        launchService(id)
    }

    private fun launchService(id: String) {
        try {
            val component = startForegroundService(Intent(this, TripService::class.java).apply {
                action = TripService.START
                putExtra(TripService.EXTRA_ID, id)
            })
            if (component == null) trips.stop(id, failed = true)
        } catch (_: SecurityException) {
            trips.stop(id, failed = true)
        } catch (_: IllegalStateException) {
            trips.stop(id, failed = true)
        }
    }

    private fun appSettings() {
        startActivity(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, "package:$packageName".toUri()))
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContent { LaunchScreen() }
    }

    @Composable
    internal fun LaunchScreen(startServiceForTrip: (String) -> Unit = ::launchService) {
        MaterialTheme(
            colorScheme = lightColorScheme(
                primary = Color(0xFF1D4ED8),
                surface = Color(0xFFF8FAFC),
                onSurface = Color(0xFF0F172A),
            ),
        ) {
            val trip by trips.state.collectAsState()
            val journey = trip.journey
            if (journey != null) {
                if (speakLocally) SpokenGuidance(journey)
                ActiveDrive(journey)
                return@MaterialTheme
            }
            if (trip.phase == Phase.BROWSE && historyPanel()) return@MaterialTheme
            Surface(Modifier.fillMaxSize()) {
                Column(
                    modifier = Modifier.safeDrawingPadding()
                        .verticalScroll(rememberScrollState())
                        .padding(24.dp),
                    verticalArrangement = Arrangement.spacedBy(16.dp, Alignment.CenterVertically),
                ) {
                    Text(
                        stringResource(R.string.app_name),
                        style = MaterialTheme.typography.titleLarge,
                        color = MaterialTheme.colorScheme.primary,
                    )
                    when (trip.phase) {
                        Phase.BROWSE -> {
                            if (trip.failed) {
                                Text(stringResource(R.string.guidance_launch_failed), color = MaterialTheme.colorScheme.error)
                                TextButton(onClick = trips::dismissLaunchFailure) {
                                    Text(stringResource(R.string.dismiss_failure))
                                }
                            }
                            val scope = rememberCoroutineScope()
                            var regionQuery by rememberSaveable { mutableStateOf("") }
                            val regionController = remember {
                                IndiaRegionController(
                                    catalogProvider = {
                                        if (BuildConfig.LAB_CATALOG.isEmpty()) org.aeronavis.regions.AllIndiaCatalog.load()
                                        else org.aeronavis.regions.AllIndiaCatalog.load {
                                            java.util.Base64.getDecoder().decode(BuildConfig.LAB_CATALOG).inputStream()
                                        }
                                    },
                                    verifier = IndiaPublisher(BuildConfig.INDIA_PUBLISHER_SPKI),
                                    allowNetworkDownload = BuildConfig.DEBUG && BuildConfig.LAB_CATALOG.isEmpty(),
                                    allowStarterFixture = false,
                                )
                            }
                            val filteredRegions = remember(regionQuery) {
                                regionController.search(regionQuery, limit = 5)
                            }
                            val regionState by regionController.state.collectAsState()
                            var activeJob by remember { mutableStateOf<Job?>(null) }

                            var importId by rememberSaveable { mutableStateOf<String?>(null) }
                            val picker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
                                val entry = regionController.catalog.firstOrNull { it.regionId == importId }
                                importId = null
                                if (entry != null && uri?.scheme == "content") {
                                    activeJob?.cancel()
                                    activeJob = scope.launch {
                                        regionController.importRegion(entry, filesDir.toPath()) {
                                            requireNotNull(contentResolver.openInputStream(uri))
                                        }
                                    }
                                }
                            }
                            when (val current = regionState) {
                                is RegionSelectionState.Ready -> {
                                    val region = current.region
                                    val vp = region.viewport
                                    val tileStatus = if (region.hasOfflineTiles) {
                                        "offline tiles present"
                                    } else {
                                        "routing graph only · offline tiles missing"
                                    }
                                    Text(
                                        "Installed: ${vp.name} (${vp.installedVersion})",
                                        style = MaterialTheme.typography.titleMedium,
                                        color = MaterialTheme.colorScheme.primary,
                                    )
                                    Text(
                                        "Center: ${"%.4f".format(Locale.ROOT, vp.centerLat)}, ${"%.4f".format(Locale.ROOT, vp.centerLon)} · ${region.nodeCount} nodes · ${region.directedEdgeCount} directed car edges · ${region.bannedTurnCount} restricted turns · $tileStatus",
                                        style = MaterialTheme.typography.bodySmall,
                                    )
                                    key(region.digest) { RegionRoute(region, startServiceForTrip) }
                                }
                                is RegionSelectionState.Loading -> {
                                    Text(stringResource(R.string.no_region), style = MaterialTheme.typography.headlineMedium)
                                    val action = if (BuildConfig.DEBUG && BuildConfig.LAB_CATALOG.isEmpty()) "Checking/downloading" else "Checking local pack for"
                                    Text("$action ${current.name} (${current.version})…", style = MaterialTheme.typography.bodySmall)
                                }
                                is RegionSelectionState.Unavailable -> {
                                    Text(stringResource(R.string.no_region), style = MaterialTheme.typography.headlineMedium)
                                    Text(current.reason, style = MaterialTheme.typography.bodySmall)
                                }
                                is RegionSelectionState.Failed -> {
                                    Text(stringResource(R.string.no_region), style = MaterialTheme.typography.headlineMedium)
                                    Text(current.reason, style = MaterialTheme.typography.bodySmall)
                                }
                                RegionSelectionState.Idle -> {
                                    Text(stringResource(R.string.no_region), style = MaterialTheme.typography.headlineMedium)
                                    Text(stringResource(R.string.region_hint))
                                    if (!BuildConfig.DEBUG) {
                                        Text(
                                            "Offline release builds use signed ZIP imports.",
                                            style = MaterialTheme.typography.bodySmall,
                                        )
                                    }
                                }
                            }

                            OutlinedTextField(
                                value = regionQuery,
                                onValueChange = { regionQuery = it },
                                label = { Text("Search India city or state") },
                                singleLine = true,
                            )

                            if (BuildConfig.INDIA_PUBLISHER_SPKI.isBlank()) {
                                Text("Region import unavailable. This build has no trusted publisher.")
                            } else filteredRegions.forEach { entry: IndiaRegionEntry ->
                                val targetDir = filesDir.toPath()
                                val buttonLabel = if (BuildConfig.DEBUG && BuildConfig.LAB_CATALOG.isEmpty()) {
                                    "${entry.name} · ${entry.stateOrUt} (${entry.archiveBytes / 1_000_000} MB)"
                                } else {
                                    "Check local pack · ${entry.name} · ${entry.stateOrUt}"
                                }
                                OutlinedButton(onClick = {
                                    activeJob?.cancel()
                                    activeJob = scope.launch {
                                        regionController.selectRegion(entry, targetDir)
                                    }
                                }) {
                                    Text(buttonLabel)
                                }
                                if (BuildConfig.INDIA_PUBLISHER_SPKI.isNotEmpty()) {
                                    TextButton(onClick = {
                                        importId = entry.regionId
                                        picker.launch(arrayOf("application/zip", "application/octet-stream"))
                                    }) { Text("Import signed pack · ${entry.name}") }
                                }
                            }

                            Button(onClick = { LocalHistory.show.value = true }) { Text("Trip history and privacy") }
                            if (BuildConfig.DEBUG) {
                                Button(onClick = {
                                    startActivity(Intent().setClassName(this@MainActivity, "$packageName.RegionActivity"))
                                }) { Text("Manage offline maps (debug)") }
                                Button(onClick = {
                                    startActivity(Intent().setClassName(this@MainActivity, "$packageName.PreviewActivity"))
                                }) { Text(stringResource(R.string.debug_routes)) }
                                Button(onClick = trips::preview) { Text(stringResource(R.string.preview)) }
                            }
                        }
                        Phase.PREVIEW -> Preview(trip.failed)
                        Phase.STARTING, Phase.ACTIVE -> {
                            Text(stringResource(if (trip.phase == Phase.STARTING) R.string.starting else R.string.tracking))
                            if (trip.receivedFix) Text(stringResource(R.string.callback_received))
                            if (!notices) Text(stringResource(R.string.no_notice))
                            Button(onClick = { trip.id?.let { trips.stop(it) } }) {
                                Text(stringResource(R.string.stop))
                            }
                        }
                    }
                }
            }
        }
    }

    @Composable
    private fun LocationControls(ready: @Composable () -> Unit) {
        when (access) {
            Access.DENIED, Access.APPROXIMATE -> {
                Text(stringResource(if (access == Access.APPROXIMATE) R.string.coarse else R.string.denied))
                Button(onClick = {
                    locationRequest.launch(arrayOf(ACCESS_FINE_LOCATION, ACCESS_COARSE_LOCATION))
                }) { Text(stringResource(R.string.allow_location)) }
                TextButton(onClick = ::appSettings) { Text(stringResource(R.string.app_settings)) }
            }
            Access.DISABLED -> {
                Text(stringResource(R.string.disabled))
                Button(onClick = { startActivity(Intent(Settings.ACTION_LOCATION_SOURCE_SETTINGS)) }) {
                    Text(stringResource(R.string.location_settings))
                }
            }
            Access.READY -> {
                if (!notices) {
                    Text(stringResource(R.string.no_notice))
                    if (Build.VERSION.SDK_INT >= 33) {
                        TextButton(onClick = { notificationRequest.launch(POST_NOTIFICATIONS) }) {
                            Text(stringResource(R.string.allow_notifications))
                        }
                    }
                    TextButton(onClick = ::appSettings) { Text(stringResource(R.string.app_settings)) }
                }
                ready()
            }
        }
    }

    @Composable
    private fun PlacePicker(region: LoadedIndiaRegion, title: String, selected: String?, select: (String?) -> Unit) {
        var query by remember(region.digest, selected) { mutableStateOf(selected?.let { region.places[it]?.label }.orEmpty()) }
        if (selected != null) {
            val place = region.places.getValue(selected)
            Text("$title · ${place.label} · ${place.lat}, ${place.lon}")
            TextButton(onClick = { select(null) }) { Text("Change $title") }
            return
        }
        OutlinedTextField(query, { query = it }, label = { Text(title) }, singleLine = true)
        if (query.isNotBlank()) {
            var matches by remember(query) { mutableStateOf<List<PlaceMatch>?>(null) }
            LaunchedEffect(query) {
                matches = withContext(Dispatchers.Default) { region.lookup(query) }
            }
            if (matches?.isEmpty() == true) Text("No matching road, address or place in this pack")
            matches.orEmpty().forEach { match ->
                val place = region.places.getValue(match.id)
                TextButton(onClick = { select(match.id) }) {
                    Text("${match.label} · road point ${place.lat}, ${place.lon}")
                }
            }
        }
    }

    @Composable
    private fun PreviewGps(region: LoadedIndiaRegion, select: (String) -> Unit) {
        var waiting by remember { mutableStateOf(false) }
        var status by remember { mutableStateOf<String?>(null) }
        LocationControls {
            OutlinedButton(enabled = !waiting, onClick = { waiting = true; status = null }) {
                Text(if (waiting) "Waiting for GPS…" else "Use GPS for preview start")
            }
        }
        status?.let { Text(it) }
        if (!waiting || access != Access.READY) return
        DisposableEffect(region.digest) {
            val manager = requireNotNull(getSystemService(LocationManager::class.java))
            var active = true
            val listener = object : LocationListener {
                override fun onLocationChanged(location: Location) {
                    if (!active || !waiting || locationAccess() != Access.READY ||
                        !lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED)) return
                    val age = SystemClock.elapsedRealtimeNanos() - location.elapsedRealtimeNanos
                    if (age !in 0L..2_000_000_000L || !location.hasAccuracy() ||
                        location.accuracy !in 0.01f..10f) return
                    val point = region.pin(location.latitude, location.longitude)
                    waiting = false
                    if (point == null) status = "No clear mapped start here. Choose a road manually."
                    else select(point.id)
                }
                @Deprecated("Legacy GPS callback")
                override fun onStatusChanged(provider: String?, status: Int, extras: Bundle?) = Unit
                override fun onProviderEnabled(provider: String) = Unit
                override fun onProviderDisabled(provider: String) { waiting = false; refresh() }
            }
            val observer = LifecycleEventObserver { _, event ->
                if (event == Lifecycle.Event.ON_PAUSE) waiting = false
            }
            lifecycle.addObserver(observer)
            try {
                if (checkSelfPermission(ACCESS_FINE_LOCATION) == android.content.pm.PackageManager.PERMISSION_GRANTED) {
                    manager.requestLocationUpdates(LocationManager.GPS_PROVIDER, 1000L, 0f, listener, mainLooper)
                } else { waiting = false; refresh() }
            } catch (_: SecurityException) {
                waiting = false
                refresh()
            } catch (_: IllegalArgumentException) {
                waiting = false
                status = "GPS provider unavailable. Choose a road manually."
            }
            onDispose {
                active = false
                lifecycle.removeObserver(observer)
                manager.removeUpdates(listener)
            }
        }
        LaunchedEffect(Unit) {
            kotlinx.coroutines.delay(15000L)
            waiting = false
            status = "No recent precise GPS fix. Choose a road manually."
        }
    }

    @Composable
    private fun RegionRoute(region: LoadedIndiaRegion, startServiceForTrip: (String) -> Unit) {
        var start by remember { mutableStateOf<String?>(null) }
        var end by remember { mutableStateOf<String?>(null) }
        var message by remember { mutableStateOf<String?>(null) }
        val from = start
        val to = end
        var result by remember(from, to) { mutableStateOf<IndiaPreview?>(null) }
        var pending by remember(from, to) { mutableStateOf(true) }
        LaunchedEffect(from, to) {
            if (from != null && to != null && from != to) {
                result = withContext(Dispatchers.Default) { region.preview(from, to) }
                pending = false
            }
        }
        val preview = result
        if (BuildConfig.LAB_CATALOG.isNotEmpty()) Text("Development map · partial roads · do not use for driving")
        Text("Search offline or tap a road near a mapped point to choose the " +
            if (start == null) "preview start." else "destination.")
        val map = remember(region.digest) { region.tripMap() }
        OfflineMap(map, Modifier.fillMaxWidth().height(280.dp),
            preview?.route?.geometryNodes.orEmpty(), end, onPin = { lat, lon ->
                val match = region.pin(lat, lon)
                message = if (match == null) "No unique road point within 35 m. Zoom in or use search." else null
                if (match != null) {
                    if (start == null) start = match.id else end = match.id
                }
            })
        Text(region.diagram?.credits.orEmpty())
        message?.let { Text(it) }
        if (from == null) PreviewGps(region) { start = it; message = null }
        PlacePicker(region, "Preview start", start) { start = it; message = null }
        PlacePicker(region, "Destination", end) { end = it; message = null }
        if (from != null && to == null) {
            val nearby = remember(region.digest, from) { region.nearbyPlaces(from) }
            if (nearby.isNotEmpty()) Text("Places near the start · confirm the road point")
            nearby.forEach { match ->
                TextButton(onClick = { end = match.id; message = null }) { Text(match.label) }
            }
        }
        if (from == null || to == null) return
        if (from == to) {
            Text("Choose a different destination")
            return
        }
        key(from, to) {
            if (preview == null) {
                Text(if (pending) "Calculating offline…" else "No legal car route found")
            } else {
                Text("Preview · ${preview.route.totalDistanceM.toInt()} m")
                region.estimatedMinutes(preview.route)?.let {
                    Text("About $it min · road class estimate, excluding stops and traffic")
                }
                val cues = remember(preview) {
                    roadCues(preview.route.maneuvers, region.junctions).filterIndexed { i, cue -> i == cue.startIndex }
                }
                cues.take(10).forEach {
                    Text("${preview.route.maneuvers[it.startIndex].instruction} · ${kotlin.math.ceil(it.remainingM).toInt()} m")
                }
                if (cues.size > 10) Text("Showing the first 10 steps")
                Text("Guidance calculates a new route from your live location. Start near a mapped junction or follow a mapped road with a reliable GPS heading.")
                Text(stringResource(R.string.rationale))
                LocationControls {
                    var speak by remember { mutableStateOf(false) }
                    TextButton(onClick = { speak = !speak }) {
                        Text(if (speak) "Mute spoken directions" else "Speak directions with an installed offline English voice")
                    }
                    fun startDrive(parked: Boolean) {
                        refresh()
                        speakLocally = speak
                        val plan = preview.plan.copy(parkedAtNs = if (parked) SystemClock.elapsedRealtimeNanos() else null)
                        trips.startGuidance(plan, lifecycle.currentState == Lifecycle.State.RESUMED,
                            Dispatchers.Main.immediate, SystemClock::elapsedRealtimeNanos, ::locationAccess)?.let(startServiceForTrip)
                    }
                    Button(onClick = { startDrive(false) }) { Text("Start guidance") }
                    Text("Optional calibration requires a fixed phone mount. Remain parked for 5 seconds, then drive forward.")
                    OutlinedButton(onClick = { startDrive(true) }) { Text("I’m parked and mounted · Start guidance") }
                }
            }
        }
    }

    @Composable
    private fun Preview(failed: Boolean) {
        var rationale by rememberSaveable { mutableStateOf(false) }
        Text(stringResource(R.string.sample), style = MaterialTheme.typography.headlineMedium)
        Text(stringResource(R.string.sample_note))
        if (failed) Text(stringResource(R.string.interrupted))
        if (!rationale) {
            Button(onClick = { refresh(); rationale = true }) { Text(stringResource(R.string.start)) }
        } else {
            Text(stringResource(R.string.rationale))
            LocationControls {
                Button(onClick = ::beginTrip) { Text(stringResource(R.string.confirm)) }
            }
            TextButton(onClick = { rationale = false }) { Text(stringResource(R.string.keep_preview)) }
        }
    }
}
