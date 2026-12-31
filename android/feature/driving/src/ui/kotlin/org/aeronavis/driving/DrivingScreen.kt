package org.aeronavis.driving

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.text.TextMeasurer
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.graphics.*
import androidx.compose.ui.graphics.drawscope.*
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlin.math.min

private val ink = Color(0xFF0F172A)
private val blue = Color(0xFF1D4ED8)
private val red = Color(0xFFB91C1C)
private val amber = Color(0xFF92400E)
private val green = Color(0xFF166534)
private val white = Color.White

@Composable
fun DrivingScreen(view: DrivingView, mapContent: (@Composable (Modifier) -> Unit)? = null, stop: () -> Unit) {
    val map: @Composable (Modifier) -> Unit = mapContent ?: { Diagram(view, it) }
    BoxWithConstraints(Modifier.fillMaxSize().background(white).safeDrawingPadding()) {
        if (maxWidth > maxHeight) {
            Row {
                Column(Modifier.weight(1f).fillMaxHeight()) {
                    Directions(view, Modifier.weight(1f))
                    Status(view, stop)
                }
                map(Modifier.weight(1.12f).fillMaxHeight())
            }
        } else {
            Column {
                Directions(view, Modifier.heightIn(max = this@BoxWithConstraints.maxHeight * 0.34f))
                map(Modifier.weight(1f))
                Status(view, stop)
            }
        }
    }
}

@Composable
private fun Directions(view: DrivingView, modifier: Modifier) {
    Column(modifier.fillMaxWidth().background(ink).verticalScroll(rememberScrollState())
        .padding(16.dp), verticalArrangement = Arrangement.Center) {
        view.distance?.let {
            Text(it, color = Color(0xFF93C5FD), fontWeight = FontWeight.Bold,
                style = TextStyle(fontSize = 32.sp, fontFeatureSettings = "tnum"))
        }
        Text(view.title, color = white, fontSize = 24.sp, lineHeight = 29.sp,
            fontWeight = FontWeight.Bold, modifier = Modifier.semantics { heading() })
    }
}

@Composable
private fun Status(view: DrivingView, stop: () -> Unit) {
    val color = when (view.condition) {
        Condition.GOOD, Condition.ARRIVED -> green
        Condition.RECOVERING, Condition.ESTIMATED, Condition.WEAK -> amber
        Condition.WAITING, Condition.ROUTING, Condition.REROUTING -> blue
        else -> red
    }
    Row(Modifier.fillMaxWidth().padding(16.dp), verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        Column(Modifier.weight(1f)) {
            Row(Modifier.clearAndSetSemantics {
                liveRegion = LiveRegionMode.Polite
                contentDescription = view.announcement
            }, verticalAlignment = Alignment.CenterVertically) {
                Canvas(Modifier.size(24.dp)) {
                    val w = 2.dp.toPx()
                    drawCircle(color, size.width / 2 - w, style = Stroke(w))
                    fun line(x: Float, y: Float, a: Float, b: Float) =
                        drawLine(color, Offset(x.dp.toPx(), y.dp.toPx()), Offset(a.dp.toPx(), b.dp.toPx()), w, StrokeCap.Round)
                    when (view.condition) {
                        Condition.GOOD, Condition.ARRIVED -> {
                            line(7f,12f,11f,16f)
                            line(11f,16f,17f,8f)
                        }
                        Condition.RECOVERING, Condition.ESTIMATED, Condition.WAITING, Condition.ROUTING, Condition.REROUTING -> {
                            line(12f,6f,12f,12f)
                            line(12f,12f,16f,14f)
                        }
                        else -> {
                            line(12f,7f,12f,13f)
                            line(12f,17f,12f,17f)
                        }
                    }
                }
                Spacer(Modifier.width(8.dp))
                Text(view.condition.label, color = color, fontSize = 16.sp, fontWeight = FontWeight.Bold)
            }
            Text(view.detail, color = ink, style = TextStyle(fontSize = 14.sp, fontFeatureSettings = "tnum"))
        }
        Button(stop, Modifier.defaultMinSize(minWidth = 88.dp, minHeight = 56.dp),
            shape = RoundedCornerShape(8.dp), contentPadding = PaddingValues(16.dp, 8.dp),
            colors = ButtonDefaults.buttonColors(containerColor = red, contentColor = white)) {
            Text("Stop", fontSize = 18.sp, fontWeight = FontWeight.Bold)
        }
    }
}

@Composable
fun Diagram(view: DrivingView, modifier: Modifier) {
    Column(modifier) {
        val description = when (view.marker) {
            Marker.LAST -> "Last reliable position"
            Marker.LIVE -> "Current position"
            Marker.ESTIMATE -> "Estimated area"
            Marker.NONE -> "Offline map"
        }
        Box(Modifier.weight(1f).fillMaxWidth().background(Color(0xFFE8EEF3))) {
            val focus = view.point ?: view.route.firstOrNull() ?: view.map.nodes.values.firstOrNull { it.valid }
            val span = maxOf(500.0, view.radiusM ?: 0.0)
            val measurer = rememberTextMeasurer()
            val window = androidx.compose.runtime.remember(view.map, focus, span) {
                focus?.let { view.map.nearby(it, span) }
            }
            Canvas(Modifier.fillMaxSize().semantics { contentDescription = description }) {
                if (focus != null && window != null) drawMap(view, focus, span, window, measurer)
            }
            if (view.marker == Marker.LAST) {
                Text("Last reliable point", color = ink, fontSize = 13.sp, fontWeight = FontWeight.Bold,
                    modifier = Modifier.align(Alignment.BottomStart).padding(8.dp)
                        .background(white, RoundedCornerShape(8.dp)).padding(8.dp, 4.dp))
            }
        }
        Text(view.map.credits, color = ink, fontSize = 12.sp, lineHeight = 15.sp,
            modifier = Modifier.fillMaxWidth().background(Color(0xFFF8FAFC)).padding(12.dp, 8.dp))
    }
}

