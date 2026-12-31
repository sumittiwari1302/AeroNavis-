package com.aeronavis.core.maps.router

enum class RouteStatus {
    SUCCESS,
    OUTSIDE_COVERAGE,
    DISCONNECTED,
    SUPERSEDED_CANCELLED
}

data class GraphEdge(
    val from: String,
    val to: String,
    val distanceM: Double,
    val carAllowed: Boolean = true,
    val instruction: String? = null
)

data class RouteRequest(
    val tripId: String,
    val requestId: Long,
    val regionVersion: String,
    val startNode: String,
    val endNode: String,
    // A confirmed mid-edge origin must traverse this directed edge first.
    val firstHop: String? = null,
    // At a junction, the observed incoming edge constrains the first turn.
    val incomingFrom: String? = null
)

data class Maneuver(
    val instruction: String,
    val distanceM: Double,
    val fromNode: String,
    val toNode: String
)

data class RouteResult(
    val tripId: String,
    val requestId: Long,
    val regionVersion: String,
    val status: RouteStatus,
    val maneuvers: List<Maneuver> = emptyList(),
    val totalDistanceM: Double = 0.0,
    val geometryNodes: List<String> = emptyList()
)
