package org.aeronavis.driving

/** Conservative square query. Exact projection and confidence gating follow in navigation. */
data class RoadWindow(val junctions: List<String>, val roads: List<Pair<String, String>>)

/** A balanced bounding-box tree. A long road occupies one leaf even across many kilometres. */
internal class RoadIndex(nodes: Map<String, GroundPoint>, roads: List<Pair<String, String>>) {
    private class Box(val west: Double, val south: Double, val east: Double, val north: Double,
                      val node: String? = null, val road: Pair<String, String>? = null,
                      val children: List<Box> = emptyList())

    private fun build(items: MutableList<Box>): Box {
        val west = items.minOf { it.west }
        val east = items.maxOf { it.east }
        val south = items.minOf { it.south }
        val north = items.maxOf { it.north }
        val children = if (items.size <= 16) items.toList() else {
            if (east - west >= north - south) items.sortBy { it.west + it.east }
            else items.sortBy { it.south + it.north }
            val mid = items.size / 2
            listOf(build(items.subList(0, mid)), build(items.subList(mid, items.size)))
        }
        return Box(west, south, east, north, children = children)
    }

    private val root: Box?
    init {
        val boxes = ArrayList<Box>(nodes.size + roads.size)
        for ((id, p) in nodes) if (p.valid) boxes.add(Box(p.east, p.north, p.east, p.north, node = id))
        for (edge in roads) {
            val a = nodes[edge.first] ?: continue
            val b = nodes[edge.second] ?: continue
            if (a.valid && b.valid) boxes.add(Box(minOf(a.east, b.east), minOf(a.north, b.north),
                maxOf(a.east, b.east), maxOf(a.north, b.north), road = edge))
        }
        root = if (boxes.isEmpty()) null else build(boxes)
    }

    fun query(center: GroundPoint, radius: Double): RoadWindow {
        require(center.valid && radius.isFinite() && radius >= 0.0)
        val nodes = mutableListOf<String>()
        val roads = mutableListOf<Pair<String, String>>()
        fun visit(box: Box) {
            if (box.east < center.east - radius || box.west > center.east + radius ||
                box.north < center.north - radius || box.south > center.north + radius) return
            box.node?.let(nodes::add)
            box.road?.let(roads::add)
            box.children.forEach { visit(it) }
        }
        root?.let { visit(it) }
        return RoadWindow(nodes, roads)
    }
}
