package com.logie.brink

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Rect
import android.graphics.RectF
import android.view.KeyEvent
import android.view.MotionEvent
import android.view.View
import com.logie.brink.engine.Game
import com.logie.brink.engine.ItemType
import com.logie.brink.engine.Player
import kotlin.math.min

/**
 * Before a trip: who goes, and what they take. The six of the party along the top (the first tapped leads, a second goes along to fight beside them), the bag's eight
 * slots under them and the base's stash under that; a tap on a thing moves it from one to the other. SWAP LEAD, in the
 * top-right while two are picked, puts the one going along in front, so anybody fit can lead. GO sets out with
 * the one picked, BACK calls it off.
 */
class LoadoutView(context: Context, private val game: Game, private val onGo: (lead: Player, second: Player?) -> Unit, private val onBack: () -> Unit) : View(context) {
    private val humans = ZombieSprites(context.assets, "humans", "humans.json")
    private var picked: Player? = game.player
    private var second: Player? = game.companion
    /** The bag's limit follows who is picked as it changes, so what does not fit goes back to the stash at once. */
    private fun apply() { picked?.let { game.lead(it, second) } }
    private val people = Array(game.party.size) { RectF() }
    private val bag = Array(game.inventory.capacity) { RectF() }
    private val stash = ArrayList<RectF>()
    private val goRect = RectF()
    private val backRect = RectF()
    private val swapRect = RectF()
    private var pressed: RectF? = null
    private var note = ""
    private var u = 1f
    private var left = 0f
    private var right = 0f
    private var bagY = 0f
    private var stashY = 0f
    private var stashFirst = 0
    private val text = Paint(Paint.ANTI_ALIAS_FLAG).apply { typeface = Ui.type }
    private val fill = Paint(Paint.ANTI_ALIAS_FLAG)
    private val pixels = Paint().apply { isFilterBitmap = false }
    private val src = Rect()
    private val dst = RectF()
    private val icons = HashMap<String, Bitmap?>()
    private fun icon(name: String): Bitmap? = icons.getOrPut(name) {
        try { context.assets.open("items/$name.png").use { BitmapFactory.decodeStream(it) } } catch (e: java.io.IOException) { null }
    }

    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
        u = min(w, h) / 22f
        val wide = w > h * 1.15f
        val cw = min(w - u * 1.6f, u * 40f); left = (w - cw) / 2f; right = left + cw
        val gap = u * 0.35f
        // the party: one row on a wide screen, two on an upright one
        val perRow = if (wide) 6 else 3
        val pw = (cw - gap * (perRow - 1)) / perRow; val ph = if (wide) u * 5.2f else u * 4.2f
        var y = u * 3.3f
        people.forEachIndexed { i, r -> val col = i % perRow; val row = i / perRow
            r.set(left + col * (pw + gap), y + row * (ph + gap), left + col * (pw + gap) + pw, y + row * (ph + gap) + ph) }
        y = people.last().bottom + u * 1.5f
        // the bag and the stash share a cell size: eight across, and small enough that a row of the stash still fits
        // above Back and GO under every row of the bag
        val bagRows = (bag.size + 7) / 8
        val fit = ((h - u * 3.6f) - (y + u * 1.2f) - bagRows * gap) / (bagRows + 1)
        val cell = minOf((cw - gap * 7) / 8f, u * 2.3f, fit)
        bagY = y
        bag.forEachIndexed { i, r -> r.set(left + (i % 8) * (cell + gap), y + (i / 8) * (cell + gap), left + (i % 8) * (cell + gap) + cell, y + (i / 8) * (cell + gap) + cell) }
        y += ((bag.size + 7) / 8) * (cell + gap) + u * 1.2f
        stashY = y
        val bottom = h - u * 3.6f
        val rows = (((bottom - y) + gap) / (cell + gap)).toInt().coerceAtLeast(1)
        stash.clear()
        for (i in 0 until rows * 8) { val col = i % 8; val row = i / 8
            stash.add(RectF(left + col * (cell + gap), y + row * (cell + gap), left + col * (cell + gap) + cell, y + row * (cell + gap) + cell)) }
        backRect.set(left, h - u * 3f, left + u * 7f, h - u * 0.9f)
        swapRect.set(right - u * 7f, u * 1.0f, right, u * 2.9f)
        goRect.set(right - u * 9f, h - u * 3f, right, h - u * 0.9f)
    }

    // Back does what < Back does: the trip is called off
    init { isFocusable = true; isFocusableInTouchMode = true }
    override fun onAttachedToWindow() { super.onAttachedToWindow(); requestFocus() }
    override fun onKeyDown(keyCode: Int, event: KeyEvent): Boolean = keyCode == KeyEvent.KEYCODE_BACK || super.onKeyDown(keyCode, event)
    override fun onKeyUp(keyCode: Int, event: KeyEvent): Boolean {
        if (keyCode != KeyEvent.KEYCODE_BACK) return super.onKeyUp(keyCode, event)
        onBack(); return true
    }

    private fun all() = people.asList() + bag.asList() + stash + listOfNotNull(goRect, backRect, swapRect.takeIf { second != null })

    override fun onTouchEvent(e: MotionEvent): Boolean {
        when (e.actionMasked) {
            MotionEvent.ACTION_DOWN -> { pressed = all().firstOrNull { it.contains(e.x, e.y) }; invalidate() }
            MotionEvent.ACTION_CANCEL -> { pressed = null; invalidate() }
            MotionEvent.ACTION_UP -> {
                val p = pressed; pressed = null; invalidate()
                if (p == null || !p.contains(e.x, e.y)) return true
                note = ""
                when {
                    p === goRect -> { val who = picked
                        if (who == null) note = "Pick who leads." else if (who.health <= 0) note = "${who.name} is in no state to go." else onGo(who, second) }
                    p === backRect -> onBack()
                    p === swapRect -> { val s = second; if (s != null) { second = picked; picked = s; apply(); note = "${s.name} leads." } }
                    people.indexOf(p) >= 0 -> { val who = game.party[people.indexOf(p)]
                        // a tap on somebody picked drops them; otherwise the first picked leads and the next goes with them
                        when {
                            who === picked -> { picked = second; second = null }
                            who === second -> second = null
                            who.health <= 0 -> note = "${who.name} is in no state to go."
                            picked == null -> picked = who
                            else -> second = who
                        }
                        apply() }
                    bag.indexOf(p) >= 0 -> game.unpack(bag.indexOf(p))
                    else -> { val k = stash.indexOf(p)
                        // the last cell pages through a stash too big to show at once
                        if (game.stash.size > stash.size && k == stash.size - 1) stashFirst += stash.size - 1
                        else if (stashFirst + k < game.stash.size && !game.pack(stashFirst + k)) note = "The bag is full." }
                }
                if (stashFirst >= game.stash.size) stashFirst = 0
            }
        }
        return true
    }

    override fun onDraw(c: Canvas) {
        c.drawColor(Ui.BG)
        text.textAlign = Paint.Align.LEFT; text.color = Ui.FG; text.textSize = u * 1.6f; text.typeface = Ui.title
        c.drawText("DAY ${game.camp.day}: WHO GOES?", left, u * 2.4f, text); text.typeface = Ui.type; text.color = Ui.DIM; text.textSize = u * 0.7f; text.textAlign = Paint.Align.RIGHT
        // with somebody going along, the hint gives way to the button that puts them in front
        if (second == null) c.drawText("FIRST LEADS, SECOND GOES ALONG", right, u * 2.4f, text)
        else { Ui.panel(c, swapRect, u, pressed === swapRect); text.textAlign = Paint.Align.CENTER; text.color = Ui.FG; text.textSize = u * 0.8f; text.typeface = Ui.typeBold
            c.drawText("SWAP LEAD", swapRect.centerX(), swapRect.centerY() + u * 0.28f, text) }
        text.textAlign = Paint.Align.LEFT; text.typeface = Ui.type
        game.party.forEachIndexed { i, p ->
            val r = people[i]; val on = p === picked || p === second
            Ui.panel(c, r, u, on || pressed === r)
            // head and shoulders on the left of the card
            val hs = min(r.height() - u * 0.6f, r.width() * 0.45f)
            dst.set(r.left + u * 0.3f, r.top + u * 0.3f, r.left + u * 0.3f + hs, r.top + u * 0.3f + hs)
            if (!Portraits.draw(c, context.assets, p.growth.id, dst)) {
                fill.color = 0xFF141B22.toInt(); c.drawRect(dst, fill)
                val body = humans.bodyPx("low"); humans.frame(0, false, 0f, src)
                val side = body * 0.38f; val cx = src.left + humans.anchorX; val topY = src.top + humans.anchorY - body * 1.03f
                src.set((cx - side / 2).toInt(), topY.toInt(), (cx + side / 2).toInt(), (topY + side).toInt())
                c.drawBitmap(humans.atlas(p.growth.id, "low"), src, dst, pixels)
            }
            val tx = dst.right + u * 0.4f; val room = r.right - tx - u * 0.3f
            text.textAlign = Paint.Align.LEFT; text.typeface = Ui.typeBold; text.color = if (on) Ui.PICK else Ui.FG
            fit(c, p.name, tx, r.top + u * 1.2f, u * 0.9f, room); text.typeface = Ui.type
            text.color = Ui.DIM; fit(c, "LV ${p.level}", tx, r.top + u * 2.2f, u * 0.7f, room)
            text.color = when { p.health * 3 < p.maxHealth -> Ui.DANGER; p.health * 3 < p.maxHealth * 2 -> Ui.GOLD; else -> Ui.DIM }
            fit(c, "HP ${p.health}/${p.maxHealth}", tx, r.top + u * 3.1f, u * 0.7f, room)
            if (on) { text.color = Ui.GOLD; fit(c, if (p === picked) "LEADS" else "GOES ALONG", tx, r.top + u * 4.0f, u * 0.65f, room) }
        }
        val inv = game.inventory
        text.textAlign = Paint.Align.LEFT; text.color = Ui.DIM; text.textSize = u * 0.8f
        c.drawText("BAG  ${inv.count}/${game.carry}   (STRENGTH DECIDES HOW MUCH)", left, bagY - u * 0.4f, text)
        // as many boxes are open as can be carried; the rest are shut
        var open = game.carry - inv.count
        bag.forEachIndexed { i, r ->
            if (inv.slots[i] != null) cell(c, r, inv.slots[i], inv.equippedSlot == i)
            else if (open > 0) { open--; cell(c, r, null, false) }
            else { fill.color = 0xFF0C0C0C.toInt(); c.drawRect(r, fill); text.textAlign = Paint.Align.CENTER; text.color = Ui.FAINT; c.drawText("X", r.centerX(), r.centerY() + u * 0.3f, text); text.textAlign = Paint.Align.LEFT; text.color = Ui.DIM }
        }
        val pages = game.stash.size > stash.size
        c.drawText("STASH  ${game.stash.size}" + if (pages) "   (LAST BOX: MORE)" else "", left, stashY - u * 0.4f, text)
        stash.forEachIndexed { i, r ->
            if (pages && i == stash.size - 1) { Ui.panel(c, r, u, pressed === r); text.textAlign = Paint.Align.CENTER; text.color = Ui.FG; c.drawText(">", r.centerX(), r.centerY() + u * 0.3f, text); text.textAlign = Paint.Align.LEFT }
            else cell(c, r, game.stash.getOrNull(stashFirst + i), false)
        }
        text.textAlign = Paint.Align.CENTER; text.color = Ui.GOLD; text.textSize = u * 0.8f
        c.drawText(note.ifEmpty { "TAP A THING TO MOVE IT" }.uppercase(), width / 2f, height - u * 1.7f, text)
        text.textAlign = Paint.Align.LEFT; text.textSize = u * 1.05f; text.color = if (pressed === backRect) Ui.FG else Ui.DIM
        c.drawText("< Back", backRect.left, backRect.centerY() + u * 0.38f, text)
        Ui.panel(c, goRect, u, pressed === goRect)
        text.textAlign = Paint.Align.CENTER; text.color = Ui.FG; text.typeface = Ui.typeBold
        c.drawText("GO", goRect.centerX(), goRect.centerY() + u * 0.38f, text); text.typeface = Ui.type
    }

    private fun cell(c: Canvas, r: RectF, item: ItemType?, equipped: Boolean) {
        Ui.panel(c, r, u, pressed === r && item != null)
        val bmp = item?.sprite?.let { icon(it) } ?: return
        val k = min(r.width() * 0.8f / bmp.width, r.height() * 0.8f / bmp.height)
        dst.set(r.centerX() - bmp.width * k / 2, r.centerY() - bmp.height * k / 2, r.centerX() + bmp.width * k / 2, r.centerY() + bmp.height * k / 2)
        c.drawBitmap(bmp, null, dst, pixels)
        if (equipped) { text.textAlign = Paint.Align.RIGHT; text.color = Ui.PICK; text.textSize = u * 0.6f; c.drawText("E", r.right - u * 0.25f, r.top + u * 0.75f, text); text.textAlign = Paint.Align.LEFT; text.textSize = u * 0.8f }
    }

    /** Draws [s] at [size], or smaller when it would not fit in [room]. */
    private fun fit(c: Canvas, s: String, x: Float, y: Float, size: Float, room: Float) {
        text.textSize = size; val w = text.measureText(s); if (w > room && w > 0f) text.textSize = size * room / w
        c.drawText(s, x, y, text)
    }
}
