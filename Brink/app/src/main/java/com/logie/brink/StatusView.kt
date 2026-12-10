package com.logie.brink

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.DashPathEffect
import android.graphics.Paint
import android.graphics.Path
import android.graphics.Rect
import android.graphics.RectF
import android.graphics.Typeface
import android.os.SystemClock
import android.text.Layout
import android.text.StaticLayout
import android.text.TextPaint
import android.view.KeyEvent
import android.view.MotionEvent
import android.view.View
import com.logie.brink.engine.AreaMap
import com.logie.brink.engine.Condition
import com.logie.brink.engine.Game
import com.logie.brink.engine.ItemType
import com.logie.brink.engine.MapHouse
import com.logie.brink.engine.MapScale
import com.logie.brink.engine.Trip
import com.logie.brink.engine.Vec2
import kotlin.math.PI
import kotlin.math.exp
import kotlin.math.hypot
import kotlin.math.min
import kotlin.math.sin

/**
 * The status screen: who you are and how you are doing, what you hold, what is equipped,
 * and tabs for files and the house map. Laid out on a 1440x1080 design grid scaled to fit.
 */
class StatusView(context: Context, private val game: Game, private val onGo: (MapHouse) -> Unit = {}, private val onExit: () -> Unit) : View(context) {
    private enum class Tab { FILE, MAP, ITEM, EXIT }
    private var tab = Tab.ITEM
    private var selected = -1          // inventory slot
    private var combining = false      // waiting for the second item
    private var message = ""
    private var openFile = -1
    private var areaView = true        // MAP tab: neighbourhood (true) or house rooms (false)
    private val areaBitmap: Bitmap? = try {
        context.assets.open(AreaMap.IMAGE).use { BitmapFactory.decodeStream(it) }
    } catch (e: java.io.IOException) { null }
    private val pixel = Paint().apply { isFilterBitmap = false }

    private val m = android.graphics.Matrix()
    private val inv = android.graphics.Matrix()
    private var downX = 0f
    private var downY = 0f

