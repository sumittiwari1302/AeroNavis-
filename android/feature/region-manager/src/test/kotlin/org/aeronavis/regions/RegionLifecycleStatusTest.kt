package org.aeronavis.regions

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.nio.file.Files

class RegionLifecycleStatusTest {

    @get:Rule
    val tempFolder = TemporaryFolder()

    @Test
    fun classifiesAllSixPackStatesAndSafelyDeletesInstalledPack() {
        val filesDir = tempFolder.newFolder("files").toPath()
        val pune = requireNotNull(AllIndiaCatalog.findById("in-mh-pune-v1"))

        // 1. NOT_DOWNLOADED
        val initial = RegionLifecycleManager.inspectStatus(filesDir, pune)
        assertEquals(RegionPackStatus.NOT_DOWNLOADED, initial.status)
        assertNull(initial.installedVersion)
        assertEquals(0L, initial.installedBytes)

        // 2. DOWNLOADING
        val downloading = RegionLifecycleManager.inspectStatus(filesDir, pune, isDownloading = true)
        assertEquals(RegionPackStatus.DOWNLOADING, downloading.status)

        // 3. INSTALLED
        val dir = IndiaPackService.regionDir(filesDir, pune)
        Files.createDirectories(dir)
        Files.writeString(dir.resolve("graph.json"), """{"nodes":["start","end"],"edges":[]}""")
        val installed = RegionLifecycleManager.inspectStatus(filesDir, pune)
        assertEquals(RegionPackStatus.INSTALLED, installed.status)
        assertEquals(pune.version, installed.installedVersion)
        assertTrue(installed.installedBytes > 0L)

        // 4. UPDATE_AVAILABLE when catalog bumps version
        val newerPune = pune.copy(version = "2027.01.01", sequence = 2L)
        val updateAvail = RegionLifecycleManager.inspectStatus(filesDir, newerPune)
        assertEquals(RegionPackStatus.UPDATE_AVAILABLE, updateAvail.status)
        assertEquals(pune.version, updateAvail.installedVersion)

        // 5. INCOMPATIBLE when manifest schema_version mismatches
        Files.writeString(dir.resolve("manifest.json"), """{"schema_version":"99.0.0"}""")
        val incompatible = RegionLifecycleManager.inspectStatus(filesDir, pune)
        assertEquals(RegionPackStatus.INCOMPATIBLE, incompatible.status)
        Files.deleteIfExists(dir.resolve("manifest.json"))

        // 6. CORRUPTED when graph.json is truncated/invalid
        Files.writeString(dir.resolve("graph.json"), "{bad-json")
        val corrupted = RegionLifecycleManager.inspectStatus(filesDir, pune)
        assertEquals(RegionPackStatus.CORRUPTED, corrupted.status)

        // 7. Safe deletion
        assertTrue(RegionLifecycleManager.deleteInstalledPack(filesDir, pune))
        assertFalse(Files.exists(dir))
        assertEquals(RegionPackStatus.NOT_DOWNLOADED, RegionLifecycleManager.inspectStatus(filesDir, pune).status)
    }
}
