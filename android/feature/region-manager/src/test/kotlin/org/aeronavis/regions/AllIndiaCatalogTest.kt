package org.aeronavis.regions

import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.nio.file.Files
import java.security.MessageDigest
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class AllIndiaCatalogTest {

    @get:Rule
    val tempFolder = TemporaryFolder()

    private fun buildZipBytes(entries: Map<String, ByteArray>): ByteArray {
        val baos = ByteArrayOutputStream()
        ZipOutputStream(baos).use { zos ->
            for ((name, bytes) in entries) {
                zos.putNextEntry(ZipEntry(name))
                zos.write(bytes)
                zos.closeEntry()
            }
        }
        return baos.toByteArray()
    }

    private fun sha256Hex(bytes: ByteArray): String =
        MessageDigest.getInstance("SHA-256").digest(bytes).joinToString("") { "%02x".format(it) }

    @Test
    fun emptySqliteDatabaseIsNotAnOfflineMap() {
        val path = tempFolder.newFile("empty.mbtiles").toPath()
        androidx.sqlite.driver.bundled.BundledSQLiteDriver().open(path.toString()).use { db ->
            db.prepare("CREATE TABLE metadata(name TEXT, value TEXT)").use { it.step() }
        }
        org.junit.Assert.assertThrows(IllegalArgumentException::class.java) {
            IndiaPackService.validateTiles(path)
        }
    }

    @Test
    fun catalogIncludesMajorIndianCitiesAndExternalUrls() {
        val catalog = AllIndiaCatalog.load()
        val names = catalog.map { it.name }.toSet()
        for (expected in listOf("Pune", "Mumbai", "Delhi NCR", "Bengaluru", "Hyderabad", "Chennai", "Kolkata")) {
            assertTrue("Missing $expected in catalog", expected in names)
        }
        for (entry in catalog) {
            assertTrue("Invalid bbox for ${entry.regionId}", entry.bbox.isValid())
            assertTrue("Download URL must be HTTPS for ${entry.regionId}", entry.downloadUrl.startsWith("https://"))
            assertEquals("SHA-256 hex length for ${entry.regionId}", 64, entry.sha256.length)
        }
        assertEquals("in-mh-pune-v1", AllIndiaCatalog.search("pune", catalog).first().regionId)
    }

    @Test
    fun downloadAndInstallExtractsValidArchiveAndParsesRestrictions() {
        val filesDir = tempFolder.newFolder("files").toPath()
        val pune = requireNotNull(AllIndiaCatalog.findById("in-mh-pune-v1"))

        val graphJson = """
            {
              "region_id": "in-mh-pune-v1",
              "version": "${pune.version}",
              "nodes": ["j1", "j2", "j3"],
              "edges": [
                {"from": "j1", "to": "j2", "distance_m": 450.0, "one_way": false},
                {"from": "j2", "to": "j3", "distance_m": 550.0, "one_way": true}
              ],
              "forbidden_turns": [["j1", "j2", "j3"]]
            }
        """.trimIndent().toByteArray(Charsets.UTF_8)

        val archiveBytes = buildZipBytes(
            mapOf(
                "graph.json" to graphJson,
                "tiles.mbtiles" to byteArrayOf(1, 2, 3, 4)
            )
        )
        val sha = sha256Hex(archiveBytes)

        val installed = IndiaPackService.downloadAndInstallRegion(
            entry = pune,
            filesDir = filesDir,
            expectedSha256 = sha,
            maxArchiveBytes = archiveBytes.size.toLong(),
            maxExpandedBytes = (graphJson.size + 4).toLong(),
            streamOpener = { ByteArrayInputStream(archiveBytes) }
        )

        assertFalse(installed.isStarterFixture)
        assertEquals("in-mh-pune-v1", installed.viewport.regionId)
        assertNotNull(installed.viewport.mbtilesPath)
        assertEquals(setOf("j1", "j2", "j3"), installed.graph.nodes)
        assertEquals(2, installed.graph.edges.size)
        assertFalse(installed.graph.edges[0].isOneWay)
        assertTrue(installed.graph.edges[1].isOneWay)
        assertEquals(setOf("j1->j2" to "j2->j3"), installed.graph.bannedTurns)
    }

    @Test
    fun zipSlipAndOversizedArchivesFailWithoutCorruptingInstalledRegion() {
        val filesDir = tempFolder.newFolder("files-safe").toPath()
        val pune = requireNotNull(AllIndiaCatalog.findById("in-mh-pune-v1"))

        val validGraph = """
            {
              "region_id": "in-mh-pune-v1",
              "version": "${pune.version}",
              "nodes": ["a", "b"],
              "edges": [{"from": "a", "to": "b", "distance_m": 120.0, "one_way": false}]
            }
        """.trimIndent().toByteArray(Charsets.UTF_8)
        val goodZip = buildZipBytes(mapOf("graph.json" to validGraph))
        IndiaPackService.downloadAndInstallRegion(
            entry = pune,
            filesDir = filesDir,
            expectedSha256 = sha256Hex(goodZip),
            streamOpener = { ByteArrayInputStream(goodZip) }
        )

        // Zip-slip archive must be rejected.
        val evilZip = buildZipBytes(mapOf("../escape.txt" to "bad".toByteArray(Charsets.UTF_8), "graph.json" to validGraph))
        try {
            IndiaPackService.downloadAndInstallRegion(
                entry = pune,
                filesDir = filesDir,
                expectedSha256 = sha256Hex(evilZip),
                streamOpener = { ByteArrayInputStream(evilZip) }
            )
            fail("Expected SecurityException for zip-slip archive")
        } catch (_: SecurityException) {
            // Expected
        }

        // Oversized download must be rejected.
        try {
            IndiaPackService.downloadAndInstallRegion(
                entry = pune,
                filesDir = filesDir,
                expectedSha256 = sha256Hex(goodZip),
                maxArchiveBytes = (goodZip.size - 1).toLong(),
                streamOpener = { ByteArrayInputStream(goodZip) }
            )
            fail("Expected SecurityException for oversized archive")
        } catch (_: SecurityException) {
            // Expected
        }

        // Previously installed region must still load intact.
        val reloaded = IndiaPackService.loadInstalledRegion(pune, filesDir)
        assertNotNull(reloaded)
        assertEquals(setOf("a", "b"), reloaded!!.graph.nodes)
    }

    @Test
    fun productionLoaderRejectsStarterFixtureAndMissingTilesAreExplicit() {
        val filesDir = tempFolder.newFolder("files-starter").toPath()
        val pune = requireNotNull(AllIndiaCatalog.findById("in-mh-pune-v1"))

        assertNull(IndiaPackService.loadInstalledRegion(pune, filesDir))

        val fixtureDir = IndiaPackService.regionDir(filesDir, pune).toFile().apply { mkdirs() }
        fixtureDir.resolve("graph.json").writeText("""
            {"region_id":"${pune.regionId}", "version":"${pune.version}", "starter_fixture":true,
             "nodes":["a","b"], "edges":[{"from":"a","to":"b","distance_m":10}]}
        """.trimIndent())
        val starter = requireNotNull(IndiaPackService.loadInstalledRegion(pune, filesDir, true))
        assertTrue(starter.isStarterFixture)
        assertNull(starter.viewport.mbtilesPath)

        // Default production loader must refuse synthetic starter fixtures.
        try {
            IndiaPackService.loadInstalledRegion(pune, filesDir)
            fail("Expected SecurityException when loading starter fixture in production mode")
        } catch (_: SecurityException) {
            // Expected
        }

        // Even inside a downloaded ZIP, starter_fixture: true must be rejected.
        val starterGraph = Files.readAllBytes(IndiaPackService.regionDir(filesDir, pune).resolve("graph.json"))
        val starterZip = buildZipBytes(mapOf("graph.json" to starterGraph))
        val targetFilesDir = tempFolder.newFolder("files-starter-zip").toPath()
        try {
            IndiaPackService.downloadAndInstallRegion(
                entry = pune,
                filesDir = targetFilesDir,
                expectedSha256 = sha256Hex(starterZip),
                streamOpener = { ByteArrayInputStream(starterZip) }
            )
            fail("Expected SecurityException when activating starter fixture archive")
        } catch (_: SecurityException) {
            // Expected
        }
        assertNull(IndiaPackService.loadInstalledRegion(pune, targetFilesDir))
    }

    @Test
    fun invalidGraphMetadataAndBadEdgesAreRejected() {
        val filesDir = tempFolder.newFolder("files-invalid").toPath()
        val pune = requireNotNull(AllIndiaCatalog.findById("in-mh-pune-v1"))

        val wrongRegionGraph = """
            {
              "region_id": "in-dl-delhi-v1",
              "version": "${pune.version}",
              "nodes": ["a", "b"],
              "edges": [{"from": "a", "to": "b", "distance_m": 100.0}]
            }
        """.trimIndent().toByteArray(Charsets.UTF_8)
        val wrongRegionZip = buildZipBytes(mapOf("graph.json" to wrongRegionGraph))
        try {
            IndiaPackService.downloadAndInstallRegion(
                entry = pune,
                filesDir = filesDir,
                expectedSha256 = sha256Hex(wrongRegionZip),
                streamOpener = { ByteArrayInputStream(wrongRegionZip) }
            )
            fail("Expected IllegalArgumentException for mismatched region_id")
        } catch (_: IllegalArgumentException) {
            // Expected
        }

        val unknownTurnNodeGraph = """
            {
              "region_id": "in-mh-pune-v1",
              "version": "${pune.version}",
              "nodes": ["a", "b"],
              "edges": [{"from": "a", "to": "b", "distance_m": 100.0}],
              "forbidden_turns": [["a", "b", "missing"]]
            }
        """.trimIndent().toByteArray(Charsets.UTF_8)
        val badTurnZip = buildZipBytes(mapOf("graph.json" to unknownTurnNodeGraph))
        try {
            IndiaPackService.downloadAndInstallRegion(
                entry = pune,
                filesDir = filesDir,
                expectedSha256 = sha256Hex(badTurnZip),
                streamOpener = { ByteArrayInputStream(badTurnZip) }
            )
            fail("Expected IllegalArgumentException for unknown turn node")
        } catch (_: IllegalArgumentException) {
            // Expected
        }
    }

    @Test fun tileValidationChecksEveryRowAndRejectsDuplicates() {
        val path = tempFolder.newFile("vector.mbtiles").toPath()
        fun sql(query: String) {
            androidx.sqlite.driver.bundled.BundledSQLiteDriver().open(path.toString()).use { db ->
                db.prepare(query).use { it.step() }
            }
        }
        sql("CREATE TABLE metadata(name TEXT, value TEXT)")
        sql("INSERT INTO metadata VALUES ('format','pbf')")
        sql("CREATE TABLE tiles(zoom_level INTEGER, tile_column INTEGER, tile_row INTEGER, tile_data BLOB)")
        val layer = "X'1A050A01617802'"
        sql("INSERT INTO tiles VALUES (1,0,0,$layer)")
        IndiaPackService.validateTiles(path)
        for (row in listOf("1,0,0,$layer", "1,2,0,$layer", "1,1,0,X'01'", "1,1,0,X'1AFF'", "1,1,0,NULL")) {
            sql("INSERT INTO tiles VALUES ($row)")
            org.junit.Assert.assertThrows(IllegalArgumentException::class.java) {
                IndiaPackService.validateTiles(path)
            }
            sql("DELETE FROM tiles WHERE rowid > 1")
        }
    }

    @Test
    fun downloadReportsProgressAndCleansUpWhenCancelled() {
        val filesDir = tempFolder.newFolder("files-cancel").toPath()
        val pune = requireNotNull(AllIndiaCatalog.findById("in-mh-pune-v1"))
        val payload = ByteArray(16384) { 0x2A }
        val sha = sha256Hex(payload)
        val dest = filesDir.resolve("pack.zip")

        val progressUpdates = mutableListOf<Long>()
        IndiaPackService.downloadPackToFile(
            entry = pune,
            destination = dest,
            expectedSha256 = sha,
            maxArchiveBytes = payload.size.toLong(),
            streamOpener = { ByteArrayInputStream(payload) },
            onProgress = { read, _ -> progressUpdates.add(read) }
        )
        assertTrue(Files.isRegularFile(dest))
        assertTrue(progressUpdates.isNotEmpty())
        assertEquals(payload.size.toLong(), progressUpdates.last())

        val cancelledDest = filesDir.resolve("cancelled.zip")
        var chunks = 0
        org.junit.Assert.assertThrows(java.util.concurrent.CancellationException::class.java) {
            IndiaPackService.downloadPackToFile(
                entry = pune,
                destination = cancelledDest,
                expectedSha256 = sha,
                maxArchiveBytes = payload.size.toLong(),
                streamOpener = { ByteArrayInputStream(payload) },
                isCancelled = { chunks++ >= 1 }
            )
        }
        assertFalse(Files.exists(cancelledDest))
    }
}