    private val fill = Paint(Paint.ANTI_ALIAS_FLAG)
    private val line = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; strokeCap = Paint.Cap.ROUND; strokeJoin = Paint.Join.ROUND }
    private val text = TextPaint(Paint.ANTI_ALIAS_FLAG).apply { typeface = Ui.type }
    private val bold = TextPaint(Paint.ANTI_ALIAS_FLAG).apply { typeface = Ui.typeBold }
    private val path = Path()

    // ---- design-grid rectangles ----
    private val rPlayer = RectF(35f, 40f, 240f, 320f)
    private val rCond = RectF(272f, 102f, 716f, 320f)
    private val rTabs = RectF(490f, 40f, 1396f, 95f)
    private val rEquip = RectF(728f, 102f, 1160f, 288f)
    private val rEquipIcon = RectF(1172f, 102f, 1396f, 288f)
    private val rInv = RectF(992f, 300f, 1396f, 910f)
    private val rMsg = RectF(35f, 782f, 982f, 1055f)
    private val rMain = RectF(35f, 340f, 975f, 765f)
    private val rWide = RectF(35f, 340f, 1396f, 1055f)   // FILE and MAP use the whole lower area

    private fun tabRect(i: Int) = RectF(rTabs.left + rTabs.width() / 4 * i, rTabs.top, rTabs.left + rTabs.width() / 4 * (i + 1), rTabs.bottom)
    private fun slotRect(i: Int): RectF {
        val pad = 14f; val w = (rInv.width() - pad * 2) / 4; val h = (rInv.height() - pad * 2) / 6
        val x = rInv.left + pad + (i % 4) * w; val y = rInv.top + pad + (i / 4) * h
        return RectF(x, y, x + w, y + h)
    }

    private class Command(val label: String, val rect: RectF, val run: () -> Unit)
    private fun commands(): List<Command> {
        val item = game.inventory.slots.getOrNull(selected) ?: return emptyList()
        val out = ArrayList<Pair<String, () -> Unit>>()
        out.add("USE" to { message = onUse?.invoke(selected, item) ?: game.use(selected); if (game.inventory.slots[selected] == null) selected = -1 })
        if (item.equippable) out.add((if (game.inventory.equippedSlot == selected) "UNEQUIP" else "EQUIP") to {
            game.inventory.toggleEquip(selected)
            message = if (game.inventory.equippedSlot == selected) "Equipped the ${item.name}." else "Put the ${item.name} away."
        })
        out.add("COMBINE" to { combining = true; message = "Combine the ${item.name} with what?" })
        out.add("CHECK" to { message = com.logie.brink.engine.Holdings.check(item) })
        return out.mapIndexed { i, (label, run) ->
            Command(label, RectF(rMain.right - 330f, rMain.top + 20f + i * 92f, rMain.right - 30f, rMain.top + 96f + i * 92f), run)
        }
    }

    // ---- the neighbourhood map: the house under the finger, its card and the walk planned to it ----
    private var selHouse: MapHouse? = null
    private var preview: Trip? = null        // the walk to the selected house, before it is planned
    private val painter = PlanPainter()
    private val cardW = 480f
    private val mapMatrix = android.graphics.Matrix()

    /** The card of the selected house sits on the side of the map away from it. */
    private fun cardRect(): RectF? {
        val h = selHouse ?: return null
        val b = mapBox; val sx = b.centerX() + (h.cx - mapCx) * mapScale()
        return if (sx > b.centerX()) RectF(b.left + 16f, b.top + 16f, b.left + 16f + cardW, b.bottom - 16f)
        else RectF(b.right - 16f - cardW, b.top + 16f, b.right - 16f, b.bottom - 16f)
    }
    private fun tripButton(card: RectF) = RectF(card.left + 34f, card.bottom - 104f, card.right - 34f, card.bottom - 34f)
    /** Once a trip is planned its button splits in two: GO and CANCEL. */
    private fun goButton(card: RectF) = RectF(card.left + 34f, card.bottom - 104f, card.centerX() - 8f, card.bottom - 34f)
    private fun cancelButton(card: RectF) = RectF(card.centerX() + 8f, card.bottom - 104f, card.right - 34f, card.bottom - 34f)

    private fun tapMap(x: Float, y: Float) {
        val card = cardRect(); val h = selHouse
        if (card != null && h != null && card.contains(x, y)) {
            if (!h.base) {
                if (game.trip?.house === h) {
                    if (goButton(card).contains(x, y)) onGo(h)
                    else if (cancelButton(card).contains(x, y)) { game.cancelTrip(); message = "" }
                } else if (tripButton(card).contains(x, y)) {
                    if (!game.planTrip(h)) message = "There is no way there."
                }
            }
            return
        }
        val b = mapBox; if (!b.contains(x, y)) return
        val k = mapScale()
        // a placed camera's dot comes before the roof it sits by
        val cams = game.cams.placed
        cams.indexOfFirst { hypot(b.centerX() + (it.x - mapCx) * k - x, b.centerY() + (it.y - mapCy) * k - y) < 26f }.takeIf { it >= 0 }?.let { onCamera?.invoke(it); return }
        val hit = game.neighborhood.houseAt(Vec2(mapCx + (x - b.centerX()) / k, mapCy + (y - b.centerY()) / k))
        selHouse = hit
        preview = hit?.takeIf { !it.base }?.let { game.neighborhood.tripTo(it) }
        message = ""
    }

    private fun mapModeRect(i: Int) = RectF(rWide.right - 520f + i * 250f, rWide.top + 22f, rWide.right - 290f + i * 250f, rWide.top + 82f)

    private fun fileRect(i: Int) = RectF(rWide.left + 24f, rWide.top + 24f + i * 92f, rWide.left + 430f, rWide.top + 100f + i * 92f)

    // Schematic floor plan: room id -> centre on the design grid.
    private val plan = mapOf(
        "kitchen" to (330f to 470f), "game" to (330f to 690f), "living" to (640f to 580f),
        "office" to (520f to 880f), "workshop" to (760f to 960f), "bathroom" to (790f to 780f),
        "laundry" to (900f to 485f), "bedroom" to (1090f to 600f), "master_bath" to (1250f to 485f),
        "closet" to (1250f to 780f),
    )

    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
        m.setRectToRect(RectF(0f, 0f, 1440f, 1080f), RectF(0f, 0f, w.toFloat(), h.toFloat()), android.graphics.Matrix.ScaleToFit.CENTER)
        m.invert(inv)
    }

    /** Called each time the screen is opened. */
    fun reset() { tab = Tab.ITEM; selected = -1; combining = false; message = ""; openFile = -1; invalidate() }

    // ---- area map view: zoom (1 = whole map fits) and the map pixel at the centre of the box ----
    private var mapZoom = 1f
    private var mapCx = AreaMap.WIDTH / 2f
    private var mapCy = AreaMap.HEIGHT / 2f
    private var mapDrag = false        // this gesture started on the map
    private var moved = false          // ... and went far enough to count as a pan, not a tap
    private var lastX = 0f
    private var lastY = 0f
    private val mapBox get() = RectF(rWide.left + 30f, rWide.top + 96f, rWide.right - 30f, rWide.bottom - 30f)
    /** Design units per map pixel at the current zoom. */
    private fun mapScale(): Float { val b = mapBox; return min(b.width() / AreaMap.WIDTH, b.height() / AreaMap.HEIGHT) * mapZoom }

    /** Keeps the map over the box: no empty margin while it is larger than the box, centred while smaller. */
    private fun clampMap() {
        mapZoom = mapZoom.coerceIn(1f, MAP_MAX_ZOOM)
        val b = mapBox; val k = mapScale()
        val hw = b.width() / k / 2; val hh = b.height() / k / 2
        mapCx = if (hw * 2 >= AreaMap.WIDTH) AreaMap.WIDTH / 2f else mapCx.coerceIn(hw, AreaMap.WIDTH - hw)
        mapCy = if (hh * 2 >= AreaMap.HEIGHT) AreaMap.HEIGHT / 2f else mapCy.coerceIn(hh, AreaMap.HEIGHT - hh)
    }

    private val pinch = android.view.ScaleGestureDetector(context, object : android.view.ScaleGestureDetector.SimpleOnScaleGestureListener() {
        override fun onScale(d: android.view.ScaleGestureDetector): Boolean {
            if (!mapDrag) return false
            // Zoom about the fingers: the map pixel under the focus stays under it.
            val f = floatArrayOf(d.focusX, d.focusY); inv.mapPoints(f)
            val b = mapBox; val k0 = mapScale()
            val px = mapCx + (f[0] - b.centerX()) / k0; val py = mapCy + (f[1] - b.centerY()) / k0
            mapZoom = (mapZoom * d.scaleFactor).coerceIn(1f, MAP_MAX_ZOOM)
            val k1 = mapScale()
            mapCx = px - (f[0] - b.centerX()) / k1; mapCy = py - (f[1] - b.centerY()) / k1
            clampMap(); moved = true; invalidate()
            return true
        }
    })

    // Back does what EXIT does, here and when the bag is opened in a house
    init { isFocusable = true; isFocusableInTouchMode = true }
    override fun onAttachedToWindow() { super.onAttachedToWindow(); requestFocus() }
    override fun onKeyDown(keyCode: Int, event: KeyEvent): Boolean = keyCode == KeyEvent.KEYCODE_BACK || super.onKeyDown(keyCode, event)
    override fun onKeyUp(keyCode: Int, event: KeyEvent): Boolean {
        if (keyCode != KeyEvent.KEYCODE_BACK) return super.onKeyUp(keyCode, event)
        onExit(); return true
    }

    override fun onTouchEvent(e: MotionEvent): Boolean {
        val p = floatArrayOf(e.x, e.y); inv.mapPoints(p)
        if (mapDrag || e.actionMasked == MotionEvent.ACTION_DOWN) pinch.onTouchEvent(e)
        when (e.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                downX = p[0]; downY = p[1]; lastX = p[0]; lastY = p[1]; moved = false
                mapDrag = tab == Tab.MAP && areaView && mapBox.contains(p[0], p[1])
            }
            MotionEvent.ACTION_MOVE -> if (mapDrag && e.pointerCount == 1 && !pinch.isInProgress) {
                if (hypot(p[0] - downX, p[1] - downY) > 20f) moved = true
                if (moved) { val k = mapScale(); mapCx -= (p[0] - lastX) / k; mapCy -= (p[1] - lastY) / k; clampMap(); invalidate() }
                lastX = p[0]; lastY = p[1]
            }
            // A finger lifted from a pinch: carry on panning from the one that is left.
            MotionEvent.ACTION_POINTER_UP -> {
                val keep = if (e.actionIndex == 0) 1 else 0
                val q = floatArrayOf(e.getX(keep), e.getY(keep)); inv.mapPoints(q); lastX = q[0]; lastY = q[1]
            }
            MotionEvent.ACTION_UP -> { if (!moved && hypot(p[0] - downX, p[1] - downY) < 60f) tap(p[0], p[1]); mapDrag = false }
            MotionEvent.ACTION_CANCEL -> mapDrag = false
        }
        return true
    }

    /** Opens the character sheet (a tap on the player's panel). */
    var onStats: (() -> Unit)? = null
    /** Asked first when USE is tapped on the thing in a slot: the line to show when it was dealt with here, or null to use it the ordinary way. */
    var onUse: ((slot: Int, item: ItemType) -> String?)? = null
    /** Opened away from the base, only the bag is there: no files, no map. */
    var itemsOnly = false
    /** A tap on a placed camera's dot on the map: its place in the game's list. */
    var onCamera: ((Int) -> Unit)? = null
    /** Shows [line] in the message box (something asked for through [onUse] has been settled). */
    fun say(line: String) { message = line; if (game.inventory.slots.getOrNull(selected) == null) selected = -1; invalidate() }

    private fun tap(x: Float, y: Float) {
        if (rPlayer.contains(x, y)) { onStats?.invoke(); return }
        for (i in 0..3) if (tabRect(i).contains(x, y)) {
            val t = Tab.values()[i]
            if (t == Tab.EXIT) { onExit(); return }
            if (itemsOnly && t != Tab.ITEM) return
            tab = t; combining = false; message = ""; openFile = -1; if (t != Tab.ITEM) selected = -1
            return
        }
        when (tab) {
            Tab.ITEM -> tapItems(x, y)
            Tab.FILE -> for (i in game.files.indices) if (fileRect(i).contains(x, y)) openFile = i
            Tab.MAP -> if (mapModeRect(0).contains(x, y)) areaView = true else if (mapModeRect(1).contains(x, y)) areaView = false
                       else if (areaView) tapMap(x, y)
            else -> {}
        }
    }

    private fun tapItems(x: Float, y: Float) {
        val bag = game.inventory
        if (!combining) for (c in commands()) if (c.rect.contains(x, y)) { c.run(); return }
        if ((rEquip.contains(x, y) || rEquipIcon.contains(x, y)) && bag.equipped != null) {
            message = "Put the ${bag.equipped!!.name} away."; bag.unequip(); return
        }
        for (i in 0 until bag.capacity) if (slotRect(i).contains(x, y)) {
            val item = bag.slots[i]
            if (combining) {
                val first = bag.slots[selected]
                val made = if (item != null) bag.combine(selected, i) else null
                message = when {
                    made != null -> "Made the ${made.name}."
                    item == null || i == selected -> "Nothing to combine."
                    else -> "The ${first?.name} and the ${item.name} do not go together."
                }
                combining = false
            } else if (item == null) { selected = -1; message = "" }
            else { selected = i; message = item.description }
            return
        }
        if (combining) { combining = false; message = "" }
    }

    override fun onDraw(canvas: Canvas) {
        canvas.drawColor(BG)
        canvas.save(); canvas.concat(m)
        drawPlayer(canvas); drawCondition(canvas); drawTabs(canvas)
        when (tab) {
            Tab.ITEM, Tab.EXIT -> { drawEquip(canvas); drawInventory(canvas); drawCommands(canvas); drawMessage(canvas) }
            Tab.FILE -> { drawEquip(canvas); drawFiles(canvas) }
            Tab.MAP -> { drawEquip(canvas); drawMap(canvas) }
        }
        canvas.restore()
        postInvalidateOnAnimation()    // the heartbeat trace never stops
    }

    private fun panel(c: Canvas, r: RectF, inner: Int = SCREEN) {
        // a slate card: a soft shadow, a rounded body, a hairline edge and a short amber rule at its top left
        fill.color = 0x66000000; c.drawRoundRect(r.left, r.top + 6f, r.right, r.bottom + 6f, 22f, 22f, fill)
        fill.color = inner; c.drawRoundRect(r, 22f, 22f, fill)
        line.color = FRAME; line.strokeWidth = 2f; c.drawRoundRect(r, 22f, 22f, line)
        fill.color = FRAME_HI; c.drawRoundRect(r.left + 24f, r.top + 8f, r.left + 96f, r.top + 13f, 3f, 3f, fill)
    }

    private fun drawPlayer(c: Canvas) {
        panel(c, rPlayer)
        bold.textSize = 34f; bold.color = FG; bold.textAlign = Paint.Align.CENTER
        c.drawText(game.player.name, rPlayer.centerX(), rPlayer.top + 50f, bold)
        bold.textSize = 20f; bold.color = DIM
        c.drawText(game.player.let { if (it.points > 0) "LV ${it.level}  +${it.points} PTS" else if (it.toNext == 0) "LV ${it.level}  MAX" else "LV ${it.level}  NEXT ${it.toNext}" }, rPlayer.centerX(), rPlayer.top + 74f, bold)
        // their portrait, standing on the panel's floor, with the slate it is painted on above it
        val box = RectF(rPlayer.left + 22f, rPlayer.top + 78f, rPlayer.right - 22f, rPlayer.bottom - 22f)
        val side = min(box.width(), box.height())
        val pic = RectF(box.centerX() - side / 2f, box.bottom - side, box.centerX() + side / 2f, box.bottom)
        if (Portraits.of(context.assets, game.player.growth.id) != null) {
            fill.color = Ui.BG; c.drawRect(box, fill)
            Portraits.draw(c, context.assets, game.player.growth.id, pic)
            return
        }
        // without one, a plain head and shoulders
        val cx = rPlayer.centerX(); val top = rPlayer.top + 78f
        fill.color = PANEL_HI; c.drawRect(rPlayer.left + 22f, top, rPlayer.right - 22f, rPlayer.bottom - 22f, fill)
        fill.color = DIM
        c.drawCircle(cx, top + 70f, 42f, fill)
        path.reset(); path.moveTo(cx - 74f, rPlayer.bottom - 22f); path.quadTo(cx - 70f, top + 124f, cx, top + 120f)
        path.quadTo(cx + 70f, top + 124f, cx + 74f, rPlayer.bottom - 22f); path.close(); c.drawPath(path, fill)
    }

    private fun drawCondition(c: Canvas) {
        panel(c, rCond, FRAME)
        val scr = RectF(rCond.left + 30f, rCond.top + 16f, rCond.right - 30f, rCond.bottom - 58f)
        val cond = game.player.condition
        val color = when (cond) { Condition.FINE -> 0xFF35E04A.toInt(); Condition.CAUTION -> 0xFFE8C230.toInt(); Condition.DANGER -> 0xFFE8402E.toInt() }
        fill.color = 0xFF07120A.toInt(); c.drawRect(scr, fill)
        line.color = (color and 0x00FFFFFF) or 0x30000000; line.strokeWidth = 2f
        var gy = scr.top + 14f
        while (gy < scr.bottom) { c.drawLine(scr.left, gy, scr.right, gy, line); gy += 16f }
        // One heartbeat sweeps across the left of the screen; faster when hurt.
        val period = when (cond) { Condition.FINE -> 1.4f; Condition.CAUTION -> 1.0f; Condition.DANGER -> 0.65f }
        val t = (SystemClock.uptimeMillis() % (period * 1000f).toLong()) / (period * 1000f)
        val w = scr.width() * 0.55f; val mid = scr.centerY() + 8f
        path.reset()
        val steps = 90; val head = (t * steps).toInt()
        for (i in 0..head) {
            val u = i / steps.toFloat()
            val x = scr.left + 10f + u * w
            val y = mid - beat(u) * scr.height() * 0.38f
            if (i == 0) path.moveTo(x, y) else path.lineTo(x, y)
        }
        line.color = color; line.strokeWidth = 5f; c.drawPath(path, line)
        bold.textSize = 54f; bold.color = color; bold.textAlign = Paint.Align.RIGHT
        c.drawText(cond.name.lowercase().replaceFirstChar { it.uppercase() }, scr.right - 22f, scr.bottom - 20f, bold)
        bold.textSize = 30f; bold.color = DIM; bold.textAlign = Paint.Align.LEFT
        c.drawText("CONDITION", rCond.left + 34f, rCond.bottom - 18f, bold)
    }

    /** Heartbeat shape on 0..1: flat, a small bump, a sharp spike and dip, flat. */
    private fun beat(u: Float): Float {
        fun g(c: Float, w: Float) = exp(-((u - c) * (u - c)) / (2 * w * w))
        return 0.25f * g(0.30f, 0.03f) - 0.35f * g(0.42f, 0.015f) + 1.0f * g(0.48f, 0.018f) - 0.55f * g(0.56f, 0.018f)
    }

    private fun drawTabs(c: Canvas) {
        fill.color = FRAME; c.drawRect(rTabs, fill)
        bold.textSize = 40f; bold.textAlign = Paint.Align.CENTER
        for (i in 0..3) {
            val r = tabRect(i); val on = Tab.values()[i] == tab
            fill.color = if (on) PANEL_HI else SCREEN; c.drawRect(r.left + 6f, r.top + 6f, r.right - 6f, r.bottom - 6f, fill)
            bold.color = if (on) FG else DIM
            c.drawText(Tab.values()[i].name, r.centerX(), r.centerY() + 14f, bold)
        }
    }

    private fun drawEquip(c: Canvas) {
        panel(c, rEquip); panel(c, rEquipIcon)
        bold.textSize = 26f; bold.color = DIM; bold.textAlign = Paint.Align.LEFT
        c.drawText("EQUIP", rEquip.left + 30f, rEquip.top + 52f, bold)
        val item = game.inventory.equipped
        text.textSize = 34f; text.textAlign = Paint.Align.LEFT; text.color = if (item != null) FG else FAINT
        c.drawText(item?.name ?: "Nothing", rEquip.left + 30f, rEquip.centerY() + 30f, text)
        if (item != null) drawIcon(c, item, RectF(rEquipIcon.left + 40f, rEquipIcon.top + 26f, rEquipIcon.right - 40f, rEquipIcon.bottom - 26f), fill, line)
    }

    private fun drawInventory(c: Canvas) {
        panel(c, rInv)
        val bag = game.inventory
        // slots whoever is out cannot fill: the last empty ones, crossed out
        val shut = (0 until bag.capacity).filter { bag.slots[it] == null }.takeLast((bag.capacity - game.carry).coerceAtLeast(0)).toSet()
        for (i in 0 until bag.capacity) {
            val r = slotRect(i); val item = bag.slots[i]
            line.color = FRAME; line.strokeWidth = 2f; c.drawRect(r, line)
            if (i in shut) { fill.color = 0x66000000; c.drawRect(r, fill); line.color = FRAME; c.drawLine(r.left, r.top, r.right, r.bottom, line); c.drawLine(r.right, r.top, r.left, r.bottom, line) }
            if (i == selected) { fill.color = if (combining) 0xFF3A3420.toInt() else PANEL_HI; c.drawRect(r, fill) }
            if (item != null) {
                drawIcon(c, item, RectF(r.left + 14f, r.top + 8f, r.right - 14f, r.bottom - 26f), fill, line)
                text.textSize = 13f; text.color = FG; text.textAlign = Paint.Align.CENTER
                c.drawText(if (item.name.length > 11) item.name.take(10) + "." else item.name, r.centerX(), r.bottom - 8f, text)
                if (bag.equippedSlot == i) { bold.textSize = 18f; bold.color = 0xFF35E04A.toInt(); bold.textAlign = Paint.Align.LEFT; c.drawText("E", r.left + 6f, r.top + 20f, bold) }
            }
            if (i == selected) { line.color = FG; line.strokeWidth = 4f; c.drawRect(r, line) }
        }
    }

    private val sprites = HashMap<String, Bitmap?>()
    private val spritePaint = Paint().apply { isFilterBitmap = false }
    private val spriteSrc = Rect(); private val spriteDst = RectF()

    private fun sprite(name: String): Bitmap? = sprites.getOrPut(name) {
        try { context.assets.open("items/$name.png").use { BitmapFactory.decodeStream(it) } } catch (e: java.io.IOException) { null }
    }

    /** Draws the item's pixel sprite scaled to fit [r], or its vector icon when it has none. */
    private fun drawIcon(c: Canvas, item: ItemType, r: RectF, fill: Paint, line: Paint) {
        val bmp = item.sprite?.let { sprite(it) }
        if (bmp == null) { ItemIcons.draw(c, item.id, r, fill, line); return }
        val k = min(r.width() / bmp.width, r.height() / bmp.height)
        val w = bmp.width * k; val h = bmp.height * k
        spriteSrc.set(0, 0, bmp.width, bmp.height)
        spriteDst.set(r.centerX() - w / 2, r.centerY() - h / 2, r.centerX() + w / 2, r.centerY() + h / 2)
        c.drawBitmap(bmp, spriteSrc, spriteDst, spritePaint)
    }

    private fun short(item: ItemType) = if (item.name.length > 14) item.name.take(13) + "." else item.name

    private fun drawCommands(c: Canvas) {
        if (combining) return
        bold.textSize = 34f; bold.textAlign = Paint.Align.CENTER
        for (cmd in commands()) {
            fill.color = FRAME; c.drawRect(cmd.rect, fill)
            fill.color = SCREEN; c.drawRect(cmd.rect.left + 6f, cmd.rect.top + 6f, cmd.rect.right - 6f, cmd.rect.bottom - 6f, fill)
            bold.color = FG; c.drawText(cmd.label, cmd.rect.centerX(), cmd.rect.centerY() + 12f, bold)
        }
    }

    private fun paragraph(c: Canvas, s: String, r: RectF, size: Float) {
        text.textSize = size; text.color = FG; text.textAlign = Paint.Align.LEFT
        val layout = StaticLayout.Builder.obtain(s, 0, s.length, text, r.width().toInt())
            .setAlignment(Layout.Alignment.ALIGN_NORMAL).setLineSpacing(0f, 1.25f).build()
        c.save(); c.clipRect(r); c.translate(r.left, r.top); layout.draw(c); c.restore()
    }

    private fun drawMessage(c: Canvas) {
        panel(c, rMsg, 0xFF0D0C14.toInt())
        val item = game.inventory.slots.getOrNull(selected)
        if (item != null) { bold.textSize = 32f; bold.color = FG; bold.textAlign = Paint.Align.LEFT; c.drawText(item.name, rMsg.left + 40f, rMsg.top + 62f, bold) }
        val body = message.ifEmpty { if (item == null) "Select an item." else item.description }
        paragraph(c, body, RectF(rMsg.left + 40f, rMsg.top + 86f, rMsg.right - 40f, rMsg.bottom - 24f), 30f)
    }

    private fun drawFiles(c: Canvas) {
        panel(c, rWide, 0xFF0D0C14.toInt())
        bold.textSize = 30f; bold.textAlign = Paint.Align.LEFT
        game.files.forEachIndexed { i, f ->
            val r = fileRect(i); val on = i == openFile
            fill.color = if (on) PANEL_HI else SCREEN; c.drawRect(r, fill)
            bold.color = if (on) FG else DIM; c.drawText(f.title, r.left + 22f, r.centerY() + 11f, bold)
        }
        val f = game.files.getOrNull(openFile)
        paragraph(c, f?.text ?: "Select a file to read.", RectF(rWide.left + 480f, rWide.top + 40f, rWide.right - 50f, rWide.bottom - 40f), 32f)
    }

    private fun drawMap(c: Canvas) {
        panel(c, rWide, 0xFF0D0C14.toInt())
        bold.textSize = 28f; bold.textAlign = Paint.Align.CENTER
        for (i in 0..1) {
            val r = mapModeRect(i); val on = (i == 0) == areaView
            fill.color = if (on) PANEL_HI else SCREEN; c.drawRect(r, fill)
            bold.color = if (on) FG else DIM; c.drawText(if (i == 0) "AREA" else "HOUSE", r.centerX(), r.centerY() + 10f, bold)
        }
        if (areaView) drawArea(c) else drawHouse(c)
    }

    /** The neighbourhood from above (drag to pan, pinch to zoom): every house drawn as an auto-map plan over its
     *  roof, the base tinted green, a tap on a house for its card, and the planned walk as a dashed line. */
    private fun drawArea(c: Canvas) {
        bold.textSize = 26f; bold.color = DIM; bold.textAlign = Paint.Align.LEFT
        c.drawText("NEIGHBOURHOOD", rWide.left + 40f, rWide.top + 62f, bold)
        game.trip?.let {
            bold.color = ROUTE; bold.textSize = 24f
            c.drawText("TRIP: HOUSE ${it.house.number}  ${it.metres.toInt()} m  ${it.duration}", rWide.left + 360f, rWide.top + 62f, bold)
        }
        val bmp = areaBitmap ?: return
        clampMap()
        val box = mapBox; val k = mapScale()
        val x0 = box.centerX() - mapCx * k; val y0 = box.centerY() - mapCy * k
        c.save(); c.clipRect(box)
        c.drawBitmap(bmp, null, RectF(x0, y0, x0 + AreaMap.WIDTH * k, y0 + AreaMap.HEIGHT * k), pixel)
        fill.color = 0x73000000; c.drawRect(box, fill)                         // dim the photograph so the lines read
        // the plans, each on its own roof, turned to face the street it faces
        val hood = game.neighborhood
        val unit = k / MapScale.METRES_PER_PIXEL
        for (h in hood.houses) {
            val sx = x0 + h.cx * k; val sy = y0 + h.cy * k; val reach = hypot(h.roofW, h.roofD) * k / 2
            if (sx + reach < box.left || sx - reach > box.right || sy + reach < box.top || sy - reach > box.bottom) continue
            val plan = hood.plan(h) ?: continue
            mapMatrix.setValues(floatArrayOf(
                h.right.x * unit, h.front.x * unit, sx - (h.right.x * plan.width / 2 + h.front.x * plan.depth / 2) * unit,
                h.right.y * unit, h.front.y * unit, sy - (h.right.y * plan.width / 2 + h.front.y * plan.depth / 2) * unit,
                0f, 0f, 1f))
            c.save(); c.concat(mapMatrix)
            painter.draw(c, plan, unit, detail = k >= 2.6f, labels = k >= 4.5f, alpha = if (h === selHouse) 255 else 215)
            c.restore()
        }
        path.reset()
        AreaMap.baseLot.forEachIndexed { i, p -> if (i == 0) path.moveTo(x0 + p.x * k, y0 + p.y * k) else path.lineTo(x0 + p.x * k, y0 + p.y * k) }
        path.close()
        fill.color = 0x5535E04A; c.drawPath(path, fill)
        // the selected house
        selHouse?.let { h ->
            path.reset()
            for ((i, s) in listOf(-1 to -1, 1 to -1, 1 to 1, -1 to 1).withIndex()) {
                val a = s.first * h.roofW / 2; val b2 = s.second * h.roofD / 2
                val px = x0 + (h.cx + h.right.x * a + h.front.x * b2) * k; val py = y0 + (h.cy + h.right.y * a + h.front.y * b2) * k
                if (i == 0) path.moveTo(px, py) else path.lineTo(px, py)
            }
            path.close()
            fill.color = if (h.base) 0x5535E04A else 0x33FFD27A; c.drawPath(path, fill)
            line.color = if (h.base) 0xFF35E04A.toInt() else 0xFFFFD27A.toInt(); line.strokeWidth = 3f; line.pathEffect = null; c.drawPath(path, line)
        }
        // the walk: the planned one bright and marching, or a pale preview of the selected house's
        val shown = game.trip ?: preview?.takeIf { selHouse === it.house }
        if (shown != null) {
            path.reset()
            shown.route.forEachIndexed { i, p -> if (i == 0) path.moveTo(x0 + p.x * k, y0 + p.y * k) else path.lineTo(x0 + p.x * k, y0 + p.y * k) }
            val planned = shown === game.trip
            line.color = if (planned) ROUTE else 0x99FFFFFF.toInt(); line.strokeWidth = if (planned) 5f else 3f
            line.pathEffect = DashPathEffect(floatArrayOf(16f, 12f), -(SystemClock.uptimeMillis() / 25 % 28).toFloat())
            c.drawPath(path, line); line.pathEffect = null
            val end = shown.route.last()
            fill.color = if (planned) ROUTE else 0xCCFFFFFF.toInt(); c.drawCircle(x0 + end.x * k, y0 + end.y * k, 9f, fill)
        }
        // the cameras put up out there: a teal dot each, ringed, with its name once zoomed in
        for (cam in game.cams.placed) {
            val px = x0 + cam.x * k; val py = y0 + cam.y * k
            fill.color = 0xFF3FC8B4.toInt(); c.drawCircle(px, py, 8f, fill)
            line.color = 0xFFEDF1F4.toInt(); line.strokeWidth = 2f; line.pathEffect = null; c.drawCircle(px, py, 12f, line)
            if (k >= 1.6f) { text.textAlign = Paint.Align.LEFT; text.color = 0xFF3FC8B4.toInt(); text.textSize = 20f; c.drawText(cam.name, px + 18f, py + 7f, text) }
        }
        c.restore()
        drawCard(c)
    }

    /** The selected house: its number, size, floor plan and the button that plans the walk. */
    private fun drawCard(c: Canvas) {
        val h = selHouse ?: return; val card = cardRect() ?: return
        fill.color = 0xF0100E1E.toInt(); c.drawRect(card, fill)
        line.color = FRAME_HI; line.strokeWidth = 3f; c.drawRect(card, line)
        bold.textAlign = Paint.Align.LEFT; bold.color = FG; bold.textSize = 34f
        c.drawText(if (h.base) "YOUR BASE" else "HOUSE ${h.number}", card.left + 34f, card.top + 62f, bold)
        val plan = game.neighborhood.plan(h)
        text.textAlign = Paint.Align.LEFT; text.color = DIM; text.textSize = 25f
        c.drawText(if (plan != null) plan.summary else "${game.house.rooms.size} rooms", card.left + 34f, card.top + 102f, text)
        val trip = game.trip?.takeIf { it.house === h } ?: preview?.takeIf { it.house === h }
        if (!h.base && game.cams.flareAt(h) != null) { text.textAlign = Paint.Align.RIGHT; text.color = 0xFFE07070.toInt(); text.textSize = 22f
            c.drawText("A flare went up from here", card.right - 34f, card.top + 102f, text); text.textAlign = Paint.Align.LEFT; text.textSize = 25f }
        if (!h.base) {
            text.color = if (trip != null) 0xFFF2B544.toInt() else 0xFFE07070.toInt()
            c.drawText(if (trip != null) "${trip.metres.toInt()} m   ${trip.duration} on foot" else "No way there from here", card.left + 34f, card.top + 140f, text)
        }
        if (!h.base) {
            val q = game.neighborhood.quest(h); val done = game.neighborhood.questDone(h)
            if (q != null) { text.textAlign = Paint.Align.RIGHT; text.color = if (done) DIM else 0xFFF2B544.toInt(); text.textSize = 22f
                c.drawText(if (done) "Done: ${q.label.lowercase()}" else "! ${q.label}", card.right - 34f, card.top + 62f, text); text.textAlign = Paint.Align.LEFT; text.textSize = 25f }
        }
        val area = RectF(card.left + 30f, card.top + 168f, card.right - 30f, card.bottom - 124f)
        fill.color = 0xFF07060D.toInt(); c.drawRect(area, fill)
        if (plan != null) {
            val unit = min((area.width() - 36f) / plan.width, (area.height() - 36f) / plan.depth)
            c.save(); c.translate(area.centerX() - plan.width * unit / 2, area.centerY() - plan.depth * unit / 2); c.scale(unit, unit)
            painter.draw(c, plan, unit, detail = true, labels = true)
            c.restore()
            text.textAlign = Paint.Align.CENTER; text.color = FAINT; text.textSize = 20f
            c.drawText("STREET", area.centerX(), area.bottom - 8f, text)
        } else {
            text.textAlign = Paint.Align.CENTER; text.color = DIM; text.textSize = 26f
            c.drawText("Where you are staying.", area.centerX(), area.centerY(), text)
        }
        if (!h.base) {
            val planned = game.trip?.house === h; val ok = trip != null
            bold.textAlign = Paint.Align.CENTER; bold.textSize = 30f
            if (planned) {
                val g = goButton(card); val x = cancelButton(card)
                fill.color = 0xFF4A2A1C.toInt(); c.drawRect(g, fill); line.color = ROUTE; line.strokeWidth = 3f; c.drawRect(g, line)
                bold.color = FG; c.drawText("GO", g.centerX(), g.centerY() + 11f, bold)
                fill.color = SCREEN; c.drawRect(x, fill); line.color = FAINT; c.drawRect(x, line)
                bold.color = DIM; c.drawText("CANCEL", x.centerX(), x.centerY() + 11f, bold)
            } else {
                val r = tripButton(card)
                fill.color = if (ok) PANEL_HI else SCREEN; c.drawRect(r, fill)
                line.color = if (ok) ROUTE else FAINT; line.strokeWidth = 3f; c.drawRect(r, line)
                bold.color = if (ok) FG else FAINT; c.drawText("PLAN TRIP", r.centerX(), r.centerY() + 11f, bold)
            }
        }
        if (message.isNotEmpty()) { text.textAlign = Paint.Align.CENTER; text.color = 0xFFE07070.toInt(); text.textSize = 22f; c.drawText(message, card.centerX(), card.bottom - 12f, text) }
    }

    private fun drawHouse(c: Canvas) {
        val here = game.walk.room
        line.color = DIM; line.strokeWidth = 5f
        for (r in game.house.rooms) for (d in r.doors) if (r.id < d.id) {
            val a = plan.getValue(r.id); val b = plan.getValue(d.id); c.drawLine(a.first, a.second, b.first, b.second, line)
        }
        text.textSize = 24f; text.textAlign = Paint.Align.CENTER
        val blink = SystemClock.uptimeMillis() / 400 % 2 == 0L
        for (r in game.house.rooms) {
            val (x, y) = plan.getValue(r.id); val box = RectF(x - 105f, y - 36f, x + 105f, y + 36f)
            val on = r === here
            fill.color = if (on) (if (blink) 0xFF1E5A2A.toInt() else 0xFF17401F.toInt()) else SCREEN; c.drawRect(box, fill)
            line.color = if (on) 0xFF35E04A.toInt() else FRAME_HI; line.strokeWidth = 3f; c.drawRect(box, line)
            text.color = if (on) FG else DIM; c.drawText(r.name, x, y + 9f, text)
        }
        bold.textSize = 26f; bold.color = DIM; bold.textAlign = Paint.Align.LEFT
        c.drawText("YOU ARE IN: ${here.name.uppercase()}", rWide.left + 40f, rWide.top + 56f, bold)
    }

    private companion object {
        const val MAP_MAX_ZOOM = 8f
        const val ROUTE = 0xFFFF9A3C.toInt()
        const val BG = 0xFF0C1116.toInt()
        const val FG = 0xFFEDF1F4.toInt()
        const val DIM = 0xFF93A1AD.toInt()
        const val FAINT = 0xFF55626D.toInt()
        const val FRAME = 0xFF2A3540.toInt()
        const val FRAME_HI = 0xFFF2B544.toInt()
        const val SCREEN = 0xFF121920.toInt()
        const val PANEL_HI = 0xFF22394A.toInt()
    }
}

