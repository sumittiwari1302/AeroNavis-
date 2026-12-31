package org.aeronavis.app

import android.os.Bundle
import android.os.SystemClock
import androidx.test.platform.app.InstrumentationRegistry
import com.aeronavis.core.maps.router.Maneuver
import com.aeronavis.core.maps.router.RouteRequest
import com.aeronavis.core.maps.router.RouteResult
import com.aeronavis.core.maps.router.RouteStatus
import org.aeronavis.regions.BoundingBox
import org.aeronavis.regions.LoadedRegionPack
import org.aeronavis.regions.MapLibreRegionViewport
import org.aeronavis.regions.RegionGraphData
import org.aeronavis.regions.RegionGraphEdge
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Test

/** Test assets only. Measures the in-memory pinned router, excluding import, UI and drawing. */
class RoutingWorkloadTest {
    @Test fun restrictedUrbanRoutes() {
        assumeTrue(InstrumentationRegistry.getArguments().getString("routingWorkload") == "true")
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        fun report(message: String) = instrumentation.sendStatus(2, Bundle().apply {
            putString("stream", message + "\n")
        })
        val nodes = mutableSetOf<String>()
        val edges = mutableListOf<RegionGraphEdge>()
        val bans = mutableSetOf<Pair<String, String>>()
        val relations = mutableListOf<List<String>>()
        val queries = mutableListOf<List<String>>()
        val reroutes = mutableListOf<List<String>>()
        instrumentation.context.assets.open("routing.tsv").bufferedReader().useLines { lines ->
            lines.forEach { line ->
                val f = line.split('\t')
                when (f[0]) {
                    "source" -> report(f[1])
                    "edge" -> {
                        nodes.add(f[1])
                        nodes.add(f[2])
                        edges.add(RegionGraphEdge(f[1], f[2], f[3].toDouble(), f[4] == "1"))
                    }
                    "ban" -> bans.add("${f[1]}->${f[2]}" to "${f[2]}->${f[3]}")
                    "relation" -> relations.add(f.drop(1))
                    "query" -> queries.add(f.drop(1))
                    "reroute" -> reroutes.add(f.drop(1))
                    else -> error("Unknown workload record")
                }
            }
        }
        val graph = RegionGraphData(nodes, edges, bans)
        val viewport = MapLibreRegionViewport("bench", "Bremen", 53.08, 8.8,
            BoundingBox(52.0, 8.0, 54.0, 10.0), null, "1")
        val region = IndiaRegionRouterBridge.toRouter(LoadedRegionPack(viewport, graph, false))
        val router = region.router
        val vias = relations.mapTo(mutableSetOf()) { it[3] }
        val exits = mutableMapOf<String, MutableMap<String, Double>>()
        fun exit(a: String, b: String, distance: Double) {
            if (a in vias) exits.getOrPut(a) { mutableMapOf() }[b] = distance
        }
        edges.forEach {
            exit(it.from, it.to, it.distanceM)
            if (!it.isOneWay) exit(it.to, it.from, it.distanceM)
        }
        var complex = 0
        var detours = 0
        var sequence = 0L
        for ((id, kind, from, via, to) in relations) {
            val options = exits.getValue(via).keys
            if (options.size >= 4) complex++
            val forbidden = if (kind.startsWith("only_")) options - to else setOf(to)
            assertTrue("Missing exit for relation $id", to in options)
            for ((target, length) in exits.getValue(via)) {
                val request = RouteRequest("check", ++sequence, "1", via, target, incomingFrom = from)
                val direct = RouteResult("check", sequence, "1", RouteStatus.SUCCESS,
                    listOf(Maneuver("Proceed from $via to $target", length, via, target)),
                    length, listOf(via, target))
                // The edge itself is legal. Only the approach can change this answer.
                assertTrue(router.accepts(request.copy(incomingFrom = null), direct))
                val allowed = ("$from->$via" to "$via->$target") !in bans
                if (target in forbidden) assertTrue("Relation $id", !allowed)
                assertEquals("Relation $id", allowed, router.accepts(request, direct))
            }
            if (options.size >= 4 && kind.startsWith("no_") && via != to) {
                val request = RouteRequest("turns", ++sequence, "1", via, to, incomingFrom = from)
                val result = router.submitRequest(request)
                if (result.status == RouteStatus.DISCONNECTED) continue
                assertTrue(router.accepts(request, result))
                assertTrue(result.geometryNodes[1] != to)
                detours++
            }
        }
        report("nodes=${nodes.size} arcs=${region.directedEdgeCount} relations=${relations.size} bans=${bans.size} complex=$complex detours=$detours")
        assertTrue(complex > 0 && detours > 0)
        fun measure(label: String, workload: List<List<String>>) {
            assertEquals(50, workload.size)
            assertEquals(50, workload.map { it.first() }.distinct().size)
            val times = workload.map { fields ->
                val (a, b, millimetres) = fields
                val expected = millimetres.toLong() / 1000.0
                require(expected in 20000.0..21000.0)
                val request = RouteRequest(label, ++sequence, "1", a, b, incomingFrom = fields.getOrNull(3))
                val start = SystemClock.elapsedRealtimeNanos()
                val result = router.submitRequest(request)
                assertTrue(router.accepts(request, result))
                val elapsed = (SystemClock.elapsedRealtimeNanos() - start) / 1e6
                assertEquals("$a to $b", expected, result.totalDistanceM, 0.0001)
                elapsed
            }.sorted()
            report("$label n=${times.size} medianMs=${(times[24]+times[25])/2} p95Ms=${times[47]} maxMs=${times.last()}")
            assertTrue("20 km $label p95 exceeds 2 seconds", times[47] <= 2000.0)
        }
        measure("route", queries)
        measure("reroute", reroutes)
    }
}
