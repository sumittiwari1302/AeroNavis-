package org.aeronavis.app

import android.Manifest.permission.ACCESS_COARSE_LOCATION
import android.Manifest.permission.ACCESS_FINE_LOCATION
import android.Manifest.permission.POST_NOTIFICATIONS
import android.content.Intent
import android.content.pm.ApplicationInfo
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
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
import com.aeronavis.core.maps.router.RouteRequest
import com.aeronavis.core.maps.router.RouteStatus
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.aeronavis.regions.AllIndiaCatalog
import org.aeronavis.regions.IndiaPackService
import org.aeronavis.regions.IndiaRegionEntry

class MainActivity : ComponentActivity() {
    private var access by mutableStateOf(Access.DENIED)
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
                            val catalog = remember { AllIndiaCatalog.load() }
                            val filteredRegions = remember(regionQuery, catalog) {
                                AllIndiaCatalog.search(regionQuery, catalog).take(5)
                            }
                            var loadedRegion by remember { mutableStateOf<LoadedIndiaRegion?>(null) }
                            var regionStatus by remember { mutableStateOf<String?>(null) }

                            if (loadedRegion != null) {
                                val vp = loadedRegion!!.viewport
                                Text(
                                    "Loaded: ${vp.name} (${vp.installedVersion})",
                                    style = MaterialTheme.typography.titleMedium,
                                    color = MaterialTheme.colorScheme.primary,
                                )
                                Text(
                                    "MapLibre center: ${"%.4f".format(vp.centerLat)}, ${"%.4f".format(vp.centerLon)} · LocalCarRouter ready",
                                    style = MaterialTheme.typography.bodySmall,
                                )
                            } else {
                                Text(stringResource(R.string.no_region), style = MaterialTheme.typography.headlineMedium)
                                Text(stringResource(R.string.region_hint))
                            }

                            OutlinedTextField(
                                value = regionQuery,
                                onValueChange = { regionQuery = it },
                                label = { Text("Search India city or state") },
                                singleLine = true,
                            )
                            regionStatus?.let { Text(it, style = MaterialTheme.typography.bodySmall) }

                            filteredRegions.forEach { entry: IndiaRegionEntry ->
                                val targetDir = filesDir.toPath()
                                OutlinedButton(onClick = {
                                    scope.launch {
                                        regionStatus = "Downloading ${entry.name} (${entry.version})…"
                                        val outcome = withContext(Dispatchers.IO) {
                                            runCatching {
                                                IndiaPackService.downloadPackToFilesDir(entry, targetDir)
                                                val pack = IndiaPackService.loadInstalledRegion(entry, targetDir)
                                                    ?: IndiaPackService.installStarterSmokeFixture(entry, targetDir)
                                                IndiaRegionRouterBridge.toRouter(pack)
                                            }
                                        }
                                        outcome.onSuccess { region ->
                                            loadedRegion = region
                                            val smoke = region.router.submitRequest(
                                                RouteRequest("smoke", 1L, region.viewport.installedVersion, "start", "end")
                                            )
                                            regionStatus = if (smoke.status == RouteStatus.SUCCESS) {
                                                "Offline pack ready for ${entry.name} (${entry.regionId})"
                                            } else {
                                                "Pack installed for ${entry.name}"
                                            }
                                        }.onFailure { err ->
                                            regionStatus = "Download failed for ${entry.name}: ${err.message}"
                                        }
                                    }
                                }) {
                                    Text("${entry.name} · ${entry.stateOrUt} (${entry.archiveBytes / 1_000_000} MB)")
                                }
                            }

                            Button(onClick = { LocalHistory.show.value = true }) { Text("Trip history and privacy") }
                            if (applicationInfo.flags and ApplicationInfo.FLAG_DEBUGGABLE != 0) {
                                Button(onClick = {
                                    startActivity(Intent().setClassName(this@MainActivity, "$packageName.RegionActivity"))
                                }) { Text("Manage offline maps") }
                                Button(onClick = {
                                    startActivity(Intent().setClassName(this@MainActivity, "$packageName.PreviewActivity"))
                                }) { Text("Preview routes") }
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
    private fun Preview(failed: Boolean) {
        var rationale by rememberSaveable { mutableStateOf(false) }
        Text(stringResource(R.string.sample), style = MaterialTheme.typography.headlineMedium)
        Text(stringResource(R.string.sample_note))
        if (failed) Text(stringResource(R.string.interrupted))
        if (!rationale) {
            Button(onClick = { refresh(); rationale = true }) { Text(stringResource(R.string.start)) }
        } else {
            Text(stringResource(R.string.rationale))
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
                    Button(onClick = ::beginTrip) { Text(stringResource(R.string.confirm)) }
                }
            }
            TextButton(onClick = { rationale = false }) { Text(stringResource(R.string.keep_preview)) }
        }
    }
}
