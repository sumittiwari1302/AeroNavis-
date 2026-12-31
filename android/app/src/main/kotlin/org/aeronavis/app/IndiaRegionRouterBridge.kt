package org.aeronavis.app

import com.aeronavis.core.fusion.nominal.EnuOrigin
import com.aeronavis.core.maps.router.*
import com.aeronavis.core.navigation.matching.RoadSegmentCandidate
import org.aeronavis.app.trip.coordinator.*
import org.aeronavis.app.trip.estimator.PublishedPose
import org.aeronavis.driving.GroundPoint
import org.aeronavis.driving.LocalDiagram
import org.aeronavis.regions.Junction
import kotlin.math.hypot
import org.aeronavis.regions.LoadedRegionPack
import org.aeronavis.regions.MapLibreRegionViewport

data class LoadedIndiaRegion(
    val viewport: MapLibreRegionViewport,
    val router: LocalCarRouter,
    val isStarterFixture: Boolean,
    val nodeCount: Int = 0,
    val directedEdgeCount: Int = 0,
    val bannedTurnCount: Int = 0,
    val hasOfflineTiles: Boolean = false,
    val places: Map<String, Junction> = emptyMap(),
    val diagram: LocalDiagram? = null,
    val digest: String = ""
)

/**
 * Wires `:feature:region-manager` packs into `:core:maps:router` inside `:app`,
 * preserving one-way directionality, car-access flags, and turn restrictions.
 */
object IndiaRegionRouterBridge {
    fun toRouter(pack: LoadedRegionPack, allowStarterFixture: Boolean = false, digest: String = ""): LoadedIndiaRegion {
        if (pack.isStarterFixture && !allowStarterFixture) {
            throw SecurityException("Synthetic starter fixture cannot be bridged in production mode")
        }

        val directedEdges = ArrayList<GraphEdge>(pack.graph.edges.size * 2)
        for (edge in pack.graph.edges) {
            directedEdges.add(
                GraphEdge(
                    from = edge.from,
                    to = edge.to,
                    distanceM = edge.distanceM,
                    carAllowed = edge.carAllowed, instruction = edge.instruction
                )
            )
            if (!edge.isOneWay) {
                directedEdges.add(
                    GraphEdge(
                        from = edge.to,
                        to = edge.from,
                        distanceM = edge.distanceM,
                        carAllowed = edge.carAllowed, instruction = edge.reverseInstruction
                    )
                )
            }
        }

        val router = LocalCarRouter(
            nodes = pack.graph.nodes,
            edges = directedEdges,
            bannedTurns = pack.graph.bannedTurns
        )
        val vp = pack.viewport
        val origin = EnuOrigin(vp.centerLat, vp.centerLon, 0.0)
        val roads = directedEdges.filter { it.carAllowed }.map { it.from to it.to }.distinct()
        val places = pack.graph.junctions
        val diagram = if (places.isEmpty()) null else LocalDiagram(places.mapValues { (_, place) ->
            val xy = localPosition(origin, place.lat, place.lon)
            GroundPoint(xy[0], xy[1])
        }, roads, pack.graph.attribution, places.mapValues { it.value.label })
        return LoadedIndiaRegion(
            places = places, diagram = diagram, digest = digest,
            viewport = pack.viewport,
            router = router,
            isStarterFixture = pack.isStarterFixture,
            nodeCount = pack.graph.nodes.size,
            directedEdgeCount = directedEdges.count { it.carAllowed },
            bannedTurnCount = pack.graph.bannedTurns.size,
            hasOfflineTiles = pack.viewport.mbtilesPath != null
        )
    }
}

internal fun LocalDiagram.roadCandidates(pose: PublishedPose): List<RoadSegmentCandidate> {
    val diagram = this
    val position = requireNotNull(pose.positionEnu)
    val velocity = pose.velocityEnu
    val course = velocity?.takeIf { hypot(it[0],it[1]) >= 1.5 }?.let { kotlin.math.atan2(it[0],it[1]) }
    val radius = pose.horizontalBoundM ?: return emptyList()
    val center = GroundPoint(position[0], position[1])
    if (!center.valid || !radius.isFinite() || radius < 0.0) return emptyList()
    val window = diagram.nearby(center, maxOf(radius, 1.0))
    val junctions = window.junctions.map { node ->
        val xy = diagram.nodes.getValue(node)
        RoadSegmentCandidate(node, hypot(xy.east - position[0], xy.north - position[1]))
    }
    val near = junctions.filter { it.distanceM <= radius }.mapTo(mutableSetOf()) { it.segmentId }
    return junctions + window.roads.mapNotNull { (from,to) ->
        if (from in near || to in near) return@mapNotNull null
        val a = diagram.nodes.getValue(from)
        val b = diagram.nodes.getValue(to)
        com.aeronavis.core.navigation.matching.projectRoad(from,to,a.east,a.north,b.east,b.north,
            position[0],position[1],course)
    }
}

internal data class IndiaPreview(val route: RouteResult, val plan: LivePlan)

/** Pin the verified graph in memory. The preview start never supplies a position fix. */
internal fun LoadedIndiaRegion.preview(start: String, end: String): IndiaPreview? {
    val network = diagram ?: return null
    if (isStarterFixture || !hasOfflineTiles || digest.isBlank() || start == end ||
        start !in places || end !in places) return null
    val pack = PackId(viewport.regionId, viewport.installedVersion, digest)
    val request = RouteRequest("preview", 1, pack.version, start, end)
    val route = router.submitRequest(request)
    if (!router.accepts(request, route)) return null
    val origin = EnuOrigin(viewport.centerLat, viewport.centerLon, 0.0)
    return IndiaPreview(route, LivePlan(pack, request.requestId, end, origin, network,
        network::roadCandidates, router::accepts, { ticket ->
            Reply(pack, router.submitRequest(ticket.request))
        }, healthy = { end in network.nodes && network.roads.isNotEmpty() }, release = {}))
}
