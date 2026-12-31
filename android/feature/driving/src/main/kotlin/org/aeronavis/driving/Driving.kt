package org.aeronavis.driving

import kotlin.math.ceil

/** Coordinates share the pinned pack's local east/north frame in metres. */
data class GroundPoint(val east: Double, val north: Double) {
    val valid get() = east.isFinite() && north.isFinite()
}

data class LocalDiagram(
    val nodes: Map<String, GroundPoint>,
    val roads: List<Pair<String, String>>,
    val credits: String,
    val labels: Map<String, String> = emptyMap()
) {
    // Construct on the region-loading worker, once per pinned graph.
    private val index = RoadIndex(nodes, roads)

    fun nearby(center: GroundPoint, radiusM: Double) = index.query(center, radiusM)
}

data class ReliableFix(val point: GroundPoint, val atNs: Long, val bearingDeg: Float? = null)

/** Only the owner of the approved estimation horizon can supply this. */
data class BoundedEstimate(val point: GroundPoint, val radiusM: Double, val untilNs: Long)

enum class Condition(val label: String, val message: String) {
    WAITING("Acquiring GPS", "Waiting for a fix"),
    ROUTING("Offline routing", "Finding a route"),
    GOOD("GPS reliable", "On route"),
    RECOVERING("Guidance paused", "Verifying GPS recovery"),
    WEAK("Weak GPS", "Waiting for GPS"),
    ESTIMATED("Estimated", "Position estimated"),
    FORK("Guidance paused", "Road unclear"),
    LOST("Guidance paused", "Position unavailable"),
    OFF_ROUTE("Guidance paused", "Checking route"),
    NO_ROUTE("Guidance paused", "No route available"),
    REGION("Guidance paused", "Map unavailable"),
    REROUTING("Rerouting", "Finding a new route"),
    CONFIRMING_ARRIVAL("Guidance paused", "Checking arrival"),
    ARRIVED("Arrived", "Destination reached"),
    STOPPED("Stopped", "Trip ended")
}

data class DriveFrame(
    val condition: Condition,
    val map: LocalDiagram,
    val route: List<String>,
    val lastFix: ReliableFix?,
    val instruction: String? = null,
    val distanceM: Double? = null,
    val estimate: BoundedEstimate? = null
)

enum class Marker { NONE, LAST, LIVE, ESTIMATE }

class DrivingView internal constructor(
    val condition: Condition,
    val title: String,
    val distance: String?,
    val detail: String,
    val marker: Marker,
    val point: GroundPoint?,
    val bearing: Float?,
    val radiusM: Double?,
    val map: LocalDiagram,
    val route: List<GroundPoint>
) {
    // Only this text belongs in the live region. Time, radius and distance change continuously.
    val announcement get() = when (condition) {
        Condition.ESTIMATED -> "Position estimated. Exact turns unavailable."
        Condition.ARRIVED, Condition.STOPPED -> title
        else -> "${condition.label}. $title"
    }
}

fun DriveFrame.present(nowNs: Long, timeoutNs: Long): DrivingView {
    val fix = lastFix?.takeIf { it.point.valid && it.atNs in 0..nowNs }
    val age = fix?.let { nowNs - it.atNs }
    val path = route.mapNotNull { map.nodes[it]?.takeIf(GroundPoint::valid) }
        .takeIf { it.size == route.size }.orEmpty()
    val bounded = estimate?.takeIf {
        it.point.valid && it.radiusM.isFinite() && it.radiusM > 0 && nowNs < it.untilNs
    }
    val status = when (condition) {
        Condition.GOOD -> if (age == null || age >= timeoutNs || instruction.isNullOrBlank() ||
            path.size < 2) Condition.LOST else condition
        Condition.ESTIMATED -> if (bounded == null || fix == null) Condition.LOST else condition
        Condition.CONFIRMING_ARRIVAL, Condition.WEAK -> if (age != null && age >= timeoutNs) Condition.LOST else condition
        else -> condition
    }
    val marker = when {
        status == Condition.STOPPED -> Marker.NONE
        status == Condition.ESTIMATED -> Marker.ESTIMATE
        fix == null -> Marker.NONE
        status == Condition.GOOD -> Marker.LIVE
        else -> Marker.LAST
    }
    val live = marker == Marker.LIVE
    val radius = bounded?.radiusM?.takeIf { marker == Marker.ESTIMATE }
    val ageText = if (age == null) "No reliable fix" else "Last fix ${age / 1_000_000_000}s ago"
    return DrivingView(status, if (live) requireNotNull(instruction) else status.message,
        distanceM?.takeIf { live && it.isFinite() && it > 0 }?.let { "${ceil(it).toLong()} m" },
        if (radius == null) ageText else "Radius ${ceil(radius).toLong()} m · $ageText",
        marker, when (marker) {
            Marker.NONE -> null
            Marker.ESTIMATE -> bounded?.point
            else -> fix?.point
        }, fix?.bearingDeg?.takeIf { live && it.isFinite() }, radius, map, path)
}
