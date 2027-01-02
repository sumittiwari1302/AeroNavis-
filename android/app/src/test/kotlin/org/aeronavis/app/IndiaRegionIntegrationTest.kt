package org.aeronavis.app

import com.aeronavis.core.maps.router.RouteRequest
import com.aeronavis.core.maps.router.RouteStatus
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.security.MessageDigest
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream
import kotlinx.coroutines.runBlocking
import org.aeronavis.regions.AllIndiaCatalog
import org.aeronavis.regions.IndiaPackService
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class IndiaRegionIntegrationTest {

    @get:Rule
    val tempFolder = TemporaryFolder()

    private fun buildPackZip(graphJson: String, includeTiles: Boolean = false): Pair<ByteArray, String> {
        val baos = ByteArrayOutputStream()
        ZipOutputStream(baos).use { zos ->
            zos.putNextEntry(ZipEntry("graph.json"))
            zos.write(graphJson.toByteArray(Charsets.UTF_8))
            zos.closeEntry()
            if (includeTiles) {
                zos.putNextEntry(ZipEntry("tiles.mbtiles"))
                zos.write(byteArrayOf(0x53, 0x51, 0x4c, 0x69))
                zos.closeEntry()
            }
        }
        val bytes = baos.toByteArray()
        val sha = MessageDigest.getInstance("SHA-256").digest(bytes).joinToString("") { "%02x".format(it) }
        return bytes to sha
    }

    @Test
    fun bridgePreservesTwoWayEdgesOneWayEdgesAndTurnRestrictions() {
        val bengaluru = requireNotNull(AllIndiaCatalog.findById("in-ka-bengaluru-v1"))
        val filesDir = tempFolder.newFolder("app-files-routing").toPath()

        val graphJson = """
            {
              "region_id": "in-ka-bengaluru-v1",
              "version": "${bengaluru.version}",
              "nodes": ["A", "B", "C", "D"],
              "edges": [
                {"from": "A", "to": "B", "distance_m": 100.0, "one_way": false},
                {"from": "B", "to": "A", "distance_m": 10.0, "one_way": true, "car_allowed": false},
                {"from": "B", "to": "C", "distance_m": 100.0, "one_way": true},
                {"from": "B", "to": "D", "distance_m": 200.0, "one_way": false},
                {"from": "D", "to": "C", "distance_m": 200.0, "one_way": false}
              ],
              "forbidden_turns": [["A", "B", "C"]]
            }
        """.trimIndent()
        val (bytes, sha) = buildPackZip(graphJson, includeTiles = true)
        val pack = IndiaPackService.downloadAndInstallRegion(
            entry = bengaluru,
            filesDir = filesDir,
            expectedSha256 = sha,
            streamOpener = { ByteArrayInputStream(bytes) }
        )

        val loaded = IndiaRegionRouterBridge.toRouter(pack)
        assertFalse(loaded.isStarterFixture)
        assertTrue(loaded.hasOfflineTiles)
        assertEquals(4, loaded.nodeCount)
        assertEquals(7, loaded.directedEdgeCount) // 3 two-way (6) + 1 one-way (1)
        assertEquals(1, loaded.bannedTurnCount)

        // Reverse along two-way A<->B must succeed.
        val reverseTwoWay = loaded.router.submitRequest(
            RouteRequest("blr-rev", 1L, loaded.viewport.installedVersion, "B", "A")
        )
        assertEquals(RouteStatus.SUCCESS, reverseTwoWay.status)
        assertEquals(listOf("B", "A"), reverseTwoWay.geometryNodes)
        assertEquals(100.0, reverseTwoWay.totalDistanceM, 0.0)

        // Reverse along one-way B->C must NOT succeed directly as C->B.
        val reverseOneWay = loaded.router.submitRequest(
            RouteRequest("blr-oneway", 2L, loaded.viewport.installedVersion, "C", "B")
        )
        assertEquals(RouteStatus.SUCCESS, reverseOneWay.status)
        assertEquals(listOf("C", "D", "B"), reverseOneWay.geometryNodes)

        // Forbidden turn A->B->C must detour through D.
        val detour = loaded.router.submitRequest(
            RouteRequest("blr-turn", 3L, loaded.viewport.installedVersion, "A", "C")
        )
        assertEquals(RouteStatus.SUCCESS, detour.status)
        assertEquals(listOf("A", "B", "D", "C"), detour.geometryNodes)
    }

    @Test
    fun bridgeRejectsStarterFixtureByDefaultAndControllerBlocksReleaseDownloads() = runBlocking {
        val bengaluru = requireNotNull(AllIndiaCatalog.findById("in-ka-bengaluru-v1"))
        val filesDir = tempFolder.newFolder("app-files-policy").toPath()

        val fixtureDir = IndiaPackService.regionDir(filesDir, bengaluru).toFile().apply { mkdirs() }
        fixtureDir.resolve("graph.json").writeText("""
            {"region_id":"${bengaluru.regionId}", "version":"${bengaluru.version}", "starter_fixture":true,
             "nodes":["a","b"], "edges":[{"from":"a","to":"b","distance_m":10}]}
        """.trimIndent())
        val starter = requireNotNull(IndiaPackService.loadInstalledRegion(bengaluru, filesDir, true))
        try {
            IndiaRegionRouterBridge.toRouter(starter)
            fail("Expected SecurityException when bridging starter fixture in production mode")
        } catch (_: SecurityException) {
            // Expected
        }

        // Release-configured controller must NOT download or fall back to starter fixtures.
        val releaseFiles = tempFolder.newFolder("release-files").toPath()
        var networkCalled = false
        val releaseController = IndiaRegionController(
            allowNetworkDownload = false,
            allowStarterFixture = false
        )
        val unavailable = releaseController.selectRegion(
            entry = bengaluru,
            filesDir = releaseFiles,
            streamOpener = {
                networkCalled = true
                error("Network must not be called in release offline mode")
            }
        )
        assertFalse(networkCalled)
        assertTrue(unavailable is RegionSelectionState.Unavailable)
        assertNotNull((unavailable as RegionSelectionState.Unavailable).reason)
    }

    @Test
    fun unsignedGraphCanBeInspectedButCannotBecomeAReleaseRegion() = runBlocking {
        val pune = requireNotNull(AllIndiaCatalog.findById("in-mh-pune-v1"))
        val filesDir = tempFolder.newFolder("installed-real").toPath()
        val graphJson = """
            {
              "region_id": "in-mh-pune-v1",
              "version": "${pune.version}",
              "nodes": ["n1", "n2"],
              "edges": [
                {"from": "n1", "to": "n2", "distance_m": 300.0, "one_way": true, "car_allowed": true}
              ]
            }
        """.trimIndent()
        val (bytes, sha) = buildPackZip(graphJson, includeTiles = false)
        IndiaPackService.downloadAndInstallRegion(
            entry = pune,
            filesDir = filesDir,
            expectedSha256 = sha,
            streamOpener = { ByteArrayInputStream(bytes) }
        )

        val controller = IndiaRegionController(allowNetworkDownload = false, allowStarterFixture = false)
        val result = controller.selectRegion(pune, filesDir)
        assertTrue(result is RegionSelectionState.Failed)
        val region = IndiaRegionRouterBridge.toRouter(requireNotNull(
            IndiaPackService.loadInstalledRegion(pune, filesDir)
        ))
        assertFalse(region.hasOfflineTiles)
        assertEquals(1, region.directedEdgeCount)

        val forward = region.router.submitRequest(RouteRequest("t", 1L, pune.version, "n1", "n2"))
        val reverse = region.router.submitRequest(RouteRequest("t", 2L, pune.version, "n2", "n1"))
        assertEquals(RouteStatus.SUCCESS, forward.status)
        assertEquals(RouteStatus.DISCONNECTED, reverse.status)
    }

    @Test
    fun publisherChecksKeyIdentityAndManifestBytes() {
        val pair = java.security.KeyPairGenerator.getInstance("RSA").apply { initialize(2048) }.generateKeyPair()
        val encoder = java.util.Base64.getEncoder()
        val publisher = IndiaPublisher(encoder.encodeToString(pair.public.encoded))
        val id = MessageDigest.getInstance("SHA-256").digest(pair.public.encoded).joinToString("") { "%02x".format(it) }
        val raw = "test manifest".toByteArray()
        val signature = java.security.Signature.getInstance("SHA256withRSA").run {
            initSign(pair.private)
            update(raw)
            encoder.encodeToString(sign())
        }
        assertTrue(publisher.verify(id, raw, signature))
        assertFalse(publisher.verify("other", raw, signature))
        assertFalse(publisher.verify(id, raw + 1.toByte(), signature))
    }

    @Test
    fun controllerInspectsStatusCancelsAndDeletesInstalledRegion() = runBlocking {
        val pune = requireNotNull(AllIndiaCatalog.findById("in-mh-pune-v1"))
        val filesDir = tempFolder.newFolder("controller-lifecycle").toPath()
        val controller = IndiaRegionController(
            catalogProvider = { listOf(pune) },
            allowNetworkDownload = false,
            allowStarterFixture = false
        )

        assertEquals(
            org.aeronavis.regions.RegionPackStatus.NOT_DOWNLOADED,
            controller.inspectRegionStatus(pune, filesDir).status
        )
        val dir = IndiaPackService.regionDir(filesDir, pune)
        java.nio.file.Files.createDirectories(dir)
        java.nio.file.Files.write(
            dir.resolve("graph.json"),
            """{"nodes":["A","B"],"edges":[]}""".toByteArray(Charsets.UTF_8)
        )
        assertEquals(
            org.aeronavis.regions.RegionPackStatus.INSTALLED,
            controller.inspectRegionStatus(pune, filesDir).status
        )
        assertTrue(controller.deleteRegion(pune, filesDir))
        assertEquals(
            org.aeronavis.regions.RegionPackStatus.NOT_DOWNLOADED,
            controller.inspectRegionStatus(pune, filesDir).status
        )
        controller.cancelSelection()
        assertEquals(RegionSelectionState.Idle, controller.state.value)
    }
}
