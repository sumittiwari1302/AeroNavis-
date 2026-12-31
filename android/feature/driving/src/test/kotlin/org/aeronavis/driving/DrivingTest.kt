package org.aeronavis.driving

import androidx.compose.material3.MaterialTheme
import androidx.compose.ui.ImageComposeScene
import androidx.compose.ui.unit.Density
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.pointer.PointerEventType
import org.junit.Assert.*
import org.junit.Test
import java.io.File
import javax.imageio.ImageIO

class DrivingTest {
    @Test fun spatialQueryPreservesCrossingEdgesAndExcludesDistantRoads() {
        val points = (0..1000).associate { it.toString() to GroundPoint(it * 10.0, 0.0) }
        val edges = points.keys.zipWithNext() + listOf("0" to "1000", "1000" to "0")
        val graph = LocalDiagram(points, edges, "Test")
        for (x in 0..10000 step 125) {
            val window = graph.nearby(GroundPoint(x.toDouble(), 5.0), 5.0)
            assertEquals(points.filterValues { it.east in (x-5.0)..(x+5.0) }.keys, window.junctions.toSet())
            val expected = edges.filter { (a,b) ->
                minOf(a.toInt(), b.toInt()) * 10 <= x + 5 && maxOf(a.toInt(), b.toInt()) * 10 >= x - 5
            }
            assertEquals(expected.toSet(), window.roads.toSet())
        }
    }

    private val second = 1_000_000_000L
    private val timeout = 3 * second
    private val fix = ReliableFix(GroundPoint(60.0, 120.0), second, 0f)
    private val diagram = LocalDiagram(mapOf(
        "a" to GroundPoint(60.0, 0.0), "b" to GroundPoint(60.0, 240.0),
        "c" to GroundPoint(210.0, 240.0), "d" to GroundPoint(210.0, 360.0),
        "e" to GroundPoint(0.0, 240.0), "f" to GroundPoint(300.0, 240.0),
        "g" to GroundPoint(60.0, 360.0), "h" to GroundPoint(210.0, 0.0),
        "i" to GroundPoint(300.0, 80.0), "j" to GroundPoint(0.0, 80.0),
        "k" to GroundPoint(300.0, 160.0), "l" to GroundPoint(0.0, 160.0)),
        listOf("a" to "g", "d" to "h", "e" to "f", "i" to "j", "k" to "l", "b" to "d"),
        "AeroNavis · Synthetic route · MIT", mapOf("b" to "West gate", "d" to "East gate"))
    private val good = DriveFrame(Condition.GOOD, diagram, listOf("a","b","c","d"), fix,
        "Turn right", 120.0, BoundedEstimate(GroundPoint(60.0, 200.0), 64.0, 15*second))
    private fun show(condition: Condition, age: Long = 1) =
        good.copy(condition = condition).present(fix.atNs + age*second, timeout)

    @Test fun onlyFreshReliableGuidanceOffersAnExactCue() {
        for (condition in Condition.entries) {
            val view = show(condition)
            assertEquals(condition, view.condition)
            assertEquals(condition == Condition.GOOD, view.distance != null)
            assertEquals(condition == Condition.GOOD, view.bearing != null)
            assertEquals(condition == Condition.GOOD, view.title == good.instruction)
            assertEquals(condition == Condition.ESTIMATED, view.radiusM != null)
            assertEquals(diagram.credits, view.map.credits)
        }
        assertEquals("120 m", show(Condition.GOOD).distance)
        assertEquals(Marker.LAST, show(Condition.GOOD, 3).marker)
        assertEquals(Marker.NONE, good.copy(lastFix = null).present(second, timeout).marker)
        assertEquals(Marker.LAST, good.copy(route = listOf("a","missing","d")).present(second, timeout).marker)
    }

