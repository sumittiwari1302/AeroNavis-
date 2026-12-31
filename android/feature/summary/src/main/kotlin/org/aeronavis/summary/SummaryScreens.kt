package org.aeronavis.summary

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.foundation.selection.toggleable
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import org.aeronavis.storage.history.NavigationSessionEntity

/**
 * Formats summary metrics into explicit, non-ambiguous display labels.
 */
object SummaryTextFormatter {
    fun formatDistanceKm(meters: Double): String = String.format(java.util.Locale.getDefault(), "%.2f km", meters / 1000.0)

    fun formatDurationSeconds(ms: Long): String = "${ms / 1000L} s"

    fun formatMaxBound(maxBoundM: Double?): String =
        if (maxBoundM == null) "Unavailable" else String.format(java.util.Locale.getDefault(), "%.1f m", maxBoundM)

    fun formatSaveStatus(status: SaveStatusUi?): String = when (status) {
        is SaveStatusUi.Saved -> "Summary saved"
        is SaveStatusUi.Skipped -> "Summary not saved: ${status.reason}"
        is SaveStatusUi.Rejected -> "Summary discarded: ${status.reason}"
        is SaveStatusUi.Failed -> "Summary save failed: ${status.reason}"
        null -> "Pending"
    }
}

@Composable
fun TripCompletionSummaryScreen(
    state: TripCompletionUiState,
    onOpenSettings: () -> Unit,
    onDone: () -> Unit,
    modifier: Modifier = Modifier
) {
    Column(
        modifier = modifier
            .verticalScroll(rememberScrollState())
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        Text(
            text = when {
                !state.tripStopped -> "Trip active"
                state.endReason == "Arrived" -> "Destination reached"
                state.endReason == "Interrupted" -> "Trip interrupted"
                else -> "Trip stopped"
            },
            style = MaterialTheme.typography.headlineSmall
        )
        Text(
            text = SummaryTextFormatter.formatSaveStatus(state.saveStatus),
            style = MaterialTheme.typography.bodyLarge
        )

        Card(modifier = Modifier.fillMaxWidth()) {
            Column(
                modifier = Modifier.padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                MetricRow("Total tracked distance", SummaryTextFormatter.formatDistanceKm(state.trackedM))
                MetricRow("Estimated subset", SummaryTextFormatter.formatDistanceKm(state.estimatedM))
                MetricRow("Unknown time", SummaryTextFormatter.formatDurationSeconds(state.unknownMs))
                MetricRow("Outage time", SummaryTextFormatter.formatDurationSeconds(state.outageMs))
                MetricRow("Max uncertainty bound", SummaryTextFormatter.formatMaxBound(state.maxBoundM))
                MetricRow("Elapsed duration", SummaryTextFormatter.formatDurationSeconds(state.elapsedMs))
            }
        }

        Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            OutlinedButton(onClick = onOpenSettings) {
                Text("History & Notices")
            }
            Button(onClick = onDone) {
                Text("Done")
            }
        }
    }
}

@Composable
fun HistorySettingsScreen(
    state: HistorySettingsUiState,
    onToggleHistory: (Boolean) -> Unit,
    onDeleteAllHistory: () -> Unit,
    onDeleteSummary: (String) -> Unit,
    onSelectNotice: (NoticeType) -> Unit,
    modifier: Modifier = Modifier
) {
    Column(
        modifier = modifier
            .verticalScroll(rememberScrollState())
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        Text("History & Privacy Settings", style = MaterialTheme.typography.headlineSmall)

        Row(
            modifier = Modifier.fillMaxWidth().toggleable(
                value = state.historyEnabled,
                role = Role.Switch,
                onValueChange = onToggleHistory
            ),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text("Save optional trip summaries", style = MaterialTheme.typography.titleMedium)
                Text(
                    text = "Off by default. Saves trip times, distances and navigation quality for ${state.retentionDays} days. No route coordinates.",
                    style = MaterialTheme.typography.bodyMedium
                )
            }
            Switch(
                checked = state.historyEnabled,
                onCheckedChange = null
            )
        }

        state.deletionFeedback?.let { feedback ->
            Text(text = feedback, style = MaterialTheme.typography.bodyMedium)
        }

        OutlinedButton(onClick = onDeleteAllHistory) {
            Text("Delete all history")
        }

        Text("Saved Summaries (${state.summaries.size})", style = MaterialTheme.typography.titleMedium)
        if (state.summaries.isEmpty()) {
            Text("No saved trip summaries.", style = MaterialTheme.typography.bodyMedium)
        } else {
            state.summaries.forEach { summary ->
                SummaryHistoryCard(summary = summary, onDelete = { onDeleteSummary(summary.sessionId) })
            }
        }

        Spacer(modifier = Modifier.height(8.dp))
        Text("Offline Notices & Credits", style = MaterialTheme.typography.titleMedium)
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            NoticeType.entries.forEach { noticeType ->
                OutlinedButton(onClick = { onSelectNotice(noticeType) }, modifier = Modifier.fillMaxWidth()) {
                    Text(noticeType.title)
                }
            }
        }
        state.selectedNotice?.let { doc ->
            LocalNoticeReaderScreen(document = doc)
        }
    }
}

@Composable
fun LocalNoticeReaderScreen(
    document: NoticeDocument,
    modifier: Modifier = Modifier
) {
    Card(modifier = modifier.fillMaxWidth()) {
        Column(
            modifier = Modifier
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Text(text = document.title, style = MaterialTheme.typography.titleLarge)
            Text(
                text = if (document.availableOffline) "Available offline" else "Notice unavailable",
                style = MaterialTheme.typography.labelMedium
            )
            Text(
                text = document.body,
                style = MaterialTheme.typography.bodyLarge.copy(lineHeight = 24.sp)
            )
        }
    }
}

@Composable
private fun SummaryHistoryCard(
    summary: NavigationSessionEntity,
    onDelete: () -> Unit
) {
    Card(modifier = Modifier.fillMaxWidth()) {
        Column(
            modifier = Modifier.padding(12.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp)
        ) {
            MetricRow("Started", java.util.Date(summary.startUtcMs).toString())
            MetricRow("Duration", SummaryTextFormatter.formatDurationSeconds(summary.elapsedMs))
            MetricRow("End", summary.endReason)
            MetricRow("Mode", summary.mode)
            MetricRow("Total tracked distance", SummaryTextFormatter.formatDistanceKm(summary.trackedM))
            MetricRow("Estimated subset", SummaryTextFormatter.formatDistanceKm(summary.estimatedM))
            MetricRow("Unknown time", SummaryTextFormatter.formatDurationSeconds(summary.unknownMs))
            MetricRow("Outage time", SummaryTextFormatter.formatDurationSeconds(summary.outageMs))
            MetricRow("Max uncertainty bound", SummaryTextFormatter.formatMaxBound(summary.maxBoundM))
            OutlinedButton(onClick = onDelete) {
                Text("Delete")
            }
        }
    }
}

@Composable
private fun MetricRow(label: String, value: String) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween
    ) {
        Text(text = label, style = MaterialTheme.typography.bodyMedium)
        Text(text = value, style = MaterialTheme.typography.bodyMedium)
    }
}
