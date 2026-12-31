package org.aeronavis.app.research.recorder

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.nio.file.Files
import javax.crypto.KeyGenerator

class ResearchRecorderTest {

    @Test
    fun malformedManifestRefusesExportWithoutPublishingData() {
        val root = Files.createTempDirectory("invalid_manifest").toFile()
        try {
            val cipher = newCipher()
            val recorder = ResearchTripRecorder(root, cipher)
            val id = validSpec().driveId
            val dir = File(root, "research_archives/$id").apply { mkdirs() }
            val dest = File(root, "export")
            for (payload in listOf("{", "[]", "{}", """{"drive_id":"$id","consent_eligibility":{"consent_granted":true,"retention_expiry_utc":"invalid"}}""")) {
                File(dir, "manifest.json.enc").writeBytes(cipher.encrypt(payload.toByteArray()))
                assertFalse(recorder.exportDecryptedArchive(id, dest, 1500))
                assertFalse(dest.exists())
            }
        } finally {
            root.deleteRecursively()
        }
    }

    @Test
    fun workerWriteFailureRefusesPublication() {
        val root = Files.createTempDirectory("chunk-failure").toFile()
        try {
            val broken = object : ArchiveCipher by newCipher() {
                override fun encrypt(plaintext: ByteArray): ByteArray = throw java.io.IOException("disk full")
            }
            val recorder = ResearchTripRecorder(root, broken, flushThresholdBytes = 1)
            assertTrue(recorder.startSession(validConsent(), validSpec(), 1000) is RecorderStartResult.Started)
            assertTrue(recorder.recordImu(sample(1), 1001))
            assertFalse(recorder.stopAndFinalize())
            assertFalse(recorder.isActive())
            assertFalse(File(root, "research_archives/" + validSpec().driveId).exists())
        } finally {
            root.deleteRecursively()
        }
    }

    private fun newCipher(): ArchiveCipher {
        val kg = KeyGenerator.getInstance("AES").apply { init(128) }
        return AesGcmArchiveCipher(kg.generateKey())
    }

    private fun validConsent(expiryMs: Long = 2_000_000L) = RecorderConsentConfig(
        researchRecordingEnabled = true,
        consentRefId = "consent-test-001",
        custodianId = "shahkhushi0307",
        consentGeneration = 1,
        retentionExpiryUtcMs = expiryMs,
        retentionExpiryIso = java.time.Instant.ofEpochMilli(expiryMs).toString()
    )

    private fun validSpec(driveId: String = "drive-test-001") = RecorderSessionSpec(
        driveId = driveId,
        driverGroup = "drv-1",
        routeGroup = "rte-1",
        deviceTier = "mid",
        bootEpoch = "550e8400-e29b-41d4-a716-446655440000",
        mountId = "mount-1",
        yawResolved = true,
        stationaryBiasId = "bias-1"
    )

    @Test
    fun `disabled by default refuses recording and writes no archive`() {
        val root = Files.createTempDirectory("recorder_no_consent").toFile()
        try {
            val recorder = ResearchTripRecorder(root, newCipher())
            val res = recorder.startSession(RecorderConsentConfig(), validSpec(), nowUtcMs = 1_000L)
            assertTrue(res is RecorderStartResult.Refused)
            assertFalse(recorder.isActive())
            assertFalse(File(root, "research_archives").exists())
            assertFalse(File(root, "research_staging").exists())
        } finally {
            root.deleteRecursively()
        }
    }

    @Test
    fun `interrupted write without finalize cannot be exported`() {
        val root = Files.createTempDirectory("recorder_interrupted").toFile()
        try {
            val recorder = ResearchTripRecorder(root, newCipher())
            val res = recorder.startSession(validConsent(), validSpec("drive-crash-01"), nowUtcMs = 1_000L)
            assertTrue(res is RecorderStartResult.Started)
            recorder.recordImu(
                ImuRecord("ACCEL", "550e8400-e29b-41d4-a716-446655440000", 0, 1_000_000_000L, 1_005_000_000L, "m/s^2", "VEHICLE_FLU", "GOOD", 0.05, floatArrayOf(1f, 0f, 9.81f)),
                nowUtcMs = 1_001L
            )
            // Simulate crash/abandonment without stopAndFinalize()
            recorder.stopAndAbandon()

            val exportDir = File(root, "exported")
            assertFalse(recorder.exportDecryptedArchive("drive-crash-01", exportDir, nowUtcMs = 1_500L))
            assertFalse(exportDir.exists())
        } finally {
            root.deleteRecursively()
        }
    }