    @Test fun uncertainPositionRequiresAnApprovedBound() {
        val estimated = show(Condition.ESTIMATED, 7)
        assertEquals(64.0, estimated.radiusM)
        assertEquals("Radius 64 m · Last fix 7s ago", estimated.detail)
        assertEquals(good.estimate!!.point, estimated.point)
        for (radius in listOf(Double.NaN, Double.POSITIVE_INFINITY, 0.0, -2.0)) {
            val invalid = good.copy(condition = Condition.ESTIMATED, estimate = good.estimate.copy(radiusM = radius))
            assertEquals(Marker.LAST, invalid.present(second, timeout).marker)
        }
        val expired = show(Condition.ESTIMATED, 14)
        assertEquals(Condition.LOST, expired.condition)
        assertEquals(fix.point, expired.point)
        assertNull(expired.distance)
        val fork = show(Condition.FORK, 8)
        assertEquals(Marker.LAST, fork.marker)
        assertEquals(fix.point, fork.point)
        assertNull(fork.bearing)
        assertFalse(fork.announcement.contains("Turn"))
    }

    @Test fun stableLiveRegionChangesOnlyForMeaningfulTransitions() {
        val sequence = listOf(show(Condition.GOOD), good.copy(distanceM = 100.0).present(2*second, timeout),
            show(Condition.WEAK), show(Condition.ESTIMATED, 4), show(Condition.ESTIMATED, 5),
            show(Condition.FORK, 6), show(Condition.FORK, 7), show(Condition.GOOD))
        val changes = sequence.map { it.announcement }.filterIndexed { i, text ->
            i == 0 || text != sequence[i-1].announcement
        }
        assertEquals(listOf("GPS reliable. Turn right", "Weak GPS. Waiting for GPS",
            "Position estimated. Exact turns unavailable.", "Guidance paused. Road unclear", "GPS reliable. Turn right"), changes)
    }

    @OptIn(androidx.compose.ui.ExperimentalComposeUiApi::class)
    @Test fun renderLargeTextJourney() {
        val dir = File("build/evidence").apply { mkdirs() }
        for ((name, view) in mapOf("good" to show(Condition.GOOD), "weak" to show(Condition.WEAK),
            "estimated" to show(Condition.ESTIMATED, 7), "paused" to show(Condition.FORK, 9),
            "recovery" to show(Condition.GOOD, 0))) {
            for ((w,h) in listOf(412 to 864, 864 to 412)) {
                var stops = 0
                val scene = ImageComposeScene(w, h, Density(1f, 1.6f)) {
                    MaterialTheme { DrivingScreen(view) { stops++ } }
                }
                try {
                    val orientation = if (h > w) "portrait" else "landscape"
                    val file = dir.resolve("$name-$orientation.png")
                    scene.render().use { image ->
                        image.encodeToData()!!.use { file.writeBytes(it.bytes) }
                    }
                    val pixels = ImageIO.read(file).getRGB(0, 0, w, h, null, 0, w)
                    fun painted(rgb: Int) = pixels.count { it and 0xffffff == rgb } > 25
                    // Check the rendered countdown and live marker palette as well as the model.
                    assertEquals(view.marker == Marker.LIVE, painted(0x93C5FD))
                    // Sample the map separately from the amber weak-GPS status.
                    val mapPixels = if (h > w) pixels.sliceArray(w*h/4 until w*h*3/4)
                        else pixels.filterIndexed { index, _ -> index % w > w/2 }.toIntArray()
                    assertEquals(view.marker == Marker.ESTIMATE, mapPixels.any { it and 0xffffff == 0x92400E })
                    if (view.marker == Marker.LAST) assertFalse(painted(0x1D4ED8))
                    // Exercise the actual button in the rendered layout, including the taller footer.
                    val x = if (h > w) 344f else 340f
                    val y = h - if (view.marker == Marker.ESTIMATE) 62f else 48f
                    scene.sendPointerEvent(PointerEventType.Press, Offset(x, y))
                    scene.sendPointerEvent(PointerEventType.Release, Offset(x, y))
                    assertEquals("$name $orientation Stop", 1, stops)
                } finally { scene.close() }
            }
        }
    }
}
