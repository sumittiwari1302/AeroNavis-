package com.aeronavis.core.maps.renderer

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class Map3DViewportConfigTest {
    @Test
    fun defaultConfigEnables3DBuildingsAndTerrainWithSafePitch() {
        val config = Map3DViewportConfig()
        assertEquals(45.0, config.pitchDegrees, 1e-6)
        assertTrue(config.enable3DBuildings)
        assertTrue(config.enableTerrain)
    }

    @Test(expected = IllegalArgumentException::class)
    fun rejectsOutOfRangePitch() {
        Map3DViewportConfig(pitchDegrees = 75.0)
    }
}
