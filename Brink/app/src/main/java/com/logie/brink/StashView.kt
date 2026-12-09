package com.logie.brink

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.RectF
import android.view.KeyEvent
import android.view.MotionEvent
import android.view.View
import com.logie.brink.engine.Game
import com.logie.brink.engine.ItemType
import kotlin.math.min

/**
 * Moving things between the bag and the stash at the base: the bag on the left, the stash on the right, one row for
 * each kind of thing with its picture, name and how many. A tap on a row moves one of that kind across; ALL at the end
 * of a row moves every one of it that fits. The bag's heading shows how full it is against what whoever leads can
 * carry ([Game.carry]), and a full bag says so under the columns. BACK ([onDone]) closes it. Packing goes through
 * [Game.pack] and unpacking through [Game.unpack], as on the loadout screen.
 */
class StashView(context: Context, private val game: Game, private val onDone: () -> Unit) : View(context) {
    private val bag get() = game.inventory
    /** One row on screen: the kind it stands for, which side it is on, how many there are, the row and its ALL button. */
    private class Row(val item: ItemType, val inBag: Boolean, val count: Int, val rect: RectF, val all: RectF)
    private val rows = ArrayList<Row>()
    private val backRect = RectF()
    private val dst = RectF()
    private var pressed: RectF? = null
    private var note = ""
    private var u = 1f
    private var left = 0f
    private var right = 0f
    private var mid = 0f
    private var listTop = 0f
    private var listBottom = 0f
    private val text = Paint(Paint.ANTI_ALIAS_FLAG).apply { typeface = Ui.type }
    private val pixels = Paint().apply { isFilterBitmap = false }
    private val icons = HashMap<String, Bitmap?>()
    private fun icon(name: String): Bitmap? = icons.getOrPut(name) {
        try { context.assets.open("items/$name.png").use { BitmapFactory.decodeStream(it) } } catch (e: java.io.IOException) { null }
    }

