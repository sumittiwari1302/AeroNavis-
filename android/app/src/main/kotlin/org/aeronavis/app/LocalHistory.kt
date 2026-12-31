package org.aeronavis.app

import android.content.Context
import android.os.SystemClock
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.room.Room
import androidx.sqlite.driver.bundled.BundledSQLiteDriver
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.MutableStateFlow
import org.aeronavis.app.trip.coordinator.TripCoordinator
import org.aeronavis.storage.history.*
import org.aeronavis.summary.*

internal fun openHistoryDatabase(app: Context, name: String): HistoryDatabase =
    Room.databaseBuilder(app, HistoryDatabase::class.java, name)
        .addMigrations(HISTORY_MIGRATION_1_2)
        .setDriver(BundledSQLiteDriver()).build()

internal object LocalHistory {
    private val io = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    val show = MutableStateFlow(false)
    val completion = MutableStateFlow<TripCompletionUiState?>(null)
    val error = MutableStateFlow(false)
    private var repository: TripHistoryRepository? = null
    private var latest: String? = null

    @Synchronized private fun repository(app: Context): TripHistoryRepository {
        repository?.let { return it }
        val db = openHistoryDatabase(app, "history.db")
        return TripHistoryRepository(db.historyDao()).also { repository = it }
    }

    suspend fun open(app: Context) = withContext(Dispatchers.IO) { SummaryController.open(repository(app)) }

    data class Capture(val app: Context, val id: String, val start: Deferred<ActiveTripCapture>)

    fun begin(app: Context, id: String, time: Long): Capture {
        val utc = System.currentTimeMillis() - (SystemClock.elapsedRealtimeNanos() - time) / 1_000_000
        latest = id
        completion.value = null
        error.value = false
        return Capture(app,id,io.async {
            repository(app).beginTrip("Offline guidance",utc,time).copy(sessionId = id)
        })
    }

    fun finish(capture: Capture, time: Long, totals: TripCoordinator.Totals) {
        val metrics = TripStopMetrics(System.currentTimeMillis(),time,totals.trackedM,0.0,
            totals.unknownMs,totals.outageMs,totals.maxBoundM,
            if (totals.arrived) "Arrived" else "Stopped",totals.routeM)
        io.launch {
            try {
                val start = capture.start.await()
                val result = SummaryController.finish(repository(capture.app), start, metrics)
                withContext(Dispatchers.Main) {
                    if (latest == capture.id) completion.value = result
                }
            } catch (cancel: CancellationException) {
                throw cancel
            } catch (_: Exception) {
                withContext(Dispatchers.Main) { if (latest == capture.id) error.value = true }
            }
        }
    }
}

@Composable
internal fun historyPanel(): Boolean {
    val show by LocalHistory.show.collectAsState()
    val summary by LocalHistory.completion.collectAsState()
    val failed by LocalHistory.error.collectAsState()
    if (!show && summary == null && !failed) return false
    val app = androidx.compose.ui.platform.LocalContext.current.applicationContext
    val scope = rememberCoroutineScope()
    var controller by remember { mutableStateOf<SummaryController?>(null) }
    var settings by remember { mutableStateOf<HistorySettingsUiState?>(null) }
    var unavailable by remember { mutableStateOf(false) }
    val lock = remember { kotlinx.coroutines.sync.Mutex() }
    fun close() {
        LocalHistory.show.value = false
        LocalHistory.completion.value = null
        LocalHistory.error.value = false
    }
    fun update(action: suspend (SummaryController) -> Unit) {
        scope.launch {
            lock.lock()
            try {
                val c = controller ?: LocalHistory.open(app).also { controller = it }
                action(c)
                settings = c.settingsState
                unavailable = false
            } catch (cancel: CancellationException) {
                throw cancel
            } catch (_: Exception) {
                controller = null
                settings = null
                unavailable = true
            } finally {
                lock.unlock()
            }
        }
    }
    BackHandler { close() }
    LaunchedEffect(show,summary) { if (show) update { it.refreshHistory() } }
    Surface(Modifier.fillMaxSize()) {
        Column(Modifier.safeDrawingPadding()) {
            if (show || failed) TextButton(onClick = ::close) { Text("Back") }
            when {
                failed -> Text("Trip ended. Summary unavailable. Check device storage.")
                unavailable -> {
                    Text("Trip history unavailable. Check device storage.")
                    TextButton(onClick = { update { it.refreshHistory() } }) { Text("Retry loading history") }
                }
                show -> settings?.let { state ->
                    HistorySettingsScreen(state, { update { c -> c.setHistoryEnabled(it) } },
                        { update { it.deleteAllHistory() } }, { id -> update { it.deleteSummary(id) } },
                        { type -> update { it.openNotice(type) } })
                } ?: CircularProgressIndicator()
                else -> summary?.let {
                    TripCompletionSummaryScreen(it, { LocalHistory.show.value = true }, ::close)
                }
            }
        }
    }
    return true
}
