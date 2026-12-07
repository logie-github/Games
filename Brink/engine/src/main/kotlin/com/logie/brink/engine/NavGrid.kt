package com.logie.brink.engine

import java.util.PriorityQueue
import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.max
import kotlin.math.min

/** The camera's walkable area rasterised to a coarse grid, with A* routing and path smoothing. */
class NavGrid(private val cam: Camera, val cell: Int = 6) {
    val cols = ceil(cam.width / cell.toFloat()).toInt()
    val rows = ceil(cam.height / cell.toFloat()).toInt()
    private val open = BooleanArray(cols * rows)
    private val openCells: IntArray

    init {
        for (r in 0 until rows) for (c in 0 until cols) open[r * cols + c] = cam.walkable(center(c, r))
        openCells = open.indices.filter { open[it] }.toIntArray()
    }

    private fun center(c: Int, r: Int) = Vec2((c + 0.5f) * cell, (r + 0.5f) * cell)
    private fun col(x: Float) = (x / cell).toInt()
    private fun row(y: Float) = (y / cell).toInt()
    fun isOpen(c: Int, r: Int) = c in 0 until cols && r in 0 until rows && open[r * cols + c]
    fun isOpen(p: Vec2) = p.x >= 0 && p.y >= 0 && isOpen(col(p.x), row(p.y))

    fun randomPoint(rnd: java.util.Random): Vec2 {
        val i = openCells[rnd.nextInt(openCells.size)]
        return center(i % cols, i / cols)
    }

    /** Closest walkable cell centre to [p] (p itself when already walkable). */
    fun snap(p: Vec2): Vec2 {
        if (isOpen(p)) return p
        var best = -1; var bestD = Float.MAX_VALUE
        for (i in openCells) {
            val d = center(i % cols, i / cols).dist(p)
            if (d < bestD) { bestD = d; best = i }
        }
        return center(best % cols, best / cols)
    }

    /** Straight segment stays on walkable cells. */
    fun clear(a: Vec2, b: Vec2): Boolean {
        val n = max(1, (a.dist(b) / (cell * 0.25f)).toInt())
        for (k in 0..n) if (!isOpen(a + (b - a) * (k / n.toFloat()))) return false
        return true
    }

    /** Waypoints from [from] to [to] (both snapped), excluding the start. Null when unreachable. */
    fun path(from: Vec2, to: Vec2): List<Vec2>? {
        val a = snap(from); val b = snap(to)
        val start = row(a.y) * cols + col(a.x); val goal = row(b.y) * cols + col(b.x)
        if (start == goal) return listOf(b)
        val g = FloatArray(open.size) { Float.MAX_VALUE }
        val prev = IntArray(open.size) { -1 }
        val gc = goal % cols; val gr = goal / cols
        fun h(i: Int): Float { val dx = abs(i % cols - gc); val dy = abs(i / cols - gr); return max(dx, dy) + 0.4142f * min(dx, dy) }
        val pq = PriorityQueue<Pair<Float, Int>>(compareBy { it.first })
        g[start] = 0f; pq.add(h(start) to start)
        while (pq.isNotEmpty()) {
            val (f, cur) = pq.poll()
            if (cur == goal) break
            if (f > g[cur] + h(cur) + 1e-3f) continue
            val c = cur % cols; val r = cur / cols
            for (dr in -1..1) for (dc in -1..1) {
                if (dr == 0 && dc == 0) continue
                val nc = c + dc; val nr = r + dr
                if (!isOpen(nc, nr)) continue
                if (dr != 0 && dc != 0 && (!isOpen(c + dc, r) || !isOpen(c, r + dr))) continue
                val ni = nr * cols + nc
                val ng = g[cur] + if (dr != 0 && dc != 0) 1.4142f else 1f
                if (ng < g[ni]) { g[ni] = ng; prev[ni] = cur; pq.add(ng + h(ni) to ni) }
            }
        }
        if (prev[goal] == -1) return null
        val cells = ArrayList<Vec2>()
        var i = goal
        while (i != start) { cells.add(center(i % cols, i / cols)); i = prev[i] }
        cells.add(a); cells.reverse(); cells[cells.size - 1] = b
        // String-pull: keep only the corners needed to stay on walkable ground.
        val out = ArrayList<Vec2>()
        var anchor = 0
        while (anchor < cells.size - 1) {
            var next = cells.size - 1
            while (next > anchor + 1 && !clear(cells[anchor], cells[next])) next--
            out.add(cells[next]); anchor = next
        }
        return out
    }
}
