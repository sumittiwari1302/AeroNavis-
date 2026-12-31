package org.aeronavis.app

import android.Manifest.permission.ACCESS_COARSE_LOCATION
import android.Manifest.permission.ACCESS_FINE_LOCATION
import android.Manifest.permission.POST_NOTIFICATIONS
import android.content.Intent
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
    private fun LaunchScreen() {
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
                            val scope = rememberCoroutineScope()
                            var regionQuery by rememberSaveable { mutableStateOf("") }
                            val regionController = remember {
                                IndiaRegionController(
                                    verifier = IndiaPublisher(BuildConfig.INDIA_PUBLISHER_SPKI),
                                    allowNetworkDownload = BuildConfig.DEBUG,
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
                                    key(region.digest) { RegionRoute(region) }
                                }
                                is RegionSelectionState.Loading -> {
                                    Text(stringResource(R.string.no_region), style = MaterialTheme.typography.headlineMedium)
                                    val action = if (BuildConfig.DEBUG) "Checking/downloading" else "Checking local pack for"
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
                                val buttonLabel = if (BuildConfig.DEBUG) {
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
        var query by remember { mutableStateOf("") }
        OutlinedTextField(query, { query = it; select(null) }, label = { Text(title) }, singleLine = true)
        if (selected == null && query.isNotBlank()) {
            var matches by remember(query) { mutableStateOf<List<String>?>(null) }
            LaunchedEffect(query) {
                val term = query.trim()
                matches = withContext(Dispatchers.Default) {
                    region.places.asSequence().filter { it.value.label.contains(term, ignoreCase = true) }
                        .take(6).map { it.key }.toList()
                }
            }
            if (matches?.isEmpty() == true) Text("No matching junction in this region")
            matches.orEmpty().forEach { id ->
                val place = region.places.getValue(id)
                TextButton(onClick = { query = place.label; select(id) }) {
                    Text("${place.label} · ${place.lat}, ${place.lon}")
                }
            }
        }
    }

    @Composable
    private fun RegionRoute(region: LoadedIndiaRegion) {
        var start by remember { mutableStateOf<String?>(null) }
        var end by remember { mutableStateOf<String?>(null) }
        Text(region.diagram?.credits.orEmpty())
        PlacePicker(region, "Preview start", start) { start = it }
        PlacePicker(region, "Destination", end) { end = it }
        val from = start ?: return
        val to = end ?: return
        if (from == to) {
            Text("Choose a different destination")
            return
        }
        key(from, to) {
            var result by remember { mutableStateOf<IndiaPreview?>(null) }
            var pending by remember { mutableStateOf(true) }
            LaunchedEffect(Unit) {
                result = withContext(Dispatchers.Default) { region.preview(from, to) }
                pending = false
            }
            val preview = result
            if (preview == null) {
                Text(if (pending) "Calculating offline…" else "No legal car route found")
            } else {
                Text("Preview · ${preview.route.totalDistanceM.toInt()} m")
                preview.route.maneuvers.take(10).forEach { Text("${it.instruction} · ${it.distanceM.toInt()} m") }
                if (preview.route.maneuvers.size > 10) Text("Showing the first 10 steps")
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
                            Dispatchers.Main.immediate, SystemClock::elapsedRealtimeNanos, ::locationAccess)?.let(::launchService)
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
