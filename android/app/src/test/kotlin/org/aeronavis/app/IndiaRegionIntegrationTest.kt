package org.aeronavis.app

import com.aeronavis.core.maps.router.RouteRequest
import com.aeronavis.core.maps.router.RouteStatus
import org.aeronavis.regions.AllIndiaCatalog
import org.aeronavis.regions.IndiaPackService
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class IndiaRegionIntegrationTest {

    @get:Rule
    val tempFolder = TemporaryFolder()

    @Test
    fun appLoadsAllIndiaCatalogAndRoutesInStarterRegion() {
        val bengaluru = AllIndiaCatalog.findById("in-ka-bengaluru-v1")
        assertNotNull(bengaluru)

        val filesDir = tempFolder.newFolder("app-files").toPath()
        val pack = IndiaPackService.installStarterSmokeFixture(bengaluru!!, filesDir)
        val loaded = IndiaRegionRouterBridge.toRouter(pack)
        val result = loaded.router.submitRequest(
            RouteRequest("blr-smoke", 1L, loaded.viewport.installedVersion, "start", "end")
        )
        assertEquals(RouteStatus.SUCCESS, result.status)
        assertEquals(listOf("start", "mid", "end"), result.pathNodes)
    }
}