    @Test
    fun `withdrawal deletes archive without touching downloaded maps`() {
        val root = Files.createTempDirectory("recorder_delete").toFile()
        try {
            val mapsDir = File(root, "maps/region_1").apply { mkdirs() }
            val mapFile = File(mapsDir, "tiles.mbtiles").apply { writeText("offline-map-data") }

            val recorder = ResearchTripRecorder(root, newCipher())
            recorder.startSession(validConsent(), validSpec("drive-del-01"), nowUtcMs = 1_000L)
            recorder.recordImu(
                ImuRecord("ACCEL", "550e8400-e29b-41d4-a716-446655440000", 0, 1_000_000_000L, 1_005_000_000L, "m/s^2", "VEHICLE_FLU", "GOOD", 0.05, floatArrayOf(1f, 0f, 9.81f)),
                nowUtcMs = 1_001L
            )
            recorder.recordImu(
                ImuRecord("GYRO", "550e8400-e29b-41d4-a716-446655440000", 0, 1_000_000_000L, 1_005_000_000L, "rad/s", "VEHICLE_FLU", "GOOD", 0.002, floatArrayOf(0f, 0f, 0.01f)),
                nowUtcMs = 1_001L
            )
            recorder.recordGnss(
                GnssRecord("550e8400-e29b-41d4-a716-446655440000", 0, 1_000_000_000L, 1_045_000_000L, "GOOD", 3.5, doubleArrayOf(0.0, 0.0, 100.0)),
                nowUtcMs = 1_002L
            )
            assertTrue(recorder.stopAndFinalize())

            recorder.withdrawAndDelete("drive-del-01")
            assertFalse(File(root, "research_archives/drive-del-01").exists())
            assertTrue(mapFile.exists())
        } finally {
            root.deleteRecursively()
        }
    }

    @Test
    fun `finalized encrypted archive exports decrypted files matching schema`() {
        val root = Files.createTempDirectory("recorder_export").toFile()
        try {
            val recorder = ResearchTripRecorder(root, newCipher())
            assertTrue(recorder.startSession(validConsent(), validSpec("drive-ok-01"), nowUtcMs = 1_000L) is RecorderStartResult.Started)
            recorder.recordImu(
                ImuRecord("ACCEL", "550e8400-e29b-41d4-a716-446655440000", 0, 1_000_000_000L, 1_005_000_000L, "m/s^2", "VEHICLE_FLU", "GOOD", 0.05, floatArrayOf(1f, 0f, 9.81f)),
                nowUtcMs = 1_001L
            )
            recorder.recordImu(
                ImuRecord("GYRO", "550e8400-e29b-41d4-a716-446655440000", 0, 1_000_000_000L, 1_005_000_000L, "rad/s", "VEHICLE_FLU", "GOOD", 0.002, floatArrayOf(0f, 0f, 0.01f)),
                nowUtcMs = 1_001L
            )
            recorder.recordGnss(
                GnssRecord("550e8400-e29b-41d4-a716-446655440000", 0, 1_000_000_000L, 1_045_000_000L, "GOOD", 3.5, doubleArrayOf(0.0, 0.0, 100.0)),
                nowUtcMs = 1_002L
            )
            assertTrue(recorder.stopAndFinalize())

            val exportDir = File(root, "exported/drive-ok-01")
            assertTrue(recorder.exportDecryptedArchive("drive-ok-01", exportDir, nowUtcMs = 1_500L))
            assertTrue(File(exportDir, "manifest.json").isFile)
            assertTrue(File(exportDir, "accel.jsonl").isFile)
            assertTrue(File(exportDir, "gyro.jsonl").isFile)
            assertTrue(File(exportDir, "gnss.jsonl").isFile)
        } finally {
            root.deleteRecursively()
        }
    }

