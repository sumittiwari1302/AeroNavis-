package org.aeronavis.storage.history

import java.util.UUID

data class ActiveTripCapture(
    val sessionId: String = UUID.randomUUID().toString(),
    val mode: String,
    val startUtcMs: Long,
    val startElapsedNs: Long,
    val historyEnabledAtStart: Boolean,
    val capturedConsentGeneration: Int
)

data class TripStopMetrics(
    val stopUtcMs: Long,
    val stopElapsedNs: Long,
    val trackedM: Double,
    val estimatedM: Double,
    val unknownMs: Long,
    val outageMs: Long,
    val maxBoundM: Double?,
    val endReason: String,
    val plannedDistanceM: Double? = null,
    val modelVersion: String? = null
)

sealed class SaveResult {
    data class Saved(val sessionId: String) : SaveResult()
    data class Skipped(val reason: String) : SaveResult()
    data class RejectedStaleGeneration(val reason: String) : SaveResult()
    data class StorageFailed(val reason: String) : SaveResult()
}

/**
 * Coordinates opt-in trip summary persistence, 30-day expiry, and atomic deletion.
 * Separate from region pack storage; write failures never block service shutdown.
 */
class TripHistoryRepository(
    private val dao: HistoryDao
) {
    companion object {
        const val THIRTY_DAYS_MS: Long = 30L * 24L * 60L * 60L * 1000L
    }

    suspend fun getPreferences(): PrivacyPreferencesEntity =
        dao.getPreferences() ?: PrivacyPreferencesEntity(id = 1, historyEnabled = false, policyVersion = 1, consentGeneration = 0)

    suspend fun setHistoryEnabled(enabled: Boolean): PrivacyPreferencesEntity {
        return dao.changeConsent(enabled)
    }

    suspend fun beginTrip(mode: String, startUtcMs: Long, startElapsedNs: Long): ActiveTripCapture {
        val prefs = getPreferences()
        return ActiveTripCapture(
            mode = mode,
            startUtcMs = startUtcMs,
            startElapsedNs = startElapsedNs,
            historyEnabledAtStart = prefs.historyEnabled,
            capturedConsentGeneration = prefs.consentGeneration
        )
    }

    suspend fun stopAndPersist(capture: ActiveTripCapture, metrics: TripStopMetrics): SaveResult {
        if (!capture.historyEnabledAtStart) {
            return SaveResult.Skipped("History disabled at trip start (default-off)")
        }
        if (capture.startElapsedNs < 0 || metrics.stopElapsedNs < capture.startElapsedNs ||
            metrics.stopUtcMs !in 0..(Long.MAX_VALUE - THIRTY_DAYS_MS) ||
            !metrics.trackedM.isFinite() || !metrics.estimatedM.isFinite() ||
            metrics.maxBoundM?.let { !it.isFinite() || it < 0 } == true ||
            metrics.plannedDistanceM?.let { !it.isFinite() || it < 0 } == true
        ) return SaveResult.StorageFailed("Invalid trip metrics")
        val elapsedMs = (metrics.stopElapsedNs - capture.startElapsedNs) / 1_000_000L
        // Outage and unknown time may overlap, but neither can exceed the trip.
        if (metrics.trackedM < 0 || metrics.estimatedM !in 0.0..metrics.trackedM ||
            metrics.unknownMs !in 0..elapsedMs || metrics.outageMs !in 0..elapsedMs
        ) return SaveResult.StorageFailed("Inconsistent trip metrics")
        val entity = NavigationSessionEntity(
            sessionId = capture.sessionId,
            mode = capture.mode,
            startUtcMs = capture.startUtcMs,
            elapsedMs = elapsedMs,
            trackedM = metrics.trackedM,
            estimatedM = metrics.estimatedM,
            unknownMs = metrics.unknownMs,
            outageMs = metrics.outageMs,
            maxBoundM = metrics.maxBoundM,
            endReason = metrics.endReason,
            expiresAtUtcMs = metrics.stopUtcMs + THIRTY_DAYS_MS,
            endUtcMs = metrics.stopUtcMs,
            plannedDistanceM = metrics.plannedDistanceM,
            modelVersion = metrics.modelVersion,
            consentGeneration = capture.capturedConsentGeneration
        )

        return try {
            if (dao.saveIfCurrent(entity)) SaveResult.Saved(entity.sessionId)
            else SaveResult.RejectedStaleGeneration("History disabled or consent changed")
        } catch (cancelled: kotlinx.coroutines.CancellationException) {
            throw cancelled
        } catch (_: Exception) {
            // SQLite errors may contain private paths or query details.
            SaveResult.StorageFailed("Check device storage and available space.")
        }
    }

    suspend fun listSummaries(nowUtcMs: Long): List<NavigationSessionEntity> {
        dao.purgeExpired(nowUtcMs)
        return dao.listActiveSessions(nowUtcMs)
    }

    suspend fun deleteSummary(sessionId: String): Boolean = dao.deleteSession(sessionId) > 0

    suspend fun deleteAllHistory(): PrivacyPreferencesEntity = dao.changeConsent(null)
}
