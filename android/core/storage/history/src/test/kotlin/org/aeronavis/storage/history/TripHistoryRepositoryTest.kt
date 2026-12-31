package org.aeronavis.storage.history

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.IOException

private class FakeHistoryDao(var failOnInsert: Boolean = false) : HistoryDao {
    private val sessions = linkedMapOf<String, NavigationSessionEntity>()
    private var prefs: PrivacyPreferencesEntity? = null

    override suspend fun insertSession(session: NavigationSessionEntity) {
        if (failOnInsert) throw IOException("ENOSPC: No space left on device")
        if (sessions.containsKey(session.sessionId)) throw IllegalStateException("Duplicate sessionId")
        sessions[session.sessionId] = session
    }

    override suspend fun listActiveSessions(nowUtcMs: Long): List<NavigationSessionEntity> =
        sessions.values
            .filter { it.expiresAtUtcMs > nowUtcMs && it.startUtcMs <= nowUtcMs }
            .sortedByDescending { it.startUtcMs }

    override suspend fun deleteSession(sessionId: String): Int =
        if (sessions.remove(sessionId) != null) 1 else 0

    override suspend fun deleteAllSessions(): Int {
        val count = sessions.size
        sessions.clear()
        return count
    }

    override suspend fun purgeExpired(nowUtcMs: Long): Int {
        val toRemove = sessions.values.filter { it.expiresAtUtcMs <= nowUtcMs }.map { it.sessionId }
        toRemove.forEach { sessions.remove(it) }
        return toRemove.size
    }

    override suspend fun getPreferences(): PrivacyPreferencesEntity? = prefs

    override suspend fun upsertPreferences(prefs: PrivacyPreferencesEntity) {
        this.prefs = prefs
    }
}

class TripHistoryRepositoryTest {

    @Test
    fun `default off writes no row`() = kotlinx.coroutines.runBlocking {
        val dao = FakeHistoryDao()
        val repo = TripHistoryRepository(dao)
        val cap = repo.beginTrip("CAR", startUtcMs = 1_000L, startElapsedNs = 10_000_000L)
        val res = repo.stopAndPersist(
            cap,
            TripStopMetrics(2_000L, 1_010_000_000L, trackedM = 10_000.0, estimatedM = 2_000.0, unknownMs = 0L, outageMs = 0L, maxBoundM = null, endReason = "USER_STOP")
        )
        assertTrue(res is SaveResult.Skipped)
        assertEquals(0, repo.listSummaries(nowUtcMs = 2_500L).size)
    }

    @Test
    fun `10km tracked containing 2km estimated keeps 10km total, null bound, and overlapping outage`() = kotlinx.coroutines.runBlocking {
        val dao = FakeHistoryDao()
        val repo = TripHistoryRepository(dao)
        repo.setHistoryEnabled(true)

        val cap = repo.beginTrip("CAR", startUtcMs = 1_000L, startElapsedNs = 0L)
        val res = repo.stopAndPersist(
            cap,
            TripStopMetrics(
                stopUtcMs = 601_000L,
                stopElapsedNs = 600_000_000_000L,
                trackedM = 10_000.0,
                estimatedM = 2_000.0,
                unknownMs = 15_000L,
                outageMs = 20_000L,
                maxBoundM = null,
                endReason = "ARRIVED"
            )
        )
        assertTrue(res is SaveResult.Saved)
        val rows = repo.listSummaries(nowUtcMs = 602_000L)
        assertEquals(1, rows.size)
        assertEquals(10_000.0, rows[0].trackedM, 1e-6)
        assertEquals(2_000.0, rows[0].estimatedM, 1e-6)
        assertEquals(15_000L, rows[0].unknownMs)
        assertEquals(20_000L, rows[0].outageMs)
        assertNull(rows[0].maxBoundM)
    }

    @Test
    fun `expiry at 30-day boundary purges row`() = kotlinx.coroutines.runBlocking {
        val dao = FakeHistoryDao()
        val repo = TripHistoryRepository(dao)
        repo.setHistoryEnabled(true)

        val cap = repo.beginTrip("CAR", startUtcMs = 1_000L, startElapsedNs = 0L)
        repo.stopAndPersist(cap, TripStopMetrics(10_000L, 9_000_000_000L, 5000.0, 0.0, 0L, 0L, 12.0, "STOP"))

        val expiryBoundary = 10_000L + TripHistoryRepository.THIRTY_DAYS_MS
        assertEquals(1, repo.listSummaries(expiryBoundary - 1L).size)
        assertEquals(0, repo.listSummaries(expiryBoundary).size)
    }

    @Test
    fun `delayed save after clearing history is rejected`() = kotlinx.coroutines.runBlocking {
        val dao = FakeHistoryDao()
        val repo = TripHistoryRepository(dao)
        repo.setHistoryEnabled(true)

        val delayedCapture = repo.beginTrip("CAR", startUtcMs = 1_000L, startElapsedNs = 0L)
        repo.deleteAllHistory()

        val res = repo.stopAndPersist(delayedCapture, TripStopMetrics(5_000L, 4_000_000_000L, 1000.0, 0.0, 0L, 0L, null, "STOP"))
        assertTrue(res is SaveResult.RejectedStaleGeneration)
        assertEquals(0, repo.listSummaries(6_000L).size)
    }

    @Test
    fun `full disk returns StorageFailed without throwing`() = kotlinx.coroutines.runBlocking {
        val dao = FakeHistoryDao(failOnInsert = true)
        val repo = TripHistoryRepository(dao)
        repo.setHistoryEnabled(true)

        val cap = repo.beginTrip("CAR", startUtcMs = 1_000L, startElapsedNs = 0L)
        val res = repo.stopAndPersist(cap, TripStopMetrics(5_000L, 4_000_000_000L, 1000.0, 0.0, 0L, 0L, 5.0, "STOP"))
        assertTrue(res is SaveResult.StorageFailed)
    }

    @Test fun invalidMetricsCannotEnterHistory() = kotlinx.coroutines.runBlocking {
        val repo = TripHistoryRepository(FakeHistoryDao())
        repo.setHistoryEnabled(true)
        val stop = TripStopMetrics(5000, 4_000_000_000L, 100.0, 0.0, 0, 0, null, "STOP")
        for (invalid in listOf(stop.copy(trackedM = Double.NaN), stop.copy(trackedM = -1.0),
            stop.copy(estimatedM = -1.0), stop.copy(estimatedM = 100.01),
            stop.copy(unknownMs = -1), stop.copy(outageMs = -1),
            stop.copy(unknownMs = 4001), stop.copy(outageMs = 4001),
            stop.copy(estimatedM = Double.POSITIVE_INFINITY), stop.copy(plannedDistanceM = -1.0),
            stop.copy(maxBoundM = Double.NaN), stop.copy(stopElapsedNs = -1L),
            stop.copy(stopUtcMs = Long.MAX_VALUE))) {
            val capture = repo.beginTrip("CAR", 1000, 0)
            assertTrue(repo.stopAndPersist(capture, invalid) is SaveResult.StorageFailed)
        }
        assertTrue(repo.listSummaries(6000).isEmpty())
    }
}