    private fun sample(index: Int, source: String = "ACCEL"): ImuRecord {
        val t = 1_000_000_000L + index * 10_000_000L
        return ImuRecord(source, validSpec().bootEpoch, index.toLong(), t, t + 1000L,
            if (source == "ACCEL") "m/s^2" else "rad/s", "PHONE", "GOOD", 0.01, FloatArray(3))
    }

    private fun finalized(root: File, consent: RecorderConsentConfig = validConsent()): ResearchTripRecorder {
        val recorder = ResearchTripRecorder(root, newCipher())
        assertTrue(recorder.startSession(consent, validSpec(), 1000) is RecorderStartResult.Started)
        repeat(205) { i ->
            assertTrue(recorder.recordImu(sample(i), 1100))
            assertTrue(recorder.recordImu(sample(i, "GYRO"), 1100))
        }
        assertTrue(recorder.recordGnss(GnssRecord(validSpec().bootEpoch, 0, 1_000_000_000L,
            1_001_000_000L, "GOOD", 2.0, DoubleArray(3)), 1100))
        assertTrue(recorder.stopAndFinalize())
        return recorder
    }

    @Test fun expiredArchiveCannotBeExported() {
        val root = Files.createTempDirectory("expiry").toFile()
        try {
            val recorder = finalized(root)
            val dest = File(root, "export")
            assertFalse(recorder.exportDecryptedArchive(validSpec().driveId, dest, 2_000_000))
            assertFalse(dest.exists())
        } finally { root.deleteRecursively() }
    }

    @Test fun missingStreamCannotLeavePartialPlaintext() {
        val root = Files.createTempDirectory("partial").toFile()
        try {
            val recorder = finalized(root)
            val id = validSpec().driveId
            assertTrue(File(root, "research_archives/$id/gnss.jsonl.enc").delete())
            val dest = File(root, "export")
            assertFalse(recorder.exportDecryptedArchive(id, dest, 1500))
            assertFalse(dest.exists())
        } finally { root.deleteRecursively() }
    }

    @Test fun repeatedDriveAndDestinationAreRefused() {
        val root = Files.createTempDirectory("duplicate").toFile()
        try {
            val recorder = finalized(root)
            val dest = File(root, "existing").apply { mkdir() }
            assertFalse(recorder.exportDecryptedArchive(validSpec().driveId, dest, 1500))
            assertTrue(recorder.startSession(validConsent(), validSpec(), 1500) is RecorderStartResult.Refused)
        } finally { root.deleteRecursively() }
    }

    @Test fun rejectsMalformedAndReorderedSamples() {
        val root = Files.createTempDirectory("invalid").toFile()
        val recorder = ResearchTripRecorder(root, newCipher())
        try {
            recorder.startSession(validConsent(), validSpec(), 1000)
            assertFalse(recorder.recordImu(sample(0, "UNKNOWN"), 1100))
            assertFalse(recorder.recordImu(sample(0).copy(values = FloatArray(2)), 1100))
            assertFalse(recorder.recordImu(sample(0).copy(accuracy = Double.NaN), 1100))
            assertFalse(recorder.recordImu(sample(0).copy(bootEpoch = "other"), 1100))
            assertTrue(recorder.recordImu(sample(1), 1100))
            assertFalse(recorder.recordImu(sample(1), 1100))
            assertFalse(recorder.recordImu(sample(0), 1100))
            assertFalse(recorder.recordImu(sample(2).copy(frame = "VEHICLE_FLU"), 1100))
        } finally { recorder.stopAndAbandon(); root.deleteRecursively() }
    }

    @Test fun mismatchedConsentDatesAreRefused() {
        val root = Files.createTempDirectory("consent").toFile()
        try {
            val consent = validConsent().copy(retentionExpiryIso = "2099-01-01T00:00:00Z")
            val recorder = ResearchTripRecorder(root, newCipher())
            assertTrue(recorder.startSession(consent, validSpec(), 1000) is RecorderStartResult.Refused)
        } finally { root.deleteRecursively() }
    }

