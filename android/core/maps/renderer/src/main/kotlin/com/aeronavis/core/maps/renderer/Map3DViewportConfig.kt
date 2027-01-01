package com.aeronavis.core.maps.renderer

/**
 * 3D MapLibre camera tilt, bearing, and fill-extrusion building configuration.
 * Preserves offline-first rendering using local `.mbtiles` vector/terrain sources.
 */
data class Map3DViewportConfig(
    val pitchDegrees: Double = 45.0,
    val enable3DBuildings: Boolean = true,
    val enableTerrain: Boolean = true,
    val buildingExtrusionOpacity: Float = 0.85f,
    val minBuildingZoom: Float = 14.0f,
) {
    init {
        require(pitchDegrees in 0.0..60.0) { "Pitch must be in [0.0, 60.0]" }
        require(buildingExtrusionOpacity in 0f..1f) { "Opacity must be in [0, 1]" }
    }
}
