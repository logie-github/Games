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
import com.logie.brink.engine.Game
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
class HouseView(context: Context, private val visit: HouseVisit, private val game: Game, private val onRoomChanged: (artId: String) -> Unit,
                private val walkTo: (Fixture, () -> Unit) -> Unit,
                /** Runs the steady-hand bar for a lock and reports how the stop went. */
                private val pick: (Fixture, (hit: Boolean, perfect: Boolean) -> Unit) -> Unit,
                /** The noise has brought something into the room. */
                private val onNoise: () -> Unit, private val onLeave: () -> Unit) : View(context) {
    private val bag: Inventory get() = game.inventory
    /** The visit's clock, light and signs, set by whoever opens the house: its bars are drawn under the noise bar. */
    var clock: com.logie.brink.engine.HouseClock? = null
    /** The last thing the clock had to say, shown under the bars for a few seconds. */
    private var hint: String? = null
    private var hintAt = 0L
    private fun tick(lines: List<String>?) { lines?.lastOrNull()?.let { hint = it; hintAt = android.os.SystemClock.uptimeMillis(); invalidate() } }
    /** The panel is on a locked thing: it offers the pick and the boot, not what is inside. */
    private var lock = false
    private var actions: List<String> = emptyList()
    private val quiet = object : Runnable { override fun run() { visit.hush(0.5f); invalidate(); postDelayed(this, 500) } }
    override fun onAttachedToWindow() { super.onAttachedToWindow(); removeCallbacks(quiet); postDelayed(quiet, 500) }
    override fun onDetachedFromWindow() { removeCallbacks(quiet); super.onDetachedFromWindow() }
    private fun picks() = bag.slots.indexOfFirst { it?.id == "lockpick" }
    /** At the thing: locked, it says so; otherwise the first look may turn something up, and rummaging is heard. */
    private fun approach(f: Fixture, note: String? = null) {
        if (visit.locked(f)) { openPanel(f); return }
        val said = listOfNotNull(note) + visit.open(f, game) + (clock?.search(f) ?: emptyList())
        if (visit.din(HouseVisit.SEARCH)) { onNoise(); openPanel(f, (said + "Something heard that.").joinToString("\n")) }
        else openPanel(f, said.joinToString("\n").ifEmpty { null })
    }
    /** The dot the player is walking to; its panel opens on arrival. */
    private var heading: Fixture? = null
    private class Dot(val fixture: Fixture, val cx: Float, val cy: Float, val hit: RectF)
    private val dots = ArrayList<Dot>()
    private val prevRect = RectF()
    private val nextRect = RectF()
    private val leaveRect = RectF()
    /** Opens the bag (to use something here, such as a camera unit); the button shows only when this is set. */
    var onItems: (() -> Unit)? = null
    private val itemsRect = RectF()
    private var pressed: RectF? = null
    private var shown: Fixture? = null
    private var message: String? = null
    private val sheet = RectF()
    private val actionRects = ArrayList<RectF>()
    private val closeRect = RectF()
    private var downX = 0f
    private var downY = 0f
    private var u = 1f

    private val text = Paint(Paint.ANTI_ALIAS_FLAG).apply { typeface = Ui.type }
    private val fill = Paint(Paint.ANTI_ALIAS_FLAG)
    private val stroke = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; strokeJoin = Paint.Join.ROUND; strokeCap = Paint.Cap.ROUND }
    private val arrow = Path()
    private val many get() = visit.rooms.size > 1

    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) = layout()

    // a change of room dips to black and back
    private var fadeStart = 0L
    private var swap: (() -> Unit)? = null
    private var towards = 0.5f
    /** Walks the player's figure to the room's door, then calls back; set by whoever puts the room underneath. Left
     *  alone, the room changes at once. */
    var walkOut: ((() -> Unit) -> Unit)? = null
    /** Cuts that walk short. */
    var skipWalk: () -> Unit = {}
    /** When the walk to the door began, or 0 while there is none; a tap during it skips it. */
    private var leaving = 0L
    /** The walk to the door first, then [then]; nothing while a walk or a fade is on. */
    private fun out(then: () -> Unit) {
        val w = walkOut
        if (fadeStart != 0L || leaving != 0L) return
        if (w == null) { then(); return }
        leaving = android.os.SystemClock.uptimeMillis(); heading = null; pressed = null; invalidate()
        w { if (leaving != 0L) { leaving = 0L; then() } }
    }
    private fun turn(by: Int) = out { fade(by) }
    private fun fade(by: Int) { if (fadeStart != 0L) return; towards = if (by < 0) 0.12f else 0.88f; swap = { visit.step(by); layout(); tick(clock?.moved()) }; fadeStart = android.os.SystemClock.uptimeMillis(); invalidate() }
    private fun fadeLevel(): Float {
        if (fadeStart == 0L) return 0f
        val t = (android.os.SystemClock.uptimeMillis() - fadeStart).toFloat()
        if (t >= FADE_OUT) swap?.let { swap = null; it() }
        // the room underneath is pushed in towards the way taken while the light goes
        (parent as? android.view.ViewGroup)?.getChildAt(0)?.takeIf { it !== this }?.let { bg ->
            val z = if (t < FADE_OUT) t / FADE_OUT else 0f
            bg.pivotX = bg.width * towards; bg.pivotY = bg.height * 0.52f; bg.scaleX = 1f + 0.28f * z * z; bg.scaleY = bg.scaleX
        }
        return when { t < FADE_OUT -> t / FADE_OUT; t < FADE_OUT + FADE_IN -> 1f - (t - FADE_OUT) / FADE_IN; else -> { fadeStart = 0L; 0f } }
    }

    private fun layout() {
        if (width == 0 || height == 0) return
        u = min(width, height) / 22f
        onRoomChanged(visit.room.art.id)
        val bw = u * 1.5f; val edge = u * 0.9f
        prevRect.set(edge, height / 2f - bw / 2, edge + bw, height / 2f + bw / 2)
        nextRect.set(width - edge - bw, height / 2f - bw / 2, width - edge, height / 2f + bw / 2)
        leaveRect.set(u * 1f, height - u * 3f, u * 8f, height - u * 0.9f)
        itemsRect.set(width - u * 5.6f, u * 1f, width - u * 1f, u * 2.9f)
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
    fun closePanel() { shown = null; message = null; heading = null; pressed = null; leaving = 0L; invalidate() }

    /** What the open panel offers: the things still inside, each a button that takes it. */
    private var found: List<ItemType> = emptyList()

    // the panel grows out of the dot it belongs to, and goes back into it
    private var panelAt = 0L
    private var panelShut = 0L
    private var panelX = 0f
    private var panelY = 0f
    private fun openPanel(f: Fixture, note: String? = null) {
        if (shown == null) { panelAt = android.os.SystemClock.uptimeMillis(); dots.firstOrNull { it.fixture === f }?.let { panelX = it.cx; panelY = it.cy } }
        panelShut = 0L
        shown = f; lock = visit.locked(f); found = if (lock) emptyList() else visit.contents(f).let { all -> clock?.let { k -> all.take(k.sees(f, all.size)) } ?: all }
        // a gun cabinet will not be kicked in: it takes a pick, or a crowbar, an axe or the like, and that is loud
        val force = visit.forceable(f, bag)
        actions = if (lock) listOfNotNull("Pick the lock".takeIf { picks() >= 0 }, "Force it (loud)".takeIf { force }) else found.map { "Take ${it.name}" }
        message = if (lock) listOfNotNull(note, when { picks() >= 0 -> "Locked."; force -> "Locked. A lockpick would open it quietly."
            else -> "Locked. A lockpick, or a crowbar or an axe to force it." }).joinToString("\n")
            else if (found.isEmpty()) listOfNotNull(note, "Nothing useful.").joinToString("\n") else note
        val extra = (message?.count { it == '\n' } ?: 0) * u * 1.0f
        val w = u * 13f; val bh = u * 1.9f; val gap = u * 0.45f; val pad = u * 0.9f; val head = u * 1.7f
        val h = pad + head + (actions.size + 1) * (bh + gap) + u * 1.4f + extra + pad
        sheet.set((width - w) / 2f, (height - h) / 2f, (width + w) / 2f, (height + h) / 2f)
        actionRects.clear()
        var y = sheet.top + pad + head
        for (a in actions) { actionRects.add(RectF(sheet.left + pad, y, sheet.right - pad, y + bh)); y += bh + gap }
        closeRect.set(sheet.left + pad, y, sheet.right - pad, y + bh)
        invalidate()
    }

    override fun onTouchEvent(e: MotionEvent): Boolean {
        // a tap while walking to the door gets there at once (one that has hung on for long is let go)
        if (leaving != 0L) {
            if (android.os.SystemClock.uptimeMillis() - leaving < 1500L) { if (e.actionMasked == MotionEvent.ACTION_DOWN) skipWalk(); return true }
            leaving = 0L
        }
        when (e.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                if (fadeStart != 0L) return true
                downX = e.x; downY = e.y
                if (shown != null) {
                    pressed = actionRects.firstOrNull { it.contains(e.x, e.y) } ?: closeRect.takeIf { it.contains(e.x, e.y) }
                    if (pressed == null && !sheet.contains(e.x, e.y) && panelShut == 0L) panelShut = android.os.SystemClock.uptimeMillis()
                    invalidate(); return true
                }
                pressed = dots.firstOrNull { it.hit.contains(e.x, e.y) }?.hit
                    ?: prevRect.takeIf { many && it.contains(e.x, e.y) }
                    ?: nextRect.takeIf { many && it.contains(e.x, e.y) }
                    ?: leaveRect.takeIf { it.contains(e.x, e.y) }
                    ?: itemsRect.takeIf { onItems != null && it.contains(e.x, e.y) }
                invalidate()
                if (pressed == null) { heading = null; return false }      // the floor belongs to the room underneath
            }
            MotionEvent.ACTION_CANCEL -> { pressed = null; invalidate() }
            MotionEvent.ACTION_UP -> {
                val p = pressed; pressed = null; invalidate()
                if (p == null || hypot(e.x - downX, e.y - downY) > u * 1.5f || !p.contains(e.x, e.y)) return true
                val f = shown
                if (f != null) {
                    if (p === closeRect) { if (panelShut == 0L) panelShut = android.os.SystemClock.uptimeMillis() }
                    else if (lock) actionRects.indexOfFirst { it === p }.takeIf { it >= 0 }?.let { i ->
                        if (actions[i].startsWith("Pick")) { shown = null; message = null; invalidate()
                            pick(f) { hit, perfect ->
                                tick(clock?.lock(false))
                                if (hit) { visit.unlock(f, game); if (perfect) { game.record.perfect++; game.feats() }; approach(f, "The lock gives.") }
                                else { picks().takeIf { it >= 0 }?.let { bag.remove(it) }; if (visit.din(HouseVisit.MISS)) onNoise(); openPanel(f, "The pick snaps.") }
                            }
                        } else { tick(clock?.lock(true)); if (visit.force(f)) { onNoise(); approach(f, "It gives with a crack. Something heard that.") } else approach(f, "It gives with a crack.") }
                    }
                    else actionRects.indexOfFirst { it === p }.takeIf { it >= 0 }?.let { i ->
                        val item = found[i]
                        openPanel(f, if (visit.take(f, i, bag)) { clock?.took(); "Took the ${item.name}." } else "No room to carry the ${item.name}.")
                    }
                    return true
                }
                val dot = dots.firstOrNull { it.hit === p }
                when {
                    dot != null -> { val f = dot.fixture; heading = f; invalidate(); walkTo(f) { if (heading === f) { heading = null; approach(f) } } }
                    p === prevRect -> turn(-1)
                    p === nextRect -> turn(1)
                    p === leaveRect -> out { onLeave() }
                    p === itemsRect -> onItems?.invoke()
                }
            }
        }
        return true
    }

    override fun onDraw(canvas: Canvas) {
        text.textAlign = Paint.Align.LEFT; text.setShadowLayer(u * 0.15f, 0f, 0f, Color.BLACK)
        // only the room's name: who is in it is there to be seen
        text.color = FG; text.textSize = u * 1.7f; text.typeface = Ui.title
        canvas.drawText(visit.room.name.uppercase(), u * 1f, u * 2.4f, text); text.typeface = Ui.type
        // what there is to do here, and how much of a racket has been made
        visit.quest?.let { q -> text.color = GOLD; text.textSize = u * 0.8f; canvas.drawText("Objective: ${q.label.lowercase()}", u * 1f, u * 3.6f, text) }
        text.clearShadowLayer()
        val nb = RectF(u * 1f, u * 4.1f, u * 7f, u * 4.45f)
        fill.color = PANEL; canvas.drawRect(nb, fill)
        fill.color = if (visit.noise > 0.75f) DANGER else DIM; canvas.drawRect(nb.left, nb.top, nb.left + nb.width() * visit.noise.coerceIn(0f, 1f), nb.bottom, fill)
        stroke.color = EDGE_COLOR; stroke.strokeWidth = u * 0.05f; canvas.drawRect(nb, stroke)
        text.color = DIM; text.textSize = u * 0.6f; canvas.drawText("NOISE", nb.right + u * 0.4f, nb.bottom, text)
        // how long the visit has gone on, and in a dark house what is left in the light
        clock?.let { k ->
            val tb = RectF(nb.left, nb.top + u * 0.75f, nb.right, nb.bottom + u * 0.75f)
            fill.color = PANEL; canvas.drawRect(tb, fill)
            fill.color = if (k.over) DANGER else if (k.share > 0.75f) GOLD else DIM; canvas.drawRect(tb.left, tb.top, tb.left + tb.width() * k.share.coerceIn(0f, 1f), tb.bottom, fill)
            stroke.color = EDGE_COLOR; stroke.strokeWidth = u * 0.05f; canvas.drawRect(tb, stroke)
            text.color = if (k.over) DANGER else DIM; canvas.drawText(if (k.over) "TOO LONG" else "TIME", tb.right + u * 0.4f, tb.bottom, text)
            var below = tb.bottom
            if (k.dark) {
                val lb = RectF(nb.left, tb.top + u * 0.75f, nb.right, tb.bottom + u * 0.75f); val on = k.lit; below = lb.bottom
                fill.color = PANEL; canvas.drawRect(lb, fill)
                if (on) { fill.color = if (k.battery < 0.25f) DANGER else GOLD; canvas.drawRect(lb.left, lb.top, lb.left + lb.width() * k.battery.coerceIn(0f, 1f), lb.bottom, fill) }
                stroke.color = EDGE_COLOR; canvas.drawRect(lb, stroke)
                text.color = if (on) DIM else DANGER; canvas.drawText(if (on) "LIGHT" else if (k.torch) "DARK: NO BATTERY" else "DARK: NO LIGHT", lb.right + u * 0.4f, lb.bottom, text)
            }
            hint?.takeIf { android.os.SystemClock.uptimeMillis() - hintAt < 4000L }?.let { text.color = FG; text.textSize = u * 0.7f; canvas.drawText(it, nb.left, below + u * 1.1f, text) }
        }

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
        if (onItems != null) { panel(canvas, itemsRect, pressed === itemsRect); text.textAlign = Paint.Align.CENTER; text.color = FG; text.textSize = u * 0.85f
            canvas.drawText("ITEMS", itemsRect.centerX(), itemsRect.centerY() + u * 0.3f, text); text.textAlign = Paint.Align.LEFT }

        shown?.let { f ->
            val nowP = android.os.SystemClock.uptimeMillis()
            var k = ((nowP - panelAt) / GROW).coerceIn(0f, 1f)
            if (panelShut != 0L) { k = 1f - ((nowP - panelShut) / GROW).coerceIn(0f, 1f); if (k <= 0f) { shown = null; message = null; panelShut = 0L; invalidate(); return@let } }
            k = 1f - (1f - k) * (1f - k)
            fill.color = Color.argb((0x99 * k).toInt(), 0, 0, 0); canvas.drawRect(0f, 0f, width.toFloat(), height.toFloat(), fill)
            canvas.save()
            canvas.translate((panelX - sheet.centerX()) * (1f - k), (panelY - sheet.centerY()) * (1f - k)); canvas.scale(k, k, sheet.centerX(), sheet.centerY())
            if (k < 1f) postInvalidateOnAnimation()
            Ui.sheet(canvas, sheet, u)
            val pad = u * 0.9f
            text.textAlign = Paint.Align.LEFT; text.color = FG; text.textSize = u * 1.2f
            canvas.drawText(f.name.uppercase(), sheet.left + pad, sheet.top + pad + u * 0.9f, text)
            text.textAlign = Paint.Align.CENTER; text.textSize = u * 0.85f
            actions.forEachIndexed { i, label ->
                val r = actionRects[i]; panel(canvas, r, pressed === r)
                text.color = FG; canvas.drawText(label, r.centerX(), r.centerY() + u * 0.3f, text)
            }
            panel(canvas, closeRect, pressed === closeRect)
            text.color = DIM; canvas.drawText("Close", closeRect.centerX(), closeRect.centerY() + u * 0.3f, text)
            message?.let { text.color = FG; text.textSize = u * 0.7f; it.split('\n').forEachIndexed { i, l -> canvas.drawText(l, sheet.centerX(), closeRect.bottom + u * 1.15f + i * u * 1.0f, text) } }
            text.textAlign = Paint.Align.LEFT
            canvas.restore()
        }
        val black = fadeLevel()
        if (black > 0f) { fill.color = Color.argb((black * 255).toInt(), 0, 0, 0); canvas.drawRect(0f, 0f, width.toFloat(), height.toFloat(), fill) }
        if (fadeStart != 0L) postInvalidateOnAnimation()
    }

    private fun panel(canvas: Canvas, r: RectF, down: Boolean) {
        Ui.panel(canvas, r, u, down)
    }

    private companion object {
        const val PLATE_W = 1448f
        const val PLATE_H = 1086f
        const val GROW = 170f
        const val FADE_OUT = 260f   // milliseconds
        const val FADE_IN = 220f
        const val SHADE = 0x99000000.toInt()
        const val SHEET = 0xF2151C24.toInt()
        const val FG = 0xFFEDF1F4.toInt()
        const val DIM = 0xFF93A1AD.toInt()
        const val DANGER = 0xFFE5534B.toInt()
        const val GOLD = 0xFFF2B544.toInt()
        const val PANEL = 0xE01A232C.toInt()
        const val PANEL_DOWN = 0xF0274253.toInt()
        const val EDGE_COLOR = 0xFF3D4B57.toInt()
    }
}
