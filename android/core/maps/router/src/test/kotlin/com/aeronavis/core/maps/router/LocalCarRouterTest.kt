package com.aeronavis.core.maps.router

import org.junit.Assert.assertEquals
import org.junit.Test

class LocalCarRouterTest {

    private val router = LocalCarRouter(
        nodes = setOf("A", "B", "C", "D", "ISOLATED"),
        edges = listOf(
            GraphEdge("A", "B", 100.0),
            GraphEdge("B", "C", 100.0), // banned after A->B
            GraphEdge("B", "D", 150.0),
            GraphEdge("D", "C", 150.0)
        ),
        bannedTurns = setOf("A->B" to "B->C")
    )

    @Test
    fun `prohibited turn restriction is never returned`() {
        val res = router.submitRequest(RouteRequest("trip-1", 1L, "v1", "A", "C"))
        assertEquals(RouteStatus.SUCCESS, res.status)
        assertEquals(listOf("A", "B", "D", "C"), res.geometryNodes)
        assertEquals(400.0, res.totalDistanceM, 1e-6)
    }

    @Test
    fun `superseded request is cancelled and only latest succeeds`() {
        val latest = router.submitRequest(RouteRequest("trip-2", 2L, "v1", "A", "D"))
        val stale = router.submitRequest(RouteRequest("trip-2", 1L, "v1", "A", "C"))
        assertEquals(RouteStatus.SUCCESS, latest.status)
        assertEquals(RouteStatus.SUPERSEDED_CANCELLED, stale.status)
    }

    @Test
    fun `disconnected destination returns DISCONNECTED without invented segment`() {
        val res = router.submitRequest(RouteRequest("trip-3", 1L, "v1", "A", "ISOLATED"))
        assertEquals(RouteStatus.DISCONNECTED, res.status)
        assertEquals(emptyList<Maneuver>(), res.maneuvers)
    }

    @Test fun legalAlternativeKeepsChosenParallelEdge() {
        val router = LocalCarRouter(setOf("a","b","c","d"), listOf(
            GraphEdge("a","b",1.0), GraphEdge("b","d",1.0), GraphEdge("a","c",10.0),
            GraphEdge("a","c",1.0), GraphEdge("c","b",1.0), GraphEdge("a","d",0.1,false)
        ), setOf("a->b" to "b->d"))
        val result = router.submitRequest(RouteRequest("test",1,"v","a","d"))
        assertEquals(listOf("a","c","b","d"),result.geometryNodes)
        assertEquals(3.0,result.maneuvers.sumOf { it.distanceM },0.0)
    }

    @Test fun workerRouteMustRespectGraphAndRestrictions() {
        val request = RouteRequest("trip", 1, "v", "A", "C")
        val legal = router.submitRequest(request)
        assertEquals(true, router.accepts(request, legal))
        assertEquals(false, router.accepts(request, legal.copy(totalDistanceM = 123.0)))
        val banned = legal.copy(
            geometryNodes = listOf("A", "B", "C"),
            maneuvers = listOf(legal.maneuvers.first(), Maneuver("Go", 100.0, "B", "C")),
            totalDistanceM = 200.0
        )
        assertEquals(false, router.accepts(request, banned))
        val missing = legal.copy(geometryNodes = listOf("A", "C"),
            maneuvers = listOf(Maneuver("Go", 100.0, "A", "C")), totalDistanceM = 100.0)
        assertEquals(false, router.accepts(request, missing))
    }

    @Test fun junctionApproachConstrainsFirstEdgeAndWorkerReply() {
        val start = RouteRequest("junction", 1, "v", "B", "C")
        val shortcut = router.submitRequest(start)
        assertEquals(listOf("B", "C"), shortcut.geometryNodes)
        val viaA = start.copy(incomingFrom = "A")
        val legal = router.submitRequest(viaA)
        assertEquals(listOf("B", "D", "C"), legal.geometryNodes)
        assertEquals(300.0, legal.totalDistanceM, 0.0)
        assertEquals(true, router.accepts(viaA, legal))
        assertEquals(false, router.accepts(viaA, shortcut))
        assertEquals(RouteStatus.DISCONNECTED, router.submitRequest(viaA.copy(firstHop = "C")).status)
        val reverseOneWay = start.copy(incomingFrom = "C")
        assertEquals(RouteStatus.DISCONNECTED, router.submitRequest(reverseOneWay).status)
        assertEquals(false, router.accepts(reverseOneWay, shortcut))
    }

    @Test fun midEdgeOriginPreservesDirectionAndFirstTurnRestriction() {
        val graph = LocalCarRouter(setOf("A", "B", "C", "D"), listOf(
            GraphEdge("A", "C", 1.0), GraphEdge("A", "B", 10.0),
            GraphEdge("B", "C", 1.0), GraphEdge("B", "D", 3.0),
            GraphEdge("D", "C", 4.0), GraphEdge("C", "A", 2.0)
        ), setOf("A->B" to "B->C"))
        val request = RouteRequest("drive", 1, "v", "A", "C", firstHop = "B")
        val shortcut = graph.submitRequest(request.copy(firstHop = null))
        assertEquals(false, graph.accepts(request, shortcut))
        val legal = graph.submitRequest(request)
        assertEquals(listOf("A", "B", "D", "C"), legal.geometryNodes)
        assertEquals(true, graph.accepts(request, legal))
        assertEquals(RouteStatus.DISCONNECTED, graph.submitRequest(request.copy(firstHop = "D")).status)
        assertEquals(listOf("A", "B", "D", "C", "A"),
            graph.submitRequest(request.copy(endNode = "A")).geometryNodes)
    }
}
