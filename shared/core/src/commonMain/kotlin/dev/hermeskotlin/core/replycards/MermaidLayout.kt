package dev.hermeskotlin.core.replycards

import kotlin.math.abs
import kotlin.math.max

/**
 * Where a flowchart's boxes and lines go, in the caller's units: nodes in layers (each node one layer past the
 * furthest node leading to it; a loop's way back doesn't count), ordered in their layer by where their neighbours sit,
 * layers stacked the diagram's way. Everything is iterative and bounded by [MermaidParser.MAX_NODES] and
 * [MermaidParser.MAX_EDGES].
 */
object MermaidLayout {
    data class Box(val node: MermaidDiagram.Node, val x: Float, val y: Float, val width: Float, val height: Float) {
        val cx get() = x + width / 2
        val cy get() = y + height / 2
    }

    data class Line(val edge: MermaidDiagram.Edge, val x1: Float, val y1: Float, val x2: Float, val y2: Float, val back: Boolean)

    data class Placed(val boxes: List<Box>, val lines: List<Line>, val width: Float, val height: Float)

    /** Lays out [flow]; [size] gives each node's box size (its label measured, padding and shape included). */
    fun flow(flow: MermaidDiagram.Flow, size: (MermaidDiagram.Node) -> Pair<Float, Float>, gap: Float = 28f, layerGap: Float = 44f): Placed {
        val nodes = flow.nodes
        val index = HashMap<String, Int>(nodes.size * 2)
        nodes.forEachIndexed { i, n -> index[n.id] = i }
        val n = nodes.size
        val outs = Array(n) { ArrayList<Int>() }
        val ins = Array(n) { ArrayList<Int>() }
        val pairs = flow.edges.mapNotNull { e -> val a = index[e.from]; val b = index[e.to]; if (a == null || b == null) null else a to b }
        pairs.forEach { (a, b) -> if (a != b) { outs[a] += b; ins[b] += a } }

        // A topological order (Kahn), breaking each loop at the earliest-written node still waiting.
        val order = IntArray(n)
        val position = IntArray(n) { -1 }
        val waiting = IntArray(n) { ins[it].size }
        val queue = ArrayDeque<Int>()
        for (i in 0 until n) if (waiting[i] == 0) queue.addLast(i)
        var placed = 0
        while (placed < n) {
            if (queue.isEmpty()) {
                val next = (0 until n).first { position[it] < 0 }
                waiting[next] = 0
                queue.addLast(next)
            }
            val v = queue.removeFirst()
            if (position[v] >= 0) continue
            position[v] = placed
            order[placed++] = v
            for (w in outs[v]) if (position[w] < 0 && --waiting[w] == 0) queue.addLast(w)
        }
        // Layers: longest path over the edges that go forward in that order.
        val layer = IntArray(n)
        for (k in 0 until n) {
            val v = order[k]
            for (w in outs[v]) if (position[w] > position[v]) layer[w] = max(layer[w], layer[v] + 1)
        }
        val layerCount = (layer.maxOrNull() ?: 0) + 1
        val rows = Array(layerCount) { ArrayList<Int>() }
        for (k in 0 until n) rows[layer[order[k]]] += order[k]
        // Order within a layer by the mean position of the layer above's neighbours, two sweeps.
        val slot = DoubleArray(n)
        repeat(2) {
            for (r in rows) r.forEachIndexed { i, v -> slot[v] = i.toDouble() }
            for (l in 1 until layerCount) {
                val row = rows[l]
                val keys = HashMap<Int, Double>()
                row.forEach { v ->
                    val above = ins[v].filter { layer[it] < l }
                    keys[v] = if (above.isEmpty()) slot[v] else above.sumOf { slot[it] } / above.size
                }
                row.sortBy { keys[it] }
                row.forEachIndexed { i, v -> slot[v] = i.toDouble() }
            }
        }

        val sizes = Array(n) { size(nodes[it]) }
        val vertical = flow.direction == MermaidDiagram.Direction.Down || flow.direction == MermaidDiagram.Direction.Up
        // Along: the layer's thickness; across: its length.
        val thickness = FloatArray(layerCount)
        val length = FloatArray(layerCount)
        for (l in 0 until layerCount) {
            for (v in rows[l]) {
                val (w, h) = sizes[v]
                thickness[l] = max(thickness[l], if (vertical) h else w)
                length[l] += if (vertical) w else h
            }
            length[l] += gap * (rows[l].size - 1).coerceAtLeast(0)
        }
        val across = length.maxOrNull() ?: 0f
        val boxes = arrayOfNulls<Box>(n)
        var along = 0f
        for (l in 0 until layerCount) {
            var at = (across - length[l]) / 2
            for (v in rows[l]) {
                val (w, h) = sizes[v]
                val box = if (vertical) Box(nodes[v], at, along + (thickness[l] - h) / 2, w, h)
                else Box(nodes[v], along + (thickness[l] - w) / 2, at, w, h)
                boxes[v] = box
                at += (if (vertical) w else h) + gap
            }
            along += thickness[l] + layerGap
        }
        val total = (along - layerGap).coerceAtLeast(0f)
        var width = if (vertical) across else total
        var height = if (vertical) total else across
        // Up and Left are Down and Right mirrored.
        val flipped = boxes.map { b ->
            b!!
            when (flow.direction) {
                MermaidDiagram.Direction.Up -> b.copy(y = height - b.y - b.height)
                MermaidDiagram.Direction.Left -> b.copy(x = width - b.x - b.width)
                else -> b
            }
        }
        val lines = flow.edges.mapNotNull { e ->
            val a = index[e.from] ?: return@mapNotNull null
            val b = index[e.to] ?: return@mapNotNull null
            val from = flipped[a]
            val to = flipped[b]
            if (a == b) {
                // A node pointing at itself: a short loop out of its side.
                Line(e, from.x + from.width, from.cy - 6, from.x + from.width, from.cy + 6, back = true)
            } else {
                val (x1, y1) = edgePoint(from, to.cx, to.cy)
                val (x2, y2) = edgePoint(to, from.cx, from.cy)
                Line(e, x1, y1, x2, y2, back = position[b] < position[a])
            }
        }
        width = max(width, 1f)
        height = max(height, 1f)
        return Placed(flipped, lines, width, height)
    }

    /** Where the line from [box]'s centre towards (tx, ty) leaves the box. */
    fun edgePoint(box: Box, tx: Float, ty: Float): Pair<Float, Float> {
        val dx = tx - box.cx
        val dy = ty - box.cy
        if (dx == 0f && dy == 0f) return box.cx to box.cy
        val hw = box.width / 2
        val hh = box.height / 2
        val scale = if (abs(dx) * hh > abs(dy) * hw) hw / abs(dx) else hh / abs(dy)
        return (box.cx + dx * scale) to (box.cy + dy * scale)
    }
}
