package org.aeronavis.app

import com.aeronavis.core.maps.router.GraphEdge
import com.aeronavis.core.maps.router.LocalCarRouter
import org.aeronavis.regions.LoadedRegionPack
import org.aeronavis.regions.MapLibreRegionViewport

data class LoadedIndiaRegion(
    val viewport: MapLibreRegionViewport,
    val router: LocalCarRouter,
    val isStarterFixture: Boolean
)

/**
 * Wires `:feature:region-manager` packs into `:core:maps:router` inside `:app`.
 */
object IndiaRegionRouterBridge {
    fun toRouter(pack: LoadedRegionPack): LoadedIndiaRegion {
        val router = LocalCarRouter(
            nodes = pack.graph.nodes,
            edges = pack.graph.edges.map { edge ->
                GraphEdge(
                    from = edge.from,
                    to = edge.to,
                    distanceM = edge.distanceM,
                    isOneWay = edge.isOneWay
                )
            }
        )
        return LoadedIndiaRegion(
            viewport = pack.viewport,
            router = router,
            isStarterFixture = pack.isStarterFixture
        )
    }
}