private fun DrawScope.drawMap(view: DrivingView, focus: GroundPoint, span: Double,
                              window: RoadWindow, measurer: TextMeasurer) {
    val nodes = view.map.nodes
    val west = focus.east - span
    val east = focus.east + span
    val south = focus.north - span
    val north = focus.north + span
    val inset = 32.dp.toPx()
    val bottom = if (view.marker == Marker.LAST) 48.dp.toPx() else 0f
    val scale = min((size.width - 2*inset) / (east-west).coerceAtLeast(1.0),
        (size.height - 2*inset - bottom) / (north-south).coerceAtLeast(1.0))
    if (scale <= 0) return
    fun project(point: GroundPoint) = Offset(
        center.x + ((point.east - (east+west)/2) * scale).toFloat(),
        center.y - bottom/2 - ((point.north - (north+south)/2) * scale).toFloat())
    val grid = 32.dp.toPx()
    for (x in 0..(size.width/grid).toInt()) for (y in 0..(size.height/grid).toInt()) {
        drawCircle(Color(0xFFC3CFDC), 1.dp.toPx(), Offset(x*grid, y*grid))
    }
    val roads = window.roads.mapNotNull { (from, to) ->
        val a = nodes[from] ?: return@mapNotNull null
        val b = nodes[to] ?: return@mapNotNull null
        project(a) to project(b)
    }
    fun lines(edges: List<Pair<Offset, Offset>>, color: Color, width: Int) {
        for ((a,b) in edges) drawLine(color, a, b, width.dp.toPx(), StrokeCap.Round)
    }
    lines(roads, Color(0xFFBCCADA), 12)
    lines(roads, white, 9)
    val path = view.route.map(::project)
    lines(path.zipWithNext(), white, 14)
    lines(path.zipWithNext(), if (view.marker == Marker.LAST) Color(0xFF475569) else blue, 8)
    path.lastOrNull()?.let {
        drawCircle(ink, 12.dp.toPx(), it)
        drawCircle(white, 7.dp.toPx(), it)
        drawCircle(ink, 4.dp.toPx(), it)
    }
    // Bound layout work on dense graphs and keep labels off the position and destination.
    if (view.map.labels.isNotEmpty() && view.marker != Marker.ESTIMATE) {
        val pad = 3.dp.toPx()
        val occupied = listOfNotNull(view.point?.let(::project), path.lastOrNull())
            .map { Rect(it, 18.dp.toPx()) }.toMutableList()
        val style = TextStyle(color = ink, fontSize = 12.sp, fontWeight = FontWeight.Medium)
        for (id in window.junctions.take(24)) {
            if (occupied.size >= 8) break
            val label = view.map.labels[id] ?: continue
            val anchor = project(nodes.getValue(id))
            val layout = measurer.measure(label, style, maxLines = 1)
            val x = anchor.x + 6.dp.toPx()
            val y = anchor.y - layout.size.height - 6.dp.toPx()
            val box = Rect(x - pad, y - pad, x + layout.size.width + pad, y + layout.size.height + pad)
            if (box.top < 0 || box.left < 0 || box.bottom > size.height - bottom ||
                box.right > size.width || occupied.any { it.overlaps(box) }) continue
            occupied.add(box)
            drawRect(white.copy(alpha = 0.88f), box.topLeft, box.size)
            drawText(layout, topLeft = Offset(x, y))
        }
    }
    val p = project(view.point ?: return)
    when (view.marker) {
        Marker.ESTIMATE -> {
            val radius = ((view.radiusM ?: return) * scale).toFloat()
            drawCircle(Color(0xFFFFE1A6).copy(alpha = .84f), radius, p)
            val circle = Path().apply { addOval(androidx.compose.ui.geometry.Rect(p, radius)) }
            clipPath(circle) {
                val gap = 9.dp.toPx()
                var x = -2*radius
                while (x <= 2*radius) {
                    drawLine(amber, p + Offset(x-radius, radius), p + Offset(x+radius, -radius), 1.5.dp.toPx())
                    x += gap
                }
            }
            drawCircle(amber, radius, p, style = Stroke(3.dp.toPx()))
        }
        Marker.LAST -> {
            drawCircle(white, 14.dp.toPx(), p)
            drawCircle(ink, 11.dp.toPx(), p, style = Stroke(4.dp.toPx()))
        }
        Marker.LIVE -> {
            drawCircle(blue.copy(alpha = .16f), 28.dp.toPx(), p)
            drawCircle(white, 18.dp.toPx(), p)
            val bearing = view.bearing
            if (bearing == null) drawCircle(blue, 12.dp.toPx(), p)
            else rotate(bearing, p) {
                val d = 13.dp.toPx()
                drawPath(Path().apply {
                    moveTo(p.x, p.y-d)
                    lineTo(p.x+d*.8f, p.y+d*.8f)
                    lineTo(p.x, p.y+d*.45f)
                    lineTo(p.x-d*.8f, p.y+d*.8f)
                    close()
                }, blue)
            }
        }
        Marker.NONE -> Unit
    }
}