/** Small vector pictures of the items, so no bitmap art is needed. */
object ItemIcons {
    fun draw(c: Canvas, id: String, r: RectF, fill: Paint, line: Paint) {
        val s = min(r.width(), r.height()); val cx = r.centerX(); val cy = r.centerY()
        fun box(x0: Float, y0: Float, x1: Float, y1: Float, color: Long) {
            fill.color = color.toInt(); c.drawRoundRect(cx + x0 * s, cy + y0 * s, cx + x1 * s, cy + y1 * s, s * 0.04f, s * 0.04f, fill)
        }
        c.save()
        when (id) {
            "knife" -> { c.rotate(-35f, cx, cy)
                val p = Path().apply { moveTo(cx - 0.05f * s, cy - 0.07f * s); lineTo(cx + 0.5f * s, cy - 0.02f * s); lineTo(cx - 0.05f * s, cy + 0.07f * s); close() }
                fill.color = 0xFFC9CCD6.toInt(); c.drawPath(p, fill); box(-0.45f, -0.06f, -0.05f, 0.06f, 0xFF5A3A28) }
            "flashlight", "flashlight_lit" -> { c.rotate(-25f, cx, cy)
                box(-0.45f, -0.09f, 0.15f, 0.09f, 0xFF30323C); box(0.15f, -0.16f, 0.38f, 0.16f, 0xFF50535F)
                box(0.38f, -0.14f, 0.44f, 0.14f, if (id == "flashlight_lit") 0xFFFFE680 else 0xFF8A8D99)
                if (id == "flashlight_lit") { fill.color = 0x55FFE680; c.drawCircle(cx + 0.5f * s, cy, 0.2f * s, fill) } }
            "antiseptic" -> { box(-0.17f, -0.2f, 0.17f, 0.42f, 0xFF7A4A22); box(-0.08f, -0.4f, 0.08f, -0.2f, 0xFFE0E0E0); box(-0.17f, 0f, 0.17f, 0.24f, 0xFFEDE8DA) }
            "first_aid" -> { box(-0.4f, -0.26f, 0.4f, 0.32f, 0xFFE9E4D6); box(-0.12f, -0.36f, 0.12f, -0.26f, 0xFF8A8D99)
                box(-0.06f, -0.14f, 0.06f, 0.2f, 0xFFD0342C); box(-0.17f, -0.03f, 0.17f, 0.09f, 0xFFD0342C) }
            "painkillers" -> { box(-0.18f, -0.2f, 0.18f, 0.42f, 0xFFD98A2B); box(-0.2f, -0.38f, 0.2f, -0.2f, 0xFFF2F2F2); box(-0.18f, 0f, 0.18f, 0.22f, 0xFFF2F2F2) }
            "house_key" -> { c.rotate(-40f, cx, cy)
                line.color = 0xFFC9A227.toInt(); line.strokeWidth = s * 0.07f; c.drawCircle(cx - 0.25f * s, cy, 0.14f * s, line)
                box(-0.11f, -0.035f, 0.45f, 0.035f, 0xFFC9A227); box(0.3f, 0f, 0.36f, 0.14f, 0xFFC9A227); box(0.4f, 0f, 0.45f, 0.11f, 0xFFC9A227) }
            else -> box(-0.25f, -0.25f, 0.25f, 0.25f, 0xFF93A1AD)
        }
        c.restore()
    }
}