    @Test fun phoneFrameSurvivesExport() {
        val root = Files.createTempDirectory("phone-frame").toFile()
        try {
            val expiry = java.time.Instant.parse("2099-01-01T00:00:00Z")
            val recorder = finalized(root, validConsent(expiry.toEpochMilli()))
            val dest = File(root, "export")
            assertTrue(recorder.exportDecryptedArchive(validSpec().driveId, dest, 1500))
            assertFalse(File(dest, "manifest.json").readText().contains("VEHICLE_FLU"))
            // CI checks the actual decrypted Android export with the Python intake tool.
            System.getProperty("pilotReaderRoot")?.let { repo ->
                val process = ProcessBuilder("python3", "-m", "ml.src.data.aeronavis_pilots",
                    "--license-reference", "synthetic-test-only", dest.absolutePath)
                    .directory(File(repo)).redirectErrorStream(true).start()
                try {
                    assertTrue(process.waitFor(30, java.util.concurrent.TimeUnit.SECONDS))
                    val output = process.inputStream.bufferedReader().readText()
                    org.junit.Assert.assertEquals(output, 0, process.exitValue())
                    assertTrue(output.contains("CHECK_REFERENCE_AND_MOUNT"))
                } finally {
                    if (process.isAlive) process.destroyForcibly()
                }
            }
        } finally { root.deleteRecursively() }
    }

    @Test
    fun chunkedStreamingFlushesMultipleEncryptedChunksAndWipesOnAbandon() {
        val root = Files.createTempDirectory("chunked-stream").toFile()
        try {
            // Tiny 256-byte flush threshold forces many encrypted chunk flushes.
            val recorder = ResearchTripRecorder(
                privateRootDir = root,
                cipher = newCipher(),
                maxStreamBytes = 1024 * 1024L,
                flushThresholdBytes = 256
            )
            assertTrue(recorder.startSession(validConsent(), validSpec("drive-chunked-01"), 1000) is RecorderStartResult.Started)
            repeat(50) { i ->
                assertTrue(recorder.recordImu(sample(i), 1100))
                assertTrue(recorder.recordImu(sample(i, "GYRO"), 1100))
            }
            assertTrue(recorder.recordGnss(GnssRecord(validSpec().bootEpoch, 0, 1_000_000_000L,
                1_001_000_000L, "GOOD", 2.0, DoubleArray(3)), 1100))
            assertTrue(recorder.stopAndFinalize())

            val dest = File(root, "export-chunked")
            assertTrue(recorder.exportDecryptedArchive("drive-chunked-01", dest, 1500))
            val accelLines = File(dest, "accel.jsonl").readLines()
            val gyroLines = File(dest, "gyro.jsonl").readLines()
            assertTrue(accelLines.size == 50)
            assertTrue(gyroLines.size == 50)
            assertFalse(File(root, "research_archives/drive-chunked-01/accel.chunks.enc").exists())

            // Abandoned session must wipe temporary chunk files.
            assertTrue(recorder.startSession(validConsent(), validSpec("drive-chunked-abandon"), 1000) is RecorderStartResult.Started)
            repeat(20) { i ->
                assertTrue(recorder.recordImu(sample(i), 1100))
            }
            recorder.stopAndAbandon()
            assertFalse(File(root, "research_staging/drive-chunked-abandon").exists())
        } finally {
            root.deleteRecursively()
        }
    }

    @Test
    fun streamSizeCapPreventsUnboundedGrowthAndRefusesFinalize() {
        val root = Files.createTempDirectory("stream-cap").toFile()
        try {
            val recorder = ResearchTripRecorder(
                privateRootDir = root,
                cipher = newCipher(),
                maxStreamBytes = 512L,
                flushThresholdBytes = 128
            )
            assertTrue(recorder.startSession(validConsent(), validSpec("drive-capped-01"), 1000) is RecorderStartResult.Started)
            repeat(20) { i ->
                recorder.recordImu(sample(i), 1100)
                recorder.recordImu(sample(i, "GYRO"), 1100)
            }
            assertTrue(recorder.recordGnss(GnssRecord(validSpec().bootEpoch, 0, 1_000_000_000L,
                1_001_000_000L, "GOOD", 2.0, DoubleArray(3)), 1100))
            assertFalse(recorder.stopAndFinalize())
            assertFalse(File(root, "research_archives/drive-capped-01").exists())
            assertTrue(recorder.droppedEventCount() > 0L)
        } finally {
            root.deleteRecursively()
        }
    }
}
