package com.logie.brink

import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Typeface
import com.logie.brink.engine.OpeningKind
import com.logie.brink.engine.Plan
import com.logie.brink.engine.short
import java.util.WeakHashMap

/**
 * Draws a house plan in the style of a dungeon auto-map: warm lines for the walls, thicker outside, blue ticks for
 * windows, a short leaf on each door. The canvas must already map house metres to the screen; [unit] is how many
 * screen units one metre covers, so line widths come out the same size whatever the zoom.
 */
class PlanPainter {
    private class Lines(val outer: FloatArray, val inner: FloatArray, val windows: FloatArray, val leaves: FloatArray,
                        val entries: FloatArray, val garage: FloatArray)

    private val cache = WeakHashMap<Plan, Lines>()
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; strokeCap = Paint.Cap.ROUND }
    private val label = Paint(Paint.ANTI_ALIAS_FLAG).apply { typeface = Typeface.MONOSPACE; textAlign = Paint.Align.CENTER }

    private fun lines(p: Plan): Lines = cache.getOrPut(p) {
        fun arr(l: List<FloatArray>) = FloatArray(l.size * 4).also { out -> l.forEachIndexed { i, s -> s.copyInto(out, i * 4) } }
        fun seg(x0: Float, y0: Float, x1: Float, y1: Float) = floatArrayOf(x0, y0, x1, y1)
        val win = ArrayList<FloatArray>()
        for (o in p.openings.filter { it.kind == OpeningKind.WINDOW }) {
            // two thin lines either side of the wall, so a window reads as a gap in it
            val e = 0.12f
            if (o.horizontal) { win.add(seg(o.x0, o.y0 - e, o.x1, o.y1 - e)); win.add(seg(o.x0, o.y0 + e, o.x1, o.y1 + e)) }
            else { win.add(seg(o.x0 - e, o.y0, o.x1 - e, o.y1)); win.add(seg(o.x0 + e, o.y0, o.x1 + e, o.y1)) }
        }
        Lines(
            arr(p.walls.filter { it.exterior }.map { seg(it.x0, it.y0, it.x1, it.y1) }),
            arr(p.walls.filter { !it.exterior }.map { seg(it.x0, it.y0, it.x1, it.y1) }),
            arr(win),
            arr(p.openings.mapNotNull { p.leaf(it) }),
            arr(p.openings.filter { it.kind == OpeningKind.ENTRY }.map { seg(it.x0, it.y0, it.x1, it.y1) }),
            arr(p.openings.filter { it.kind == OpeningKind.GARAGE }.map { seg(it.x0, it.y0, it.x1, it.y1) }),
        )
    }

    /** [detail] adds windows and door leaves; [labels] names the rooms. */
    fun draw(c: Canvas, plan: Plan, unit: Float, detail: Boolean, labels: Boolean, alpha: Int = 255) {
        val l = lines(plan)
        fun stroke(color: Int, w: Float) { paint.color = (color and 0x00FFFFFF) or (alpha shl 24); paint.strokeWidth = w / unit }
        if (detail) { stroke(OUTER_GLOW, 9f); c.drawLines(l.outer, paint) }
        stroke(INNER, if (detail) 2.2f else 1.5f); c.drawLines(l.inner, paint)
        stroke(OUTER, if (detail) 4.5f else 3f); c.drawLines(l.outer, paint)
        if (detail) {
            stroke(WINDOW, 1.8f); c.drawLines(l.windows, paint)
            stroke(DOOR, 1.8f); c.drawLines(l.leaves, paint)
            stroke(GARAGE, 3.5f); c.drawLines(l.garage, paint)
            stroke(ENTRY, 5f); c.drawLines(l.entries, paint)
        }
        if (labels) {
            label.color = (LABEL and 0x00FFFFFF) or (alpha shl 24); label.textSize = unit * 0.66f
            for (r in plan.rooms) {
                val t = r.kind.short; if (t.isEmpty()) continue
                if ((r.x1 - r.x0) * unit < label.measureText(t) + 8f) continue
                c.save(); c.translate(r.cx, r.cy); c.scale(1f / unit, 1f / unit)
                c.drawText(t, 0f, label.textSize * 0.35f, label); c.restore()
            }
        }
    }

    private companion object {
        const val OUTER = 0xFFE9C77E.toInt()
        const val OUTER_GLOW = 0x33E9C77E
        const val INNER = 0xFFB08F52.toInt()
        const val WINDOW = 0xFF8FD3FF.toInt()
        const val DOOR = 0xFFE9C77E.toInt()
        const val GARAGE = 0xFFB08F52.toInt()
        const val ENTRY = 0xFFFF8A4C.toInt()
        const val LABEL = 0xFF9C8452.toInt()
    }
}
