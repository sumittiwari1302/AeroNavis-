package org.aeronavis.regions

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.ByteArrayInputStream
import java.security.MessageDigest

class AllIndiaCatalogTest {

    @get:Rule
    val tempFolder = TemporaryFolder()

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
    fun onDemandDownloadVerifiesSha256AndInstallsStarterGraphData() {
        val filesDir = tempFolder.newFolder("files").toPath()
        val pune = requireNotNull(AllIndiaCatalog.findById("in-mh-pune-v1"))

        val payload = "synthetic-pune-pack-bytes".toByteArray(Charsets.UTF_8)
        val sha = MessageDigest.getInstance("SHA-256").digest(payload).joinToString("") { "%02x".format(it) }

        val downloaded = IndiaPackService.downloadPackToFilesDir(
            entry = pune,
            filesDir = filesDir,
            expectedSha256 = sha,
            streamOpener = { ByteArrayInputStream(payload) }
        )
        assertTrue(downloaded.toFile().exists())

        val pack = IndiaPackService.installStarterSmokeFixture(pune, filesDir)
        assertTrue(pack.isStarterFixture)
        assertEquals("in-mh-pune-v1", pack.viewport.regionId)
        assertFalse(pack.viewport.centerLat.isNaN())
        assertEquals(setOf("start", "mid", "end"), pack.graph.nodes)
        assertEquals(2, pack.graph.edges.size)
        assertEquals(1000.0, pack.graph.edges.sumOf { it.distanceM }, 0.01)
    }
}