    init { isFocusable = true; isFocusableInTouchMode = true }
    override fun onAttachedToWindow() { super.onAttachedToWindow(); requestFocus() }

    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
        u = min(w, h) / 22f
        val cw = min(w - u * 1.6f, u * 40f); left = (w - cw) / 2f; right = left + cw; mid = (left + right) / 2f
        listTop = u * 5.4f; listBottom = h - u * 4.6f
        backRect.set(left, h - u * 3f, left + u * 7f, h - u * 0.9f)
        layoutRows()
    }

    /** The kinds on one side, in the order first met, each with how many. */
    private fun kinds(items: List<ItemType>): List<Pair<ItemType, Int>> {
        val out = LinkedHashMap<String, Pair<ItemType, Int>>()
        for (item in items) out[item.id] = (out[item.id]?.first ?: item) to ((out[item.id]?.second ?: 0) + 1)
        return out.values.toList()
    }

    /** Lays both lists out again: up to nine rows a column, as many columns a side as that takes, the rows shrunk to fit. */
    private fun layoutRows() {
        rows.clear()
        val colGap = u * 1.2f; val half = (right - left - colGap) / 2f
        fun lay(list: List<Pair<ItemType, Int>>, x0: Float, inBag: Boolean) {
            if (list.isEmpty()) return
            val cols = ((list.size + 8) / 9).coerceIn(1, 3); val perCol = (list.size + cols - 1) / cols
            val gap = u * 0.2f; val rh = min(u * 1.7f, (listBottom - listTop) / perCol - gap); val rw = (half - gap * (cols - 1)) / cols
            list.forEachIndexed { i, (item, n) -> val col = i / perCol; val row = i % perCol
                val r = RectF(x0 + col * (rw + gap), listTop + row * (rh + gap), x0 + col * (rw + gap) + rw, listTop + row * (rh + gap) + rh)
                val aw = min(u * 2.6f, r.width() * 0.3f)
                rows.add(Row(item, inBag, n, r, RectF(r.right - aw, r.top, r.right, r.bottom))) }
        }
        lay(kinds(bag.slots.filterNotNull()), left, true)
        lay(kinds(game.stash), mid + colGap / 2f, false)
    }

    /** Moves one of [item] across; false when it would not go (the bag is full). */
    private fun moveOne(item: ItemType, fromBag: Boolean): Boolean {
        if (fromBag) {
            // the one in the hand goes last
            val slots = bag.slots.indices.filter { bag.slots[it]?.id == item.id }
            val slot = slots.firstOrNull { it != bag.equippedSlot } ?: slots.firstOrNull() ?: return false
            game.unpack(slot); return true
        }
        val i = game.stash.indexOfFirst { it.id == item.id }
        return i >= 0 && game.pack(i)
    }

    override fun onTouchEvent(e: MotionEvent): Boolean {
        fun hit(): RectF? = rows.firstOrNull { it.all.contains(e.x, e.y) && it.count > 1 }?.all ?: rows.firstOrNull { it.rect.contains(e.x, e.y) }?.rect
            ?: backRect.takeIf { it.contains(e.x, e.y) }
        when (e.actionMasked) {
            MotionEvent.ACTION_DOWN -> { pressed = hit(); invalidate() }
            MotionEvent.ACTION_CANCEL -> { pressed = null; invalidate() }
            MotionEvent.ACTION_UP -> {
                val p = pressed; pressed = null; invalidate()
                if (p == null || !p.contains(e.x, e.y)) return true
                if (p === backRect) { onDone(); return true }
                val row = rows.firstOrNull { it.rect === p || it.all === p } ?: return true
                var moved = 0
                val times = if (p === row.all) row.count else 1
                while (moved < times && moveOne(row.item, row.inBag)) moved++
                note = when {
                    moved == 0 -> "The bag is full."
                    moved < times -> "The bag is full: $moved of the ${row.count} went in."
                    else -> ""
                }
                layoutRows()
            }
        }
        return true
    }

    override fun onKeyDown(keyCode: Int, event: KeyEvent): Boolean = keyCode == KeyEvent.KEYCODE_BACK || super.onKeyDown(keyCode, event)
    override fun onKeyUp(keyCode: Int, event: KeyEvent): Boolean {
        if (keyCode != KeyEvent.KEYCODE_BACK) return super.onKeyUp(keyCode, event)
        onDone(); return true
    }

    override fun onDraw(c: Canvas) {
        c.drawColor(Ui.BG)
        text.textAlign = Paint.Align.LEFT; text.color = Ui.FG; text.textSize = u * 1.6f; text.typeface = Ui.title
        c.drawText("STASH", left, u * 2.5f, text); text.typeface = Ui.type
        text.textSize = u * 0.8f; text.color = Ui.DIM
        c.drawText("TAP A THING TO MOVE ONE ACROSS, ALL TO MOVE THE LOT", left + u * 6.5f, u * 2.4f, text)
        text.textSize = u * 0.9f; text.typeface = Ui.typeBold
        text.color = if (bag.count >= game.carry) Ui.DANGER else Ui.GOLD
        c.drawText("BAG  ${bag.count}/${game.carry}", left, u * 4.6f, text)
        text.color = Ui.GOLD; c.drawText("STASH  ${game.stash.size}", mid + u * 0.6f, u * 4.6f, text)
        text.typeface = Ui.type; text.textAlign = Paint.Align.RIGHT; text.color = Ui.DIM; text.textSize = u * 0.7f
        c.drawText("${game.player.name} CARRIES", mid - u * 0.6f, u * 4.6f, text)
        c.drawText("KEPT AT THE BASE", right, u * 4.6f, text)
        text.textAlign = Paint.Align.LEFT; text.textSize = u * 0.9f
        if (rows.none { it.inBag }) { text.color = Ui.FAINT; c.drawText("The bag is empty.", left, listTop + u * 1.1f, text) }
        if (rows.none { !it.inBag }) { text.color = Ui.FAINT; c.drawText("Nothing is kept here.", mid + u * 0.6f, listTop + u * 1.1f, text) }
        for (r in rows) row(c, r)

        text.textAlign = Paint.Align.CENTER; text.color = Ui.GOLD; text.textSize = u * 0.8f
        if (note.isNotEmpty()) c.drawText(note.uppercase(), width / 2f, height - u * 3.6f, text)
        text.textAlign = Paint.Align.LEFT; text.textSize = u * 1.05f; text.color = if (pressed === backRect) Ui.FG else Ui.DIM
        c.drawText("< Back", backRect.left, backRect.centerY() + u * 0.38f, text)
        // what the base comes to with what is kept here and what is built (each row says what its kind adds)
        val st = com.logie.brink.engine.Holdings.of(game)
        text.textAlign = Paint.Align.RIGHT; text.textSize = u * 0.75f; text.typeface = Ui.typeBold; text.color = Ui.PICK
        c.drawText("BASE  " + com.logie.brink.engine.BaseStat.values().joinToString("  ") { "${it.short} ${st[it] ?: 0}" }, right, backRect.centerY() + u * 0.3f, text)
        text.typeface = Ui.type; text.textAlign = Paint.Align.LEFT
    }

    /** One kind on one side: its picture, its name (shrunk to fit), how many, and ALL when there is more than one. */
    private fun row(c: Canvas, r: Row) {
        val box = r.rect
        Ui.panel(c, box, u, pressed === box)
        val side = box.height() * 0.8f
        r.item.sprite?.let { icon(it) }?.let { bmp ->
            val k = min(side / bmp.width, side / bmp.height); val cx = box.left + u * 0.3f + side / 2f
            dst.set(cx - bmp.width * k / 2, box.centerY() - bmp.height * k / 2, cx + bmp.width * k / 2, box.centerY() + bmp.height * k / 2)
            c.drawBitmap(bmp, null, dst, pixels)
        }
        val size = min(u * 0.8f, box.height() * 0.55f); val base = box.centerY() + size * 0.35f
        var end = box.right - u * 0.4f
        if (r.count > 1) {
            Ui.frame(c, r.all, u, pressed === r.all)
            text.textAlign = Paint.Align.CENTER; text.textSize = size * 0.85f; text.typeface = Ui.typeBold; text.color = Ui.PICK
            c.drawText("ALL", r.all.centerX(), base, text); text.typeface = Ui.type
            end = r.all.left - u * 0.3f
        }
        text.textAlign = Paint.Align.RIGHT; text.textSize = size; text.color = Ui.GOLD
        val n = "x${r.count}"; c.drawText(n, end, base, text)
        val x = box.left + u * 0.6f + side; val room = end - u * 0.4f - text.measureText(n) - x
        text.textAlign = Paint.Align.LEFT; text.color = Ui.FG
        // the name, and what one of it kept at the base adds to the base's numbers
        val tag = com.logie.brink.engine.Holdings.tag(r.item).let { if (it.isEmpty()) "" else "  $it" }
        val w = text.measureText(r.item.name + tag); if (w > room && w > 0f) text.textSize = size * room.coerceAtLeast(1f) / w
        c.drawText(r.item.name, x, base, text)
        if (tag.isNotEmpty()) { val nx = x + text.measureText(r.item.name); text.color = Ui.PICK; c.drawText(tag, nx, base, text) }
    }
}
