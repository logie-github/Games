package com.logie.brink

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.graphics.Typeface
import android.media.MediaPlayer
import android.os.SystemClock
import android.view.MotionEvent
import android.view.View
import com.logie.brink.engine.Fixture
import com.logie.brink.engine.Game
import com.logie.brink.engine.Room
import com.logie.brink.engine.Side
import kotlin.math.hypot
import kotlin.math.min

/**
 * The base menu, drawn over the current room's shot (a [FeedView] underneath, which
 * [onRoomChanged] points at the room): the room's name, the left and right edges of the screen to walk on the way the
 * cameras are stepped through (an edge with more than one doorway asks which), "Back" in the bottom-left to return to the
 * room the player came from, CAMERAS in the bottom-right and STATUS in the top-right. Things in the room that
 * can be used carry a round dot button; tapping one opens its panel.
 */
class BaseView(context: Context, private val game: Game, private val onOpenCameras: () -> Unit, private val onOpenMenu: () -> Unit,
               private val onRoomChanged: (roomId: String) -> Unit = {}) : View(context) {
    private val walk = game.walk
    private val updates = UpdateOverlay(this, context)

    /** One edge of the screen: the rooms through the doorways on that side, and the strip that is tapped. */
    private class Item(val label: String, val side: Side, val rect: RectF, val rooms: List<Room>)
    private val items = ArrayList<Item>()
    // the list of doorways on an edge that has several
    private var ways: List<Room>? = null
    private val wayRects = ArrayList<RectF>()
    private var waySide = 0.5f
    // the open panel grows out of the dot it belongs to, and goes back into it
    private var panelAt = 0L
    private var panelShut = 0L
    private var panelX = 0f
    private var panelY = 0f
    private val backRect = RectF()
    private val menuRect = RectF()
    private val camRect = RectF()
    private val campRect = RectF()
    /** Opens the camp sheet: what is built, and who does what. */
    var onOpenCamp: () -> Unit = {}
    /** The section of the day, written beside BASE. */
    var clock: () -> String = { "" }
    private var pressed: RectF? = null
    /** Walks whoever is in the room to the way out named for the room it leads to, then calls back; set by whoever puts
     *  the room's picture underneath. Left alone, the room changes at once. */
    var walkOut: (exit: String?, done: () -> Unit) -> Unit = { _, done -> done() }
    /** Cuts that walk short. */
    var skipWalk: () -> Unit = {}
    /** Walks whoever leads to [Fixture] first, then calls back; set by whoever puts the room underneath. Left alone,
     *  the panel opens at once. */
    var walkTo: (Fixture, () -> Unit) -> Unit = { _, done -> done() }
    /** The thing whoever leads is walking to; its panel opens on arrival, and a tap on the floor meanwhile drops it. */
    private var heading: Fixture? = null
    /** Called with the use picked in a thing's panel, for the things that do something for real ([BaseUse]). */
    var onUse: (BaseUse) -> Unit = {}
    /** When the walk to a way out began, or 0 while there is none; a tap during it skips it. */
    private var leaving = 0L
    private var uses: List<BaseUse> = emptyList()
    private var labels: List<String> = emptyList()

    // Usable things in the room: a dot on each, and the panel of the one that is open.
    private class Dot(val fixture: Fixture, val cx: Float, val cy: Float, val hit: RectF)
    private val dots = ArrayList<Dot>()
    private var shown: Fixture? = null
    private var message: String? = null
    private val sheet = RectF()
    private val closeRect = RectF()
    private val actionRects = ArrayList<RectF>()
    private var downX = 0f
    private var downY = 0f

    private val text = Paint(Paint.ANTI_ALIAS_FLAG).apply { typeface = Ui.type }
    private val fill = Paint(Paint.ANTI_ALIAS_FLAG)
    private val stroke = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; strokeJoin = Paint.Join.ROUND; strokeCap = Paint.Cap.ROUND }
    private val arrow = Path()

    private var u = 1f   // layout unit, scaled to the screen

    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) = layout()

    private fun layout() {
        if (width == 0 || height == 0) return
        u = min(width, height) / 22f
        onRoomChanged(walk.room.id)
        items.clear()
        // The doorways are gathered onto the two sides of the screen: those on the left and behind go left, those on
        // the right and ahead go right, and a room with ways on one side only spreads them over both.
        var left = walk.room.exits(Side.LEFT).map { it.to } + walk.room.exits(Side.DOWN).map { it.to }
        var right = walk.room.exits(Side.RIGHT).map { it.to } + walk.room.exits(Side.UP).map { it.to }
        if (left.isEmpty() && right.size > 1) { left = right.take(right.size / 2); right = right.drop(right.size / 2) }
        else if (right.isEmpty() && left.size > 1) { right = left.drop((left.size + 1) / 2); left = left.take((left.size + 1) / 2) }
        val strip = u * 3.2f; val top = u * 6.2f; val bottom = height - u * 3.6f
        if (left.isNotEmpty()) items.add(Item(if (left.size == 1) left[0].name else "${left.size} ways", Side.LEFT, RectF(0f, top, strip, bottom), left))
        if (right.isNotEmpty()) items.add(Item(if (right.size == 1) right[0].name else "${right.size} ways", Side.RIGHT, RectF(width - strip, top, width.toFloat(), bottom), right))
        ways = null
        // The room's shot is 4:3, fitted to the screen the way FeedView draws it.
        val s = min(width / PLATE_W, height / PLATE_H)
        val plateLeft = (width - PLATE_W * s) / 2f; val plateTop = (height - PLATE_H * s) / 2f
        dots.clear(); shown = null; message = null; heading = null
        for (f in walk.room.fixtures) {
            val cx = plateLeft + f.x * PLATE_W * s; val cy = plateTop + f.y * PLATE_H * s; val r = u * 1.0f
            dots.add(Dot(f, cx, cy, RectF(cx - r, cy - r, cx + r, cy + r)))
        }
        backRect.set(u * 1f, height - u * 3f, u * 8f, height - u * 0.9f)
        menuRect.set(width - u * 7.5f, u * 0.9f, width - u * 1f, u * 3f)
        camRect.set(width - u * 8.5f, height - u * 3f, width - u * 1f, height - u * 0.9f)
        campRect.set(width - u * 7.5f, u * 3.4f, width - u * 1f, u * 5.5f)
        invalidate()
    }

    private fun go(r: Room, towards: Float = 0.5f) = out(r.id) { transition(towards) { walk.enter(r) } }

    /** The walk to the way out [exit] first, then [then]; nothing while a walk or a fade is on. */
    private fun out(exit: String?, then: () -> Unit) {
        if (fading || leaving != 0L) return
        leaving = SystemClock.uptimeMillis(); pressed = null; ways = null; heading = null; invalidate()
        walkOut(exit) { leaving = 0L; then() }
    }

    /** Before a trip: whoever leads heads for the front door, which is through the living room's hall (from another room,
     *  for the doorway on the way to the living room), then [done] sets out. */
    fun leave(done: () -> Unit) {
        if (fading || leaving != 0L) { done(); return }
        val here = walk.room; val living = walk.house.room("living")
        out(if (here === living) "hall" else firstStep(here, living)?.id, done)
    }

    /** A tap on a doorway in the room's picture (the exits there are named for the rooms they lead to): whoever leads
     *  walks to it and goes through, as by the edge of the screen. False when [exit] leads to no room from here (the
     *  front door) or something else is under way, and the tap is a walk like any other. */
    fun through(exit: String): Boolean {
        if (fading || leaving != 0L || shown != null || ways != null) return false
        val way = walk.room.exits.firstOrNull { it.to.id == exit } ?: return false
        go(way.to, if (way.side == Side.LEFT || way.side == Side.DOWN) 0.12f else 0.88f)
        return true
    }

    /** The room next to [from] on the shortest way to [to]; null when [to] is [from] or out of reach. */
    private fun firstStep(from: Room, to: Room): Room? {
        val prev = HashMap<Room, Room>(); val todo = ArrayDeque<Room>(); prev[from] = from; todo.addLast(from)
        while (todo.isNotEmpty()) { val r = todo.removeFirst(); if (r === to) break; for (d in r.doors) if (d !in prev) { prev[d] = r; todo.addLast(d) } }
        if (to === from || to !in prev) return null
        var r = to
        while (prev[r] !== from) r = prev[r] ?: return null
        return r
    }

    /** The doorways on an edge with several: one button each and Cancel, centred on the screen. */
    private fun openWays(rooms: List<Room>) {
        ways = rooms; shown = null; message = null
        val w = u * 13f; val bh = u * 1.9f; val gap = u * 0.45f; val pad = u * 0.9f; val head = u * 1.7f
        val h = pad + head + (rooms.size + 1) * (bh + gap) + pad
        sheet.set((width - w) / 2f, (height - h) / 2f, (width + w) / 2f, (height + h) / 2f)
        wayRects.clear()
        var y = sheet.top + pad + head
        for (r in rooms) { wayRects.add(RectF(sheet.left + pad, y, sheet.right - pad, y + bh)); y += bh + gap }
        closeRect.set(sheet.left + pad, y, sheet.right - pad, y + bh)
        invalidate()
    }

    /** Opens a thing's panel: its name, note, one button per action and Close, centred on the screen. */
    private fun openPanel(f: Fixture) {
        shown = f; message = null
        uses = BaseUse.of(walk.room.id, f.id); labels = if (uses.isEmpty()) f.actions.map { it.first } else uses.map { it.label }
        val w = u * 13f; val bh = u * 1.9f; val gap = u * 0.45f; val pad = u * 0.9f
        val head = if (f.note.isEmpty()) u * 1.7f else u * 2.6f
        val h = pad + head + (labels.size + 1) * (bh + gap) + u * 1.4f + pad
        sheet.set((width - w) / 2f, (height - h) / 2f, (width + w) / 2f, (height + h) / 2f)
        actionRects.clear()
        var y = sheet.top + pad + head
        for (a in labels) { actionRects.add(RectF(sheet.left + pad, y, sheet.right - pad, y + bh)); y += bh + gap }
        closeRect.set(sheet.left + pad, y, sheet.right - pad, y + bh)
        invalidate()
    }

    // ---- room change: fade to black, swap the room at full black, fade back in, with footsteps ----
    private var fadeStart = 0L
    private var swap: (() -> Boolean)? = null
    private val fading get() = fadeStart != 0L
    private var steps: MediaPlayer? = null

    /** Where on the screen (0 left to 1 right) the way taken is: the room is pushed in towards it as it goes dark. */
    private var towards = 0.5f
    private fun transition(towards: Float = 0.5f, change: () -> Boolean) {
        if (fading) return
        this.towards = towards
        swap = change; fadeStart = SystemClock.uptimeMillis(); pressed = null
        steps?.release()
        steps = try {
            MediaPlayer().apply {
                context.assets.openFd("sfx/walk.mp3").use { setDataSource(it.fileDescriptor, it.startOffset, it.length) }
                setOnPreparedListener { it.start() }
                setOnCompletionListener { it.release(); if (steps === it) steps = null }
                prepareAsync()
            }
        } catch (e: Exception) { null }
        invalidate()
    }

    /** Black level (0..1) of the fade right now; swaps the room once the screen is fully black. */
    private fun fadeLevel(): Float {
        if (!fading) return 0f
        val t = (SystemClock.uptimeMillis() - fadeStart).toFloat()
        if (t >= FADE_OUT) swap?.let { swap = null; if (it()) layout() }
        // the room underneath is pushed in towards the doorway while the light goes
        (parent as? android.view.ViewGroup)?.getChildAt(0)?.takeIf { it !== this }?.let { bg ->
            val z = if (t < FADE_OUT) t / FADE_OUT else 0f
            bg.pivotX = bg.width * towards; bg.pivotY = bg.height * 0.52f; bg.scaleX = 1f + PUSH * z * z; bg.scaleY = bg.scaleX
        }
        return when {
            t < FADE_OUT -> t / FADE_OUT
            t < FADE_OUT + FADE_HOLD -> 1f
            t < FADE_OUT + FADE_HOLD + FADE_IN -> 1f - (t - FADE_OUT - FADE_HOLD) / FADE_IN
            else -> { fadeStart = 0L; 0f }
        }
    }

    override fun onAttachedToWindow() { super.onAttachedToWindow(); updates.attach() }
    override fun onDetachedFromWindow() { steps?.release(); steps = null; updates.detach(); super.onDetachedFromWindow() }

    override fun onTouchEvent(e: MotionEvent): Boolean {
        // a tap while walking to a way out gets there at once (one that has hung on for long is let go)
        if (leaving != 0L) {
            if (SystemClock.uptimeMillis() - leaving < 1500L) { if (e.actionMasked == MotionEvent.ACTION_DOWN) skipWalk(); return true }
            leaving = 0L
        }
        if (!fading && updates.onTouch(e)) return true
        when (e.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                if (fading) return true
                downX = e.x; downY = e.y
                if (ways != null) {
                    pressed = wayRects.firstOrNull { it.contains(e.x, e.y) } ?: closeRect.takeIf { it.contains(e.x, e.y) }
                    if (pressed == null && !sheet.contains(e.x, e.y)) ways = null
                    invalidate(); return true
                }
                if (shown != null) {
                    // The panel is modal: its buttons, or anywhere outside it to close.
                    pressed = actionRects.firstOrNull { it.contains(e.x, e.y) } ?: closeRect.takeIf { it.contains(e.x, e.y) }
                    if (pressed == null && !sheet.contains(e.x, e.y) && panelShut == 0L) panelShut = SystemClock.uptimeMillis()
                    invalidate(); return true
                }
                pressed = dots.firstOrNull { it.hit.contains(e.x, e.y) }?.hit
                    ?: backRect.takeIf { walk.canGoBack && it.contains(e.x, e.y) }
                    ?: menuRect.takeIf { it.contains(e.x, e.y) }
                    ?: camRect.takeIf { it.contains(e.x, e.y) }
                    ?: campRect.takeIf { it.contains(e.x, e.y) }
                    ?: items.firstOrNull { it.rect.contains(e.x, e.y) }?.rect
                invalidate()
                // Anything that is not a button belongs to the room underneath: a tap there walks whoever leads.
                if (pressed == null) { heading = null; return false }
            }
            MotionEvent.ACTION_CANCEL -> { pressed = null; invalidate() }
            MotionEvent.ACTION_UP -> {
                val p = pressed; pressed = null; invalidate()
                if (p == null || hypot(e.x - downX, e.y - downY) > u * 1.5f || !p.contains(e.x, e.y)) return true
                val w = ways
                if (w != null) {
                    ways = null
                    wayRects.indexOfFirst { it === p }.takeIf { it >= 0 }?.let { go(w[it], waySide) }
                    return true
                }
                val f = shown
                if (f != null) {
                    if (p === closeRect) { if (panelShut == 0L) panelShut = SystemClock.uptimeMillis() }
                    else actionRects.indexOfFirst { it === p }.takeIf { it >= 0 }?.let { i ->
                        val use = uses.getOrNull(i)
                        if (use == null) { message = f.actions.getOrNull(i)?.second }
                        else { shown = null; message = null; panelShut = 0L; invalidate(); onUse(use) }
                        Unit }
                    return true
                }
                val dot = dots.firstOrNull { it.hit === p }
                if (dot != null) {
                    // whoever leads walks over to it first, and the panel opens on arrival
                    val f = dot.fixture; val cx = dot.cx; val cy = dot.cy; heading = f; invalidate()
                    walkTo(f) { if (heading === f && shown == null && !fading) { heading = null; panelX = cx; panelY = cy; panelAt = SystemClock.uptimeMillis(); panelShut = 0L; openPanel(f) } }
                }
                else if (p === menuRect) onOpenMenu()
                else if (p === camRect) onOpenCameras()
                else if (p === campRect) onOpenCamp()
                else if (p === backRect) out(walk.behind?.id) { transition(0.5f) { walk.back() } }
                else items.firstOrNull { it.rect === p }?.let { waySide = if (it.side == Side.LEFT) 0.12f else 0.88f; if (it.rooms.size == 1) go(it.rooms[0], waySide) else openWays(it.rooms) }
            }
        }
        return true
    }

    override fun onDraw(canvas: Canvas) {
        text.textAlign = Paint.Align.LEFT; text.setShadowLayer(u * 0.15f, 0f, 0f, Color.BLACK)
        text.color = DIM; text.textSize = u * 0.8f
        canvas.drawText(clock().let { if (it.isEmpty()) "BASE" else "BASE  \u00B7  $it" }, u * 1f, u * 1.6f, text)
        text.color = FG; text.textSize = u * 1.7f; text.typeface = Ui.title
        canvas.drawText(walk.room.name.uppercase(), u * 1f, u * 3.5f, text); text.typeface = Ui.type
        text.clearShadowLayer()
        drawReadout(canvas)

        stroke.strokeWidth = u * 0.05f
        // The two edges: a chevron on each that leads somewhere, and where to, breathing a little so it reads as a way on.
        val breathe = 0.5f + 0.5f * kotlin.math.sin(SystemClock.uptimeMillis() / 420f)
        for (it in items) {
            val down = pressed === it.rect
            val dx = if (it.side == Side.LEFT) -1f else 1f
            val cx = (if (it.side == Side.LEFT) u * 1.5f else width - u * 1.5f) + dx * breathe * u * 0.22f; val cy = it.rect.centerY(); val a = u * 0.75f
            if (down) { fill.color = 0x30D8D4C4; canvas.drawRect(it.rect, fill) }
            arrow.rewind()
            arrow.moveTo(cx - dx * a * 0.6f, cy - a); arrow.lineTo(cx + dx * a * 0.6f, cy); arrow.lineTo(cx - dx * a * 0.6f, cy + a)
            stroke.color = Color.BLACK; stroke.strokeWidth = u * 0.36f; canvas.drawPath(arrow, stroke)
            stroke.color = FG; stroke.strokeWidth = u * 0.16f; canvas.drawPath(arrow, stroke)
            stroke.strokeWidth = u * 0.05f
            text.color = FG; text.textSize = u * 0.75f; text.setShadowLayer(u * 0.15f, 0f, 0f, Color.BLACK)
            text.textAlign = if (it.side == Side.LEFT) Paint.Align.LEFT else Paint.Align.RIGHT
            canvas.drawText(it.label, if (it.side == Side.LEFT) u * 2.6f else width - u * 2.6f, cy + text.textSize * 0.35f, text)
            text.clearShadowLayer(); text.textAlign = Paint.Align.LEFT
        }
        if (items.isNotEmpty() && shown == null && ways == null) postInvalidateOnAnimation()

        // A round button with a dot on each usable thing.
        for (d in dots) {
            val down = pressed === d.hit || heading === d.fixture; val r = u * 0.55f
            fill.color = if (down) PANEL_DOWN else PANEL; canvas.drawCircle(d.cx, d.cy, r, fill)
            stroke.color = if (down) FG else EDGE_COLOR; canvas.drawCircle(d.cx, d.cy, r, stroke)
            fill.color = FG; canvas.drawCircle(d.cx, d.cy, u * 0.16f, fill)
        }

        text.textSize = u * 0.95f; text.textAlign = Paint.Align.CENTER; text.color = FG
        for ((r, label) in listOf(menuRect to "STATUS", camRect to "CAMERAS", campRect to "CAMP")) {
            panel(canvas, r, pressed === r)
            canvas.drawText(label, r.centerX(), r.centerY() + u * 0.33f, text)
        }
        text.textAlign = Paint.Align.LEFT

        text.textSize = u * 1.05f; text.setShadowLayer(u * 0.15f, 0f, 0f, Color.BLACK)
        text.color = if (!walk.canGoBack) FAINT else if (pressed === backRect) FG else DIM
        canvas.drawText("< Back", backRect.left, backRect.centerY() + u * 0.38f, text)
        text.clearShadowLayer()

        shown?.let { f ->
            val nowP = SystemClock.uptimeMillis()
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
            text.color = DIM; text.textSize = u * 0.7f
            if (f.note.isNotEmpty()) canvas.drawText(f.note, sheet.left + pad, sheet.top + pad + u * 1.95f, text)
            text.textAlign = Paint.Align.CENTER; text.textSize = u * 0.85f
            labels.forEachIndexed { i, a ->
                val r = actionRects.getOrNull(i) ?: return@forEachIndexed; panel(canvas, r, pressed === r)
                text.color = FG; canvas.drawText(a, r.centerX(), r.centerY() + u * 0.3f, text)
            }
            panel(canvas, closeRect, pressed === closeRect)
            text.color = DIM; canvas.drawText("Close", closeRect.centerX(), closeRect.centerY() + u * 0.3f, text)
            message?.let { text.color = FG; text.textSize = u * 0.75f; canvas.drawText(it, sheet.centerX(), closeRect.bottom + u * 1.15f, text) }
            text.textAlign = Paint.Align.LEFT
            canvas.restore()
        }

        ways?.let { w ->
            fill.color = SHADE; canvas.drawRect(0f, 0f, width.toFloat(), height.toFloat(), fill)
            Ui.sheet(canvas, sheet, u)
            val pad = u * 0.9f
            text.textAlign = Paint.Align.LEFT; text.color = FG; text.textSize = u * 1.2f
            canvas.drawText("WHICH WAY", sheet.left + pad, sheet.top + pad + u * 0.9f, text)
            text.textAlign = Paint.Align.CENTER; text.textSize = u * 0.85f
            w.forEachIndexed { i, room -> val r = wayRects[i]; panel(canvas, r, pressed === r); text.color = FG; canvas.drawText(room.name, r.centerX(), r.centerY() + u * 0.3f, text) }
            panel(canvas, closeRect, pressed === closeRect)
            text.color = DIM; canvas.drawText("Cancel", closeRect.centerX(), closeRect.centerY() + u * 0.3f, text)
            text.textAlign = Paint.Align.LEFT
        }

        updates.draw(canvas, width, height, u, menuRect)

        val black = fadeLevel()
        if (black > 0f) { fill.color = Color.argb((black * 255).toInt(), 0, 0, 0); canvas.drawRect(0f, 0f, width.toFloat(), height.toFloat(), fill) }
        if (fading) postInvalidateOnAnimation()
    }

    /** What the household has, in a row under the room's name (wrapping when it runs out of width): an icon and a count
     *  each for food, medicine, rounds, batteries, parts and people, a bowl that is full or empty for whether everybody
     *  ate, a face with the morale, and the base's numbers from what it holds and has built ([com.logie.brink.engine.Holdings]). */
    private fun drawReadout(c: Canvas) {
        val all = game.stash + game.inventory.slots.filterNotNull()
        val b = game.neighborhood.bands
        val food = all.count { it.kind == com.logie.brink.engine.ItemKind.FOOD }
        val chips = listOf(
            0 to food.toString(),
            7 to all.count { it.kind == com.logie.brink.engine.ItemKind.HEAL }.toString(),
            1 to all.count { it.kind == com.logie.brink.engine.ItemKind.AMMO }.toString(),
            8 to all.count { it === com.logie.brink.engine.Supplies.batteries }.toString(),
            2 to all.count { it.kind == com.logie.brink.engine.ItemKind.PART }.toString(),
            3 to (game.party.size + (b.residents + b.captives).sumOf { it.members.size }).toString(),
            4 to (if (game.camp.hungry) "HUNGRY" else "FED"),
            9 to "${game.supplies.mood} ${game.supplies.morale}") + listOfNotNull(game.bitten?.let { 5 to "${it.growth.name.uppercase()} BITTEN: ${it.bitten!!.second} D" },
                if (game.outlook.chill) 6 to (if (game.camp.fire) "FIRE" else "NO FIRE") else null) +
            // what the stash and what is built come to (Holdings): defence, medicine, power, tools, comfort, watch
            com.logie.brink.engine.Holdings.of(game).let { st -> listOf(com.logie.brink.engine.BaseStat.DEFENCE, com.logie.brink.engine.BaseStat.MEDICINE,
                com.logie.brink.engine.BaseStat.POWER, com.logie.brink.engine.BaseStat.TOOLS, com.logie.brink.engine.BaseStat.COMFORT,
                com.logie.brink.engine.BaseStat.WATCH).map { 10 to "${it.short} ${st[it] ?: 0}" } }
        var x = u * 1f; var y = u * 4.3f; val h = u * 1.3f
        text.textSize = u * 0.7f; text.typeface = Ui.typeBold; text.textAlign = Paint.Align.LEFT
        for ((icon, label) in chips) {
            val w = h + text.measureText(label) + u * 0.75f
            // a row level with STATUS and CAMP stops short of them
            val right = if (y < campRect.bottom) campRect.left - u * 0.5f else width - u * 1f
            if (x + w > right && x > u * 1f) { x = u * 1f; y += h + u * 0.3f }
            val r = RectF(x, y, x + w, y + h)
            fill.color = 0xC0141B22.toInt(); c.drawRoundRect(r, h / 2f, h / 2f, fill)
            val cx = x + h * 0.55f; val cy = y + h / 2f; val s = h * 0.26f
            val hot = (icon == 4 && game.camp.hungry) || icon == 5 || (icon == 6 && !game.camp.fire) || (icon == 0 && food == 0) || (icon == 9 && game.supplies.low)
            fill.color = if (hot) Ui.DANGER else Ui.GOLD; stroke.color = fill.color; stroke.strokeWidth = u * 0.09f
            when (icon) {
                0 -> { c.drawCircle(cx - s * 0.15f, cy + s * 0.1f, s * 0.9f, fill); c.drawLine(cx + s * 0.2f, cy - s * 0.7f, cx + s * 0.8f, cy - s * 1.2f, stroke) }                 // something to eat
                1 -> { c.drawRoundRect(cx - s * 0.45f, cy - s * 1.1f, cx + s * 0.45f, cy + s * 1.1f, s * 0.45f, s * 0.45f, fill) }                                              // a round
                2 -> { c.drawCircle(cx, cy, s * 0.8f, stroke); for (k in 0 until 6) { val a = k * 1.0472f; c.drawLine(cx + kotlin.math.cos(a) * s * 0.8f, cy + kotlin.math.sin(a) * s * 0.8f, cx + kotlin.math.cos(a) * s * 1.25f, cy + kotlin.math.sin(a) * s * 1.25f, stroke) } }   // a cog
                3 -> { c.drawCircle(cx, cy - s * 0.55f, s * 0.5f, fill); c.drawRoundRect(cx - s * 0.9f, cy + s * 0.1f, cx + s * 0.9f, cy + s * 1.2f, s * 0.5f, s * 0.5f, fill) }  // somebody
                5 -> { c.drawLine(cx - s, cy, cx + s, cy, stroke); c.drawLine(cx, cy - s, cx, cy + s, stroke) }
                6 -> { c.drawCircle(cx, cy + s * 0.35f, s * 0.75f, if (hot) stroke else fill); c.drawLine(cx, cy - s * 0.2f, cx, cy - s * 1.2f, stroke) }                              // a fire: lit, or only the grate
                7 -> { c.drawRoundRect(cx - s, cy - s, cx + s, cy + s, s * 0.3f, s * 0.3f, stroke); c.drawLine(cx - s * 0.5f, cy, cx + s * 0.5f, cy, stroke); c.drawLine(cx, cy - s * 0.5f, cx, cy + s * 0.5f, stroke) }   // medicine: a cross on a box
                8 -> { c.drawRoundRect(cx - s * 0.5f, cy - s * 0.8f, cx + s * 0.5f, cy + s * 1.1f, s * 0.15f, s * 0.15f, fill); c.drawRect(cx - s * 0.2f, cy - s * 1.15f, cx + s * 0.2f, cy - s * 0.8f, fill) }                                           // a battery
                10 -> { c.drawRect(cx - s * 0.6f, cy - s * 0.6f, cx + s * 0.6f, cy + s * 0.6f, stroke) }                                                          // one of the base's numbers
                9 -> { c.drawCircle(cx, cy, s, stroke); if (hot) c.drawArc(cx - s * 0.5f, cy + s * 0.2f, cx + s * 0.5f, cy + s * 0.9f, 180f, 180f, false, stroke) else c.drawArc(cx - s * 0.5f, cy - s * 0.3f, cx + s * 0.5f, cy + s * 0.5f, 0f, 180f, false, stroke) }   // morale: a face
                else -> { c.drawArc(cx - s, cy - s * 1.1f, cx + s, cy + s * 0.9f, 0f, 180f, true, if (hot) stroke else fill) }                                                  // a bowl
            }
            text.color = if (hot) Ui.DANGER else Ui.FG
            c.drawText(label, x + h * 1.05f, cy + u * 0.26f, text)
            x += w + u * 0.35f
        }
        text.typeface = Ui.type
    }

    /** A translucent button, so the room shows through. */
    private fun panel(canvas: Canvas, r: RectF, down: Boolean) {
        Ui.panel(canvas, r, u, down)
    }

    private companion object {
        const val PLATE_W = 1448f
        const val PLATE_H = 1086f
        const val SHADE = 0x99000000.toInt()
        const val SHEET = 0xF2151C24.toInt()
        const val PUSH = 0.28f
        const val FADE_OUT = 260f   // milliseconds
        const val GROW = 170f
        const val FADE_HOLD = 120f
        const val FADE_IN = 300f
        const val BG = 0xFF0C1116.toInt()
        const val FG = 0xFFEDF1F4.toInt()
        const val DIM = 0xFF93A1AD.toInt()
        const val FAINT = 0xFF55626D.toInt()
        const val PANEL = 0xE01A232C.toInt()
        const val PANEL_DOWN = 0xF0274253.toInt()
        const val EDGE_COLOR = 0xFF3D4B57.toInt()
    }
}
