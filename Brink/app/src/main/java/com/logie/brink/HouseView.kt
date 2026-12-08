package com.logie.brink

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.graphics.Typeface
import android.view.MotionEvent
import android.view.View
import com.logie.brink.engine.Fixture
import com.logie.brink.engine.HouseVisit
import com.logie.brink.engine.Inventory
import com.logie.brink.engine.ItemType
import kotlin.math.hypot
import kotlin.math.min

/**
 * The menu over a room of a house being explored (a [FeedView] of assets/house_rooms underneath, which
 * [onRoomChanged] points at the room's view): the house and room names, a dot on each thing that can be searched,
 * (tapping one walks the player to it first, then opens it), arrows on the left and right edges to the house's other rooms, and Leave in the bottom-left. Touches that hit
 * no button fall through to the room, where a tap on the floor walks the player there.
 */
class HouseView(context: Context, private val visit: HouseVisit, private val bag: Inventory, private val onRoomChanged: (artId: String) -> Unit,
                private val walkTo: (Fixture, () -> Unit) -> Unit, private val onLeave: () -> Unit) : View(context) {
    /** The dot the player is walking to; its panel opens on arrival. */
    private var heading: Fixture? = null
    private class Dot(val fixture: Fixture, val cx: Float, val cy: Float, val hit: RectF)
    private val dots = ArrayList<Dot>()
    private val prevRect = RectF()
    private val nextRect = RectF()
    private val leaveRect = RectF()
    private var pressed: RectF? = null
    private var shown: Fixture? = null
    private var message: String? = null
    private val sheet = RectF()
    private val actionRects = ArrayList<RectF>()
    private val closeRect = RectF()
    private var downX = 0f
    private var downY = 0f
    private var u = 1f

    private val text = Paint(Paint.ANTI_ALIAS_FLAG).apply { typeface = Typeface.MONOSPACE }
    private val fill = Paint(Paint.ANTI_ALIAS_FLAG)
    private val stroke = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; strokeJoin = Paint.Join.ROUND; strokeCap = Paint.Cap.ROUND }
    private val arrow = Path()
    private val many get() = visit.rooms.size > 1

    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) = layout()

    private fun layout() {
        if (width == 0 || height == 0) return
        u = min(width, height) / 22f
        onRoomChanged(visit.room.art.id)
        val bw = u * 1.5f; val edge = u * 0.9f
        prevRect.set(edge, height / 2f - bw / 2, edge + bw, height / 2f + bw / 2)
        nextRect.set(width - edge - bw, height / 2f - bw / 2, width - edge, height / 2f + bw / 2)
        leaveRect.set(u * 1f, height - u * 3f, u * 8f, height - u * 0.9f)
        // The room's picture is 4:3, fitted to the screen the way FeedView draws it.
        val s = min(width / PLATE_W, height / PLATE_H)
        val left = (width - PLATE_W * s) / 2f; val top = (height - PLATE_H * s) / 2f
        dots.clear(); shown = null; message = null; heading = null
        for (f in visit.room.fixtures) {
            val cx = left + f.x * PLATE_W * s; val cy = top + f.y * PLATE_H * s; val r = u * 1.0f
            dots.add(Dot(f, cx, cy, RectF(cx - r, cy - r, cx + r, cy + r)))
        }
        invalidate()
    }

    /** Shuts the search panel and drops the walk in hand (a fight got in the way). */
    fun closePanel() { shown = null; message = null; heading = null; pressed = null; invalidate() }

    /** What the open panel offers: the things still inside, each a button that takes it. */
    private var found: List<ItemType> = emptyList()

    private fun openPanel(f: Fixture, note: String? = null) {
        shown = f; found = visit.contents(f); message = note ?: if (found.isEmpty()) "Nothing useful." else null
        val w = u * 13f; val bh = u * 1.9f; val gap = u * 0.45f; val pad = u * 0.9f; val head = u * 1.7f
        val h = pad + head + (found.size + 1) * (bh + gap) + u * 1.4f + pad
        sheet.set((width - w) / 2f, (height - h) / 2f, (width + w) / 2f, (height + h) / 2f)
        actionRects.clear()
        var y = sheet.top + pad + head
        for (a in found) { actionRects.add(RectF(sheet.left + pad, y, sheet.right - pad, y + bh)); y += bh + gap }
        closeRect.set(sheet.left + pad, y, sheet.right - pad, y + bh)
        invalidate()
    }

    override fun onTouchEvent(e: MotionEvent): Boolean {
        when (e.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                downX = e.x; downY = e.y
                if (shown != null) {
                    pressed = actionRects.firstOrNull { it.contains(e.x, e.y) } ?: closeRect.takeIf { it.contains(e.x, e.y) }
                    if (pressed == null && !sheet.contains(e.x, e.y)) { shown = null; message = null }
                    invalidate(); return true
                }
                pressed = dots.firstOrNull { it.hit.contains(e.x, e.y) }?.hit
                    ?: prevRect.takeIf { many && it.contains(e.x, e.y) }
                    ?: nextRect.takeIf { many && it.contains(e.x, e.y) }
                    ?: leaveRect.takeIf { it.contains(e.x, e.y) }
                invalidate()
                if (pressed == null) { heading = null; return false }      // the floor belongs to the room underneath
            }
            MotionEvent.ACTION_CANCEL -> { pressed = null; invalidate() }
            MotionEvent.ACTION_UP -> {
                val p = pressed; pressed = null; invalidate()
                if (p == null || hypot(e.x - downX, e.y - downY) > u * 1.5f || !p.contains(e.x, e.y)) return true
                val f = shown
                if (f != null) {
                    if (p === closeRect) { shown = null; message = null }
                    else actionRects.indexOfFirst { it === p }.takeIf { it >= 0 }?.let { i ->
                        val item = found[i]
                        openPanel(f, if (visit.take(f, i, bag)) "Took the ${item.name}." else "No room to carry the ${item.name}.")
                    }
                    return true
                }
                val dot = dots.firstOrNull { it.hit === p }
                when {
                    dot != null -> { val f = dot.fixture; heading = f; invalidate(); walkTo(f) { if (heading === f) { heading = null; openPanel(f) } } }
                    p === prevRect -> { visit.step(-1); layout() }
                    p === nextRect -> { visit.step(1); layout() }
                    p === leaveRect -> onLeave()
                }
            }
        }
        return true
    }

    override fun onDraw(canvas: Canvas) {
        text.textAlign = Paint.Align.LEFT; text.setShadowLayer(u * 0.15f, 0f, 0f, Color.BLACK)
        text.color = DIM; text.textSize = u * 0.8f
        val head = "HOUSE ${visit.house.number}   ${visit.summary}".uppercase()
        text.measureText(head).let { if (it > width - u * 2f) text.textSize *= (width - u * 2f) / it }       // narrow, upright screens
        canvas.drawText(head, u * 1f, u * 1.6f, text)
        text.color = FG; text.textSize = u * 1.7f
        canvas.drawText(visit.room.name.uppercase(), u * 1f, u * 3.5f, text)
        val lurking = visit.zombies.size
        if (lurking > 0) { text.color = DANGER; text.textSize = u * 0.8f; canvas.drawText(if (lurking == 1) "1 ZOMBIE IN THE ROOM" else "$lurking ZOMBIES IN THE ROOM", u * 1f, u * 4.7f, text) }
        visit.band?.let { b ->
            val n = b.members.size
            text.color = if (b.mood == com.logie.brink.engine.Mood.HOSTILE) DANGER else FG; text.textSize = u * 0.8f
            canvas.drawText(if (n == 1) "1 SURVIVOR IN THE ROOM" else "$n SURVIVORS IN THE ROOM", u * 1f, u * (if (lurking > 0) 5.8f else 4.7f), text)
        }
        text.clearShadowLayer()

        stroke.strokeWidth = u * 0.05f
        if (many) for ((r, dx) in listOf(prevRect to -1f, nextRect to 1f)) {
            panel(canvas, r, pressed === r)
            val cx = r.centerX(); val cy = r.centerY(); val a = r.width() * 0.2f
            arrow.rewind(); arrow.moveTo(cx - dx * a * 0.6f, cy - a); arrow.lineTo(cx + dx * a * 0.6f, cy); arrow.lineTo(cx - dx * a * 0.6f, cy + a)
            stroke.color = FG; stroke.strokeWidth = u * 0.13f; canvas.drawPath(arrow, stroke); stroke.strokeWidth = u * 0.05f
        }

        for (d in dots) {
            val down = pressed === d.hit || heading === d.fixture; val r = u * 0.55f
            fill.color = if (down) PANEL_DOWN else PANEL; canvas.drawCircle(d.cx, d.cy, r, fill)
            stroke.color = if (down) FG else EDGE_COLOR; canvas.drawCircle(d.cx, d.cy, r, stroke)
            fill.color = FG; canvas.drawCircle(d.cx, d.cy, u * 0.16f, fill)
        }

        text.textSize = u * 1.05f; text.setShadowLayer(u * 0.15f, 0f, 0f, Color.BLACK)
        text.color = if (pressed === leaveRect) FG else DIM
        canvas.drawText("< Leave", leaveRect.left, leaveRect.centerY() + u * 0.38f, text)
        text.clearShadowLayer()

        shown?.let { f ->
            fill.color = SHADE; canvas.drawRect(0f, 0f, width.toFloat(), height.toFloat(), fill)
            fill.color = SHEET; canvas.drawRoundRect(sheet, u * 0.3f, u * 0.3f, fill)
            stroke.color = EDGE_COLOR; canvas.drawRoundRect(sheet, u * 0.3f, u * 0.3f, stroke)
            val pad = u * 0.9f
            text.textAlign = Paint.Align.LEFT; text.color = FG; text.textSize = u * 1.2f
            canvas.drawText(f.name.uppercase(), sheet.left + pad, sheet.top + pad + u * 0.9f, text)
            text.textAlign = Paint.Align.CENTER; text.textSize = u * 0.85f
            found.forEachIndexed { i, item ->
                val r = actionRects[i]; panel(canvas, r, pressed === r)
                text.color = FG; canvas.drawText("Take ${item.name}", r.centerX(), r.centerY() + u * 0.3f, text)
            }
            panel(canvas, closeRect, pressed === closeRect)
            text.color = DIM; canvas.drawText("Close", closeRect.centerX(), closeRect.centerY() + u * 0.3f, text)
            message?.let { text.color = FG; text.textSize = u * 0.75f; canvas.drawText(it, sheet.centerX(), closeRect.bottom + u * 1.15f, text) }
            text.textAlign = Paint.Align.LEFT
        }
    }

    private fun panel(canvas: Canvas, r: RectF, down: Boolean) {
        fill.color = if (down) PANEL_DOWN else PANEL; canvas.drawRoundRect(r, u * 0.22f, u * 0.22f, fill)
        stroke.color = if (down) FG else EDGE_COLOR; canvas.drawRoundRect(r, u * 0.22f, u * 0.22f, stroke)
    }

    private companion object {
        const val PLATE_W = 1448f
        const val PLATE_H = 1086f
        const val SHADE = 0x99000000.toInt()
        const val SHEET = 0xF016141F.toInt()
        const val FG = 0xFFE8E6F0.toInt()
        const val DIM = 0xFF9A96B0.toInt()
        const val DANGER = 0xFFE06060.toInt()
        const val PANEL = 0xB416141F.toInt()
        const val PANEL_DOWN = 0xE02A2740.toInt()
        const val EDGE_COLOR = 0xFF5A5780.toInt()
    }
}
