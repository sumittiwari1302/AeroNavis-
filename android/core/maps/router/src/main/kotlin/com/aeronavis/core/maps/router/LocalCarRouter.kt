package com.aeronavis.core.maps.router

import java.util.PriorityQueue
import java.util.concurrent.ConcurrentHashMap

/**
 * Offline car router respecting one-way edges, turn restrictions, and
 * atomic request-ID cancellation so obsolete routes never reach the active trip.
 */
class LocalCarRouter(
    nodes: Set<String>,
    edges: List<GraphEdge>,
    bannedTurns: Set<Pair<String, String>> = emptySet() // banned (prev->curr, curr->next) via "prev->curr->next" or edge pair
) {
    private val nodes = nodes.toSet()
    private val bannedTurns = bannedTurns.toSet()
    private val adj = edges.onEach {
        require(it.from in nodes && it.to in nodes && it.distanceM.isFinite() && it.distanceM >= 0)
    }.filter { it.carAllowed }.groupBy { it.from }

    private fun forbidden(previous: String, via: String, next: String) =
        ("$previous->$via" to "$via->$next") in bannedTurns

    private fun validApproach(request: RouteRequest): Boolean {
        val from = request.incomingFrom ?: return true
        return adj[from].orEmpty().any { it.to == request.startNode }
    }

    private fun GraphEdge.toManeuver() =
        Maneuver(instruction ?: "Proceed from $from to $to", distanceM, from, to)

    /** Check the worker reply against this graph, including parallel edge costs. */
    fun accepts(request: RouteRequest, result: RouteResult): Boolean {
        val path = result.geometryNodes
        if (result.status != RouteStatus.SUCCESS || result.tripId != request.tripId ||
            result.regionVersion != request.regionVersion || result.requestId != request.requestId ||
            path.firstOrNull() != request.startNode || path.lastOrNull() != request.endNode ||
            (request.firstHop != null && path.getOrNull(1) != request.firstHop) ||
            request.startNode !in nodes || !validApproach(request) || path.size != result.maneuvers.size + 1 ||
            !result.totalDistanceM.isFinite()) return false

        var distance = 0.0
        for ((i, step) in result.maneuvers.withIndex()) {
            if (step.fromNode != path[i] || step.toNode != path[i + 1]) return false
            val incoming = if (i == 0) request.incomingFrom else path[i - 1]
            if (incoming != null && forbidden(incoming, path[i], path[i + 1])) return false
            // Guidance and speech must use the same instruction as the pinned graph.
            if (adj[path[i]].orEmpty().none { it.to == step.toNode && it.toManeuver() == step }) return false
            distance += step.distanceM
        }
        // The local router accumulates these same doubles in traversal order.
        return distance == result.totalDistanceM
    }

    private val latestRequestByTrip = ConcurrentHashMap<String, Long>()

    fun submitRequest(request: RouteRequest): RouteResult {
        latestRequestByTrip.merge(request.tripId, request.requestId) { old, new -> maxOf(old, new) }
        if (latestRequestByTrip[request.tripId] != request.requestId) {
            return RouteResult(request.tripId, request.requestId, request.regionVersion, RouteStatus.SUPERSEDED_CANCELLED)
        }

        if (request.startNode !in nodes || request.endNode !in nodes) {
            return RouteResult(request.tripId, request.requestId, request.regionVersion, RouteStatus.OUTSIDE_COVERAGE)
        }

        if (!validApproach(request)) {
            return RouteResult(request.tripId, request.requestId, request.regionVersion, RouteStatus.DISCONNECTED)
        }

        // Turn legality depends on the incoming directed edge, not just the junction.
        data class Arrival(val node: String, val via: GraphEdge?)
        val start = Arrival(request.startNode, null)
        val dist = hashMapOf(start to 0.0)
        val prev = HashMap<Arrival, Arrival>()
        val pq = PriorityQueue<Pair<Arrival, Double>>(compareBy { it.second })
        pq.add(start to 0.0)
        var end: Arrival? = null
        while (pq.isNotEmpty()) {
            if (latestRequestByTrip[request.tripId] != request.requestId)
                return RouteResult(request.tripId, request.requestId, request.regionVersion, RouteStatus.SUPERSEDED_CANCELLED)
            val (u, d) = pq.remove()
            if (d != dist[u]) continue
            if (u.node == request.endNode && (u != start || request.firstHop == null)) {
                end = u
                break
            }
            for (edge in adj[u.node].orEmpty()) {
                if (u == start && request.firstHop != null && edge.to != request.firstHop) continue
                val incoming = u.via?.from ?: request.incomingFrom
                if (incoming != null && forbidden(incoming, u.node, edge.to)) continue
                val next = Arrival(edge.to, edge)
                val cost = d + edge.distanceM
                if (cost < (dist[next] ?: Double.POSITIVE_INFINITY)) {
                    dist[next] = cost
                    prev[next] = u
                    pq.add(next to cost)
                }
            }
        }
        val goal = end ?: return RouteResult(request.tripId, request.requestId, request.regionVersion, RouteStatus.DISCONNECTED)
        val arrivals = generateSequence(goal) { prev[it] }.toList().asReversed()
        val path = arrivals.map { it.node }
        val maneuvers = arrivals.mapNotNull { it.via?.toManeuver() }
        return RouteResult(
            tripId = request.tripId,
            requestId = request.requestId,
            regionVersion = request.regionVersion,
            status = RouteStatus.SUCCESS,
            maneuvers = maneuvers,
            totalDistanceM = dist.getValue(goal),
            geometryNodes = path
        )
    }
}
