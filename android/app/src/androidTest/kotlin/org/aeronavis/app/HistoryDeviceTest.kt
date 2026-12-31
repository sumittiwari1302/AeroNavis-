package org.aeronavis.app

import androidx.test.platform.app.InstrumentationRegistry
import java.util.UUID
import kotlinx.coroutines.runBlocking
import org.aeronavis.storage.history.SaveResult
import org.aeronavis.storage.history.TripHistoryRepository
import org.aeronavis.storage.history.TripStopMetrics
import org.junit.Assert.*
import org.junit.Test

class HistoryDeviceTest {
    @Test fun consentPersistsAcrossReopenAndWithdrawalBlocksDelayedWrite() = runBlocking {
        val app = InstrumentationRegistry.getInstrumentation().targetContext
        val name = "test-history-" + UUID.randomUUID() + ".db"
        val metrics = TripStopMetrics(5000, 4_000_000_000L, 12.0, 0.0, 0, 0, null, "Arrived")
        try {
            val first = openHistoryDatabase(app, name)
            val delayed = try {
                val history = TripHistoryRepository(first.historyDao())
                assertFalse(history.getPreferences().historyEnabled)
                history.setHistoryEnabled(true)
                val capture = history.beginTrip("CAR", 1000, 0)
                assertTrue(history.stopAndPersist(capture, metrics) is SaveResult.Saved)
                history.beginTrip("CAR", 1000, 0)
            } finally {
                first.close()
            }
            val second = openHistoryDatabase(app, name)
            try {
                val history = TripHistoryRepository(second.historyDao())
                assertEquals(12.0, history.listSummaries(6000).single().trackedM, 0.0)
                history.setHistoryEnabled(false)
                assertTrue(history.stopAndPersist(delayed, metrics) is SaveResult.RejectedStaleGeneration)
                assertTrue(history.listSummaries(6000).isEmpty())
            } finally {
                second.close()
            }
        } finally {
            app.deleteDatabase(name)
        }
    }
}
