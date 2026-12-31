package org.aeronavis.app

import com.aeronavis.core.maps.router.Maneuver
import com.aeronavis.core.navigation.matching.RoadHypothesisScorer
import org.aeronavis.app.trip.estimator.EstimatorMode
import org.aeronavis.app.trip.estimator.PublishedPose
import org.aeronavis.app.trip.coordinator.roadCues
import com.aeronavis.core.maps.router.RouteRequest
import com.aeronavis.core.maps.router.RouteStatus
import java.nio.file.Files
import java.nio.file.Paths
import java.security.KeyPairGenerator
import java.security.MessageDigest
import java.security.Signature
import java.util.Base64
import java.util.zip.ZipEntry
import java.util.zip.ZipFile
import java.util.zip.ZipOutputStream
import com.google.gson.JsonParser
import javax.crypto.Mac
import javax.crypto.spec.SecretKeySpec
import kotlinx.coroutines.*
import org.aeronavis.app.trip.coordinator.Stage
import kotlinx.coroutines.flow.first
import org.aeronavis.regions.AllIndiaCatalog
import org.aeronavis.regions.BoundingBox
import org.aeronavis.regions.Junction
import org.aeronavis.regions.LoadedRegionPack
import org.aeronavis.regions.MapLibreRegionViewport
import org.aeronavis.regions.RegionGraphData
import org.aeronavis.regions.RegionGraphEdge
import org.aeronavis.regions.IndiaPackService
import org.aeronavis.storage.transfer.RegionTransfer
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class SignedIndiaPackTest {
    @get:Rule val tempFolder = TemporaryFolder()

    @Test fun geometryVerticesDoNotRepeatSpeechAndJunctionsRemainDistinct() {
        val steps = listOf(Maneuver("Main", 20.0, "a", "b"), Maneuver("Main", 15.0, "b", "c"),
            Maneuver("Main", 5.0, "c", "d"), Maneuver("Main", 5.0, "d", "c"),
            Maneuver("Park", 3.0, "c", "e"))
        val cues = roadCues(steps, setOf("c"))
        assertEquals(listOf(0, 0, 2, 3, 4), cues.map { it.startIndex })
        assertEquals(listOf(35.0, 15.0, 5.0, 5.0, 3.0), cues.map { it.remainingM })
    }

    @Test fun dividedCarriagewaysNeedDirectionWhenPositionOverlapsBoth() {
        // H.-H.-Meier-Allee, Bremen, ways 4005919 and 4319818, 2026-12-30.
        // © OpenStreetMap contributors, ODbL 1.0, https://www.openstreetmap.org/copyright
        val places = mapOf(
            "21317353" to Junction("NE entry", 53.0899345, 8.8442503),
            "1903941784" to Junction("NE exit", 53.0904191, 8.8448535),
            "3230833898" to Junction("SW entry", 53.0903601, 8.8445575),
            "26220563" to Junction("SW exit", 53.0899937, 8.8441080)
        )
        val graph = RegionGraphData(places.keys, listOf(
            RegionGraphEdge("21317353", "1903941784", 67.3, true),
            RegionGraphEdge("3230833898", "26220563", 50.6, true)
        ), junctions = places)
        val viewport = MapLibreRegionViewport("bremen", "Bremen", 53.0901768, 8.8445519,
            BoundingBox(53.08, 8.84, 53.10, 8.85), null, "1")
        val region = IndiaRegionRouterBridge.toRouter(LoadedRegionPack(viewport, graph, false))
        val diagram = requireNotNull(region.diagram)
        // A controlled position in the median. Both roads intersect its 12 m radius.
        fun score(velocity: DoubleArray?) = RoadHypothesisScorer().score(
            diagram.roadCandidates(PublishedPose(1, "trip", "boot", 1, EstimatorMode.SATELLITE_ONLY,
                true, false, positionEnu = doubleArrayOf(-7.0, 0.0, 0.0),
                velocityEnu = velocity, horizontalBoundM = 12.0)), 12.0)
        assertTrue(score(null).isAmbiguous)
        assertTrue(score(doubleArrayOf(0.3, 0.4, 0.0)).isAmbiguous)
        assertEquals("21317353", score(doubleArrayOf(6.0, 8.0, 0.0)).hypotheses.single().segmentId)
        assertEquals("3230833898", score(doubleArrayOf(-6.0, -8.0, 0.0)).hypotheses.single().segmentId)
        for ((from, to) in diagram.roads) {
            val reverse = region.router.submitRequest(RouteRequest("reverse", 1, "1", to, from))
            assertEquals(RouteStatus.DISCONNECTED, reverse.status)
        }
    }

    @Test fun parallelRoadsPreferOneMetreOverTenAndWithholdAmbiguousCues() = runBlocking {
        // Local ENU at the equator. Put the farther road first in the graph.
        fun degrees(metres: Double) = Math.toDegrees(metres / 6378137.0)
        val places = mapOf(
            "c" to Junction("North west", degrees(11.0), 0.0),
            "d" to Junction("North east", degrees(11.0), degrees(200.0)),
            "a" to Junction("South west", 0.0, 0.0),
            "b" to Junction("South east", 0.0, degrees(200.0))
        )
        val graph = RegionGraphData(places.keys, listOf(
            RegionGraphEdge("c", "d", 200.0, true, instruction = "North road"),
            RegionGraphEdge("d", "b", 11.0, true, instruction = "Connector"),
            RegionGraphEdge("a", "b", 200.0, true, instruction = "South road")
        ), junctions = places)
        val viewport = MapLibreRegionViewport("parallel", "Test", 0.0, 0.0,
            BoundingBox(-0.01, -0.01, 0.01, 0.01), tempFolder.root.toPath(), "1")
        val region = IndiaRegionRouterBridge.toRouter(LoadedRegionPack(viewport, graph, false), digest = "test")
        val preview = requireNotNull(region.preview("c", "b"))
        val trips = TripController()
        var now = 1_000_000_000L
        val id = requireNotNull(trips.startGuidance(preview.plan, true, Dispatchers.Unconfined, { now }) { Access.READY })
        assertTrue(trips.attach(id) {})
        val flow = requireNotNull(trips.state.value.journey)
        fun fix(east: Double, north: Double, heading: Double?) {
            now += 1_000_000_000L
            trips.location(id, Access.READY, now, degrees(north), degrees(east), 5.0,
                speed = 10.0, course = heading)
        }
        try {
            fix(70.0, 1.0, null)
            assertEquals(Stage.PAUSED, flow.value.stage)
            assertEquals(null, flow.value.instruction)
            for (x in listOf(80.0, 90.0, 100.0)) fix(x, 1.0, Math.PI / 2)
            val live = withTimeout(3000) { flow.first { it.stage == Stage.GUIDING } }
            assertEquals(listOf("a", "b"), live.route?.geometryNodes)
            assertEquals("Continue on the current road", live.instruction)
            assertEquals(100.0, requireNotNull(live.nextDistanceM), 0.001)
            fix(110.0, 5.5, Math.PI / 2)
            assertEquals(Stage.PAUSED, flow.value.stage)
            assertEquals(null, flow.value.instruction)
            assertEquals(null, flow.value.nextDistanceM)
        } finally {
            trips.stop(id)
        }
    }

    @Test fun fourWayJunctionPreviewsOnlyTheSelectedExitAndSuppressesStaleTurns() = runBlocking {
        val places = mapOf(
            "a" to Junction("West", 0.0, -0.001),
            "b" to Junction("Junction", 0.0, 0.0),
            "c" to Junction("North", 0.001, 0.0),
            "d" to Junction("South", -0.001, 0.0),
            "e" to Junction("East", 0.0, 0.001)
        )
        val graph = RegionGraphData(places.keys, listOf(
            RegionGraphEdge("a", "b", 111.0, true, instruction = "Follow Main"),
            RegionGraphEdge("b", "c", 111.0, true, instruction = "Turn left onto Park"),
            RegionGraphEdge("b", "d", 111.0, true, instruction = "Turn right onto South"),
            RegionGraphEdge("b", "e", 111.0, true, instruction = "Follow Main")
        ), junctions = places)
        val viewport = MapLibreRegionViewport("test", "Test", 0.0, 0.0,
            BoundingBox(-0.01, -0.01, 0.01, 0.01), tempFolder.root.toPath(), "1")
        val region = IndiaRegionRouterBridge.toRouter(LoadedRegionPack(viewport, graph, false), digest = "test")
        val preview = requireNotNull(region.preview("a", "c"))
        val trips = TripController()
        var now = 1_000_000_000L
        val id = requireNotNull(trips.startGuidance(preview.plan, true, Dispatchers.Unconfined, { now }) { Access.READY })
        assertTrue(trips.attach(id) {})
        val owner = requireNotNull(trips.activeTrip(id))
        val flow = owner.state
        fun fix(x: Int, y: Int = 0, speed: Double = 11.1) {
            now += 1_000_000_000L
            trips.location(id, Access.READY, now, y * 0.0001, x * 0.0001, 1.5,
                speed = speed, course = if (y == 0) Math.PI / 2 else 0.0)
        }
        try {
            repeat(4) { fix(it - 10) }
            val start = withTimeout(3000) { flow.first { it.stage == Stage.GUIDING } }
            assertEquals(0, start.announcementIndex)
            fix(-6)
            fix(-5)
            assertEquals(0, flow.value.announcementIndex)
            fix(-4)
            fix(-3)
            assertEquals(1, flow.value.announcementIndex)
            // Braking cannot alternate between the earlier instruction and the upcoming turn.
            fix(-2, speed = 2.0)
            val approaching = flow.value
            assertEquals("At the next junction, turn left onto Park", approaching.instruction)
            assertEquals(0, approaching.stepIndex)
            assertEquals(22.2, requireNotNull(approaching.nextDistanceM), 0.5)
            val key = requireNotNull(approaching.route).requestId to approaching.announcementIndex
            assertTrue(owner.canAnnounce(key))
            owner.playbackStarted(key)
            fix(-1)
            fix(0)
            assertEquals(1, flow.value.stepIndex)
            assertEquals("Turn left onto Park", flow.value.instruction)
            assertEquals(key.second, flow.value.announcementIndex)
            assertTrue(!owner.canAnnounce(key))
            fix(0, 1)
            assertEquals("Continue on the current road", flow.value.instruction)
            assertTrue(!owner.canAnnounce(key))
        } finally {
            trips.stop(id)
        }
    }

    @Test fun midEdgeStartBeyondJunctionRadiusCannotTakeShortcutBehindDriver() = runBlocking {
        val places = mapOf(
            "a" to Junction("West", 0.0, 0.0),
            "b" to Junction("East", 0.0, 0.004),
            "c" to Junction("North", 0.001, 0.0)
        )
        val graph = RegionGraphData(places.keys, listOf(
            RegionGraphEdge("a", "b", 445.0, true, instruction = "Turn east"),
            RegionGraphEdge("a", "c", 111.0, true, instruction = "Turn north"),
            RegionGraphEdge("b", "c", 459.0, true, instruction = "Continue northwest")
        ), junctions = places)
        val viewport = MapLibreRegionViewport("test", "Test", 0.0, 0.0,
            BoundingBox(-0.01, -0.01, 0.01, 0.01), tempFolder.root.toPath(), "1")
        val region = IndiaRegionRouterBridge.toRouter(LoadedRegionPack(viewport, graph, false), digest = "test")
        val preview = requireNotNull(region.preview("a", "c"))
        assertEquals(listOf("a", "c"), preview.route.geometryNodes)
        val trips = TripController()
        var now = 1_000_000_000L
        val id = requireNotNull(trips.startGuidance(preview.plan, true, Dispatchers.Unconfined, { now }) { Access.READY })
        assertTrue(trips.attach(id) {})
        val flow = requireNotNull(trips.state.value.journey)
        try {
            for (lon in listOf(0.0018, 0.0019, 0.002)) {
                now += 1_000_000_000L
                trips.location(id, Access.READY, now, 0.0, lon, 2.0, speed = 11.13, course = Math.PI / 2)
            }
            val live = withTimeout(3000) { flow.first { it.stage == Stage.GUIDING } }
            assertEquals(listOf("a", "b", "c"), live.route?.geometryNodes)
            assertEquals(222.5, requireNotNull(live.nextDistanceM), 1.0)
            now += 1_000_000_000L
            trips.location(id, Access.READY, now, 0.0, 0.0021, 2.0, speed = 11.13, course = 3 * Math.PI / 2)
            assertEquals(Stage.PAUSED, flow.value.stage)
            assertEquals(null, flow.value.instruction)
        } finally {
            trips.stop(id)
        }
    }

    @Test fun publicationChecksAnEphemeralRsaSignatureAndEveryCatalogEntry() {
        val key = KeyPairGenerator.getInstance("RSA").apply { initialize(2048) }.generateKeyPair()
        val encoder = Base64.getEncoder()
        fun digest(bytes: ByteArray) = MessageDigest.getInstance("SHA-256")
            .digest(bytes).joinToString("") { "%02x".format(it) }
        val root = tempFolder.newFolder("publication").toPath()
        val fixture = ZipFile(requireNotNull(System.getProperty("indiaTestPack"))).use { zip ->
            zip.entries().asSequence().associate { entry ->
                entry.name to zip.getInputStream(entry).use { it.readBytes() }
            }.toMutableMap()
        }
        val manifest = JsonParser.parseString(fixture.getValue("manifest.json").decodeToString()).asJsonObject
        manifest.addProperty("signing_key_id", digest(key.public.encoded))
        val raw = (manifest.toString() + "\n").toByteArray()
        fixture["manifest.json"] = raw
        fixture["manifest.sig"] = Signature.getInstance("SHA256withRSA").run {
            initSign(key.private)
            update(raw)
            encoder.encode(sign())
        }
        val archive = root.resolve("in-del-pragati-v1/2026.12.24/pack.zip")
        Files.createDirectories(archive.parent)
        ZipOutputStream(Files.newOutputStream(archive)).use { zip ->
            for ((name, bytes) in fixture) {
                zip.putNextEntry(ZipEntry(name))
                zip.write(bytes)
                zip.closeEntry()
            }
        }
        // Only the catalog resource is needed to exercise the host reader.
        val container = root.resolve("test-catalog.zip")
        val entry = """{"region_id":"in-del-pragati-v1","version":"2026.12.24","sequence":1,
            "name":"Fixture","state_or_ut":"Test","kind":"CITY","download_url":"https://example.invalid",
            "bbox":{"min_lat":28.6,"max_lat":28.62,"min_lon":77.23,"max_lon":77.25},
            "archive_bytes":${Files.size(archive)},"expanded_bytes":1000000,
            "sha256":"${digest(Files.readAllBytes(archive))}"}"""
        fun checkCatalog(entries: String) {
            ZipOutputStream(Files.newOutputStream(container)).use {
                it.putNextEntry(ZipEntry("all_india_regions.json"))
                it.write("""{"regions":[$entries]}""".toByteArray())
                it.closeEntry()
            }
            IndiaPublication.main(arrayOf(container.toString(), encoder.encodeToString(key.public.encoded), root.toString()))
        }
        checkCatalog(entry)
        val missing = entry.replace("in-del-pragati-v1", "in-missing-v1")
        org.junit.Assert.assertThrows(IllegalStateException::class.java) { checkCatalog("$entry,$missing") }
    }

    @Test
    fun signedPythonPackSurvivesRestartAndRejectsTampering() = runBlocking {
        val archive = Paths.get(requireNotNull(System.getProperty("indiaTestPack")))
        val bytes = Files.readAllBytes(archive)
        val entry = AllIndiaCatalog.load().first().copy(
            regionId = "in-del-pragati-v1", version = "2026.12.24", sequence = 1,
            bbox = org.aeronavis.regions.BoundingBox(28.60, 77.23, 28.62, 77.25),
            archiveBytes = bytes.size.toLong(),
            sha256 = MessageDigest.getInstance("SHA-256").digest(bytes).joinToString("") { "%02x".format(it) }
        )
        val verifier = RegionTransfer.SignatureVerifier { key, raw, signature ->
            val mac = Mac.getInstance("HmacSHA256")
            mac.init(SecretKeySpec("test-only".toByteArray(), "HmacSHA256"))
            key == "test" && mac.doFinal(raw).joinToString("") { "%02x".format(it) } == signature
        }
        IndiaPublication.verify(entry, archive, verifier)
        assertTrue(runCatching { IndiaPublication.verify(entry, archive, IndiaPublisher("")) }.isFailure)
        val root = tempFolder.newFolder("python-pack").toPath()
        val controller = IndiaRegionController(verifier = verifier)
        val ready = controller.importRegion(entry, root) { bytes.inputStream() }
        assertTrue(ready.toString(), ready is RegionSelectionState.Ready)
        val region = (ready as RegionSelectionState.Ready).region
        assertTrue(Files.isRegularFile(region.viewport.mbtilesPath))
        val route = region.router.submitRequest(RouteRequest("test", 1, entry.version, "a", "b"))
        assertEquals(RouteStatus.SUCCESS, route.status)
        assertEquals(42.0, route.totalDistanceM, 0.0)
        assertEquals(1, region.estimatedMinutes(route))
        assertEquals(null, region.copy(roadClasses = emptyMap()).estimatedMinutes(route))
        assertEquals("b", region.lookup("park   12").single().id)
        assertEquals("b", region.lookup("LIBRARY").single().id)
        assertEquals("a", region.lookup("west").single().id)
        assertTrue(region.lookup("  ").isEmpty())
        assertTrue(region.lookup("missing place").isEmpty())
        assertEquals(region.lookup("library"), region.nearbyPlaces("a"))
        assertEquals("b", region.pin(28.61, 77.24043)?.id)
        assertEquals(null, region.pin(28.61, 77.240215))
        assertEquals(null, region.pin(28.612, 77.24))
        assertEquals(null, region.pin(Double.NaN, 77.24))
        assertEquals(null, region.pin(29.0, 77.24))
        org.aeronavis.regions.OfflineTiles(requireNotNull(region.viewport.mbtilesPath)).use { tiles ->
            assertTrue(requireNotNull(tiles.read(14, 11707, 6831)).isNotEmpty())
            assertEquals(null, tiles.read(14, 11707, 9552))
            assertEquals(null, tiles.read(14, -1, 0))
            assertEquals(null, tiles.read(31, 0, 0))
        }
        assertEquals(null, region.preview("b", "a"))
        val preview = requireNotNull(region.preview("a", "b"))
        assertEquals("East gate", preview.plan.diagram.labels["b"])
        assertEquals("Continue to East gate", preview.route.maneuvers.single().instruction)
        val trips = TripController()
        var now = 1_000_000_000L
        val id = requireNotNull(trips.startGuidance(preview.plan, true, Dispatchers.Unconfined, { now }) { Access.READY })
        assertTrue(trips.attach(id) {})
        val journey = requireNotNull(trips.state.value.journey)
        assertEquals(Stage.ACQUIRING, journey.value.stage)
        fun fixes(lon: Double) {
            repeat(3) {
                now += 1_000_000_000L
                trips.location(id, Access.READY, now, 28.61, lon, 2.0)
            }
        }
        fixes(77.24)
        val guiding = withTimeout(3000) { journey.first { it.stage == Stage.GUIDING } }
        assertEquals("Continue to East gate", guiding.instruction)
        fixes(77.24043)
        assertEquals(Stage.ARRIVED, journey.value.stage)
        trips.stop(id)

        suspend fun startOnRoad(course: Double?) {
            val plan = requireNotNull(region.preview("a", "b")).plan
            val live = requireNotNull(trips.startGuidance(plan, true, Dispatchers.Unconfined, { now }) { Access.READY })
            assertTrue(trips.attach(live) {})
            val flow = requireNotNull(trips.state.value.journey)
            for (fraction in listOf(0.3, 0.4, 0.5)) {
                now += 1_000_000_000L
                trips.location(live, Access.READY, now, 28.61, 77.24 + fraction * 0.00043, 2.0,
                    speed = 4.2, course = course)
            }
            if (course == Math.PI / 2) {
                val active = withTimeout(3000) { flow.first { it.stage == Stage.GUIDING } }
                assertEquals("Continue on the current road", active.instruction)
                assertEquals(21.0, requireNotNull(active.nextDistanceM), 1.0)
            } else {
                assertEquals(Stage.PAUSED, flow.value.stage)
                assertEquals(null, flow.value.route)
                assertEquals(null, flow.value.pending)
            }
            trips.stop(live)
        }
        startOnRoad(null)
        startOnRoad(3 * Math.PI / 2)
        startOnRoad(Math.PI / 2)
        val dir = IndiaPackService.regionDir(root, entry)
        // Simulate termination immediately after the old directory was renamed.
        Files.move(dir, dir.resolveSibling(".backup-" + entry.version))
        val reopened = IndiaRegionController(verifier = verifier)
        assertTrue(reopened.selectRegion(entry, root) is RegionSelectionState.Ready)
        assertTrue(reopened.importRegion(entry.copy(sha256 = "0".repeat(64)), root) {
            bytes.inputStream()
        } is RegionSelectionState.Failed)
        assertTrue(reopened.importRegion(entry.copy(bbox = org.aeronavis.regions.BoundingBox(
            28.60, 77.23, 28.62, 77.2401)), root) { bytes.inputStream() } is RegionSelectionState.Failed)
        assertTrue(reopened.selectRegion(entry.copy(sequence = 2), root) is RegionSelectionState.Failed)
        assertTrue(IndiaRegionController().selectRegion(entry, root) is RegionSelectionState.Failed)
        assertTrue(reopened.importRegion(entry, root) { byteArrayOf(1).inputStream() } is RegionSelectionState.Failed)
        assertTrue(reopened.selectRegion(entry, root) is RegionSelectionState.Ready)
        val graph = dir.resolve("graph.json").toFile()
        graph.writeText(graph.readText().replace("42", "41"))
        assertTrue(reopened.selectRegion(entry, root) is RegionSelectionState.Failed)
    }
}
