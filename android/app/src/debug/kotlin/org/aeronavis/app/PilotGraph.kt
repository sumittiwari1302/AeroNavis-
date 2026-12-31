package org.aeronavis.app

import com.aeronavis.core.fusion.nominal.EnuOrigin
import com.aeronavis.core.maps.router.*
import com.google.gson.JsonParser
import org.aeronavis.app.trip.coordinator.*
import org.aeronavis.driving.GroundPoint
import org.aeronavis.driving.LocalDiagram
import org.aeronavis.maps.search.Point
import org.aeronavis.preview.*
import org.aeronavis.storage.regions.Snapshot
import kotlin.io.path.isRegularFile
import kotlin.io.path.readText

/** Fixture adapter only. The pilot has labelled junctions, no surveyed road geometry. */
internal class PilotGraph(private val snapshot: Snapshot, junctions: Map<String, Point>? = null) {
    private val directory = snapshot.directory
    private val graph = directory.resolve("routing/car_graph.json")
    private val pack = PackId(snapshot.region, snapshot.version, snapshot.manifestDigest)
    val points: Map<String, Point>
    private val diagram: LocalDiagram
    private val router: LocalCarRouter
    private val origin: EnuOrigin

    init {
        val ring = JsonParser.parseString(directory.resolve("manifest.json").readText())
            .asJsonObject["coverage_polygon"].asJsonArray[0].asJsonArray.map { it.asJsonArray }
        val west = ring.minOf { it[0].asDouble }
        val east = ring.maxOf { it[0].asDouble }
        val south = ring.minOf { it[1].asDouble }
        val north = ring.maxOf { it[1].asDouble }
        origin = EnuOrigin(south, west, 0.0)
        val labels = mapOf("Pragati Maidan" to "A", "Station" to "B", "Market" to "C", "North Garden" to "D")
        val tiles = JsonParser.parseString(directory.resolve("tiles/region_tiles.json").readText())
            .asJsonObject["tiles"].asJsonArray
        points = junctions ?: tiles.associate {
            val tile = JsonParser.parseString(it.asJsonObject["content"].asString).asJsonObject
            val xy = tile["position"].asJsonArray
            labels.getValue(tile["label"].asString) to Point(
                west + (east - west) * xy[0].asDouble / 1000,
                north - (north - south) * xy[1].asDouble / 600
            )
        }
        require(points.keys == labels.values.toSet())
        val data = JsonParser.parseString(graph.readText()).asJsonObject
        val edges = data["directed_edges"].asJsonArray.map {
            val e = it.asJsonArray
            GraphEdge(e[0].asString, e[1].asString, e[2].asDouble)
        }
        val banned = data["forbidden_turns"].asJsonArray.map {
            val (a, b, c) = it.asJsonArray.map { node -> node.asString }
            "$a->$b" to "$b->$c"
        }.toSet()
        diagram = LocalDiagram(points.mapValues { (_, p) ->
            val xy = localPosition(origin, p.latitude, p.longitude)
            GroundPoint(xy[0], xy[1])
        }, edges.map { it.from to it.to }, "Test only · Do not drive\n" +
            directory.resolve("ATTRIBUTION.txt").readText().trim())
        router = LocalCarRouter(points.keys, edges, banned)
    }

    val planner = RoutePlanner { request ->
        val result = router.submitRequest(RouteRequest(request.tripId, request.requestId,
            request.regionVersion, request.startNode, request.endNode))
        RoutePlanResponse(result.requestId, result.regionVersion, RouteOutcome.valueOf(result.status.name),
            result.totalDistanceM, result.maneuvers.map {
                PreviewManeuver(it.instruction, it.distanceM, it.fromNode, it.toNode)
            }, result.geometryNodes)
    }

    fun plan(preview: PreviewState, requestId: Long, release: suspend () -> Unit): LivePlan? {
        val route = preview.route ?: return null
        val start = preview.manualStart ?: return null
        val destination = preview.destination ?: return null
        val end = destination.nodeId ?: return null
        if (preview.routePhase != PreviewPhase.READY || route.requestId != requestId ||
            PackId(preview.regionId, preview.regionVersion, preview.manifestDigest) != pack ||
            PackId(route.regionId, route.regionVersion, route.manifestDigest) != pack ||
            start.manifestDigest != pack.digest || destination.manifestDigest != pack.digest ||
            route.geometryNodes.size < 2 || route.geometryNodes.first() != start.nodeId ||
            route.geometryNodes.last() != end || end !in points) return null
        return LivePlan(pack, requestId, end, origin, diagram, candidates = { pose ->
            diagram.roadCandidates(pose)
        }, accepts = router::accepts, calculate = { ticket ->
            Reply(pack, router.submitRequest(ticket.request))
        }, healthy = {
            graph.isRegularFile() && directory.resolve("manifest.json").isRegularFile() &&
                directory.resolve("ATTRIBUTION.txt").isRegularFile()
        }, release = release)
    }
}
