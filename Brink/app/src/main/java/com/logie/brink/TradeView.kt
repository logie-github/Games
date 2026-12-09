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
import com.logie.brink.engine.Band
import com.logie.brink.engine.Deal
import com.logie.brink.engine.Game
import com.logie.brink.engine.ItemType
import com.logie.brink.engine.Trade
import kotlin.math.min

/**
 * Barter with a household: what they carry on the left, the bag on the right, each thing with its picture, name and
 * value (theirs at the plain value, the player's at what it is worth to them). A tap puts a thing on the table or takes
 * it off. The meter under the columns shows whose way the offer leans by those values; it does not say what they will
 * settle for. OFFER asks them ([Trade.offer]): taken, the things change hands and the table is cleared; refused, nothing
 * happens; an insult is remembered. Their answer is written under the meter. BACK ([onDone]) ends it.
 */
class TradeView(context: Context, private val game: Game, private val band: Band, private val who: String, private val onDone: () -> Unit) : View(context) {
    private val bag get() = game.inventory
    private val bands get() = game.neighborhood.bands
    /** What is on the table: indices into what they carry, and slots of the bag. */
    private val theirs = ArrayList<Int>()
    private val mine = ArrayList<Int>()
    /** The rows on screen, each with the index or slot it stands for. */
    private val theirRows = ArrayList<Pair<Int, RectF>>()
    private val myRows = ArrayList<Pair<Int, RectF>>()
    private val offerRect = RectF()
    private val backRect = RectF()
    private val meter = RectF()
    private val dst = RectF()
    private var pressed: RectF? = null
    private var reply = ""
    private var replyColor = Ui.DIM
    private var u = 1f
    private var left = 0f
    private var right = 0f
    private var mid = 0f
    private var listTop = 0f
    private val text = Paint(Paint.ANTI_ALIAS_FLAG).apply { typeface = Ui.type }
    private val fill = Paint(Paint.ANTI_ALIAS_FLAG)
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
        listTop = u * 5.4f
        backRect.set(left, h - u * 3f, left + u * 7f, h - u * 0.9f)
        offerRect.set(right - u * 9f, h - u * 3f, right, h - u * 0.9f)
        meter.set(left + u * 8.5f, h - u * 4.9f, right - u * 8.5f, h - u * 4.3f)
        rows()
    }

    /** Lays both lists out again: one column a side, two when a side has more than nine things, the rows shrunk to fit. */
    private fun rows() {
        theirRows.clear(); myRows.clear()
        val bottom = meter.top - u * 1.6f; val colGap = u * 1.2f; val half = (right - left - colGap) / 2f
        fun lay(ids: List<Int>, x0: Float, out: ArrayList<Pair<Int, RectF>>) {
            if (ids.isEmpty()) return
            val cols = if (ids.size > 9) 2 else 1; val perCol = (ids.size + cols - 1) / cols
            val gap = u * 0.2f; val rh = min(u * 1.7f, (bottom - listTop) / perCol - gap); val rw = (half - gap * (cols - 1)) / cols
            ids.forEachIndexed { i, id -> val col = i / perCol; val row = i % perCol
                out.add(id to RectF(x0 + col * (rw + gap), listTop + row * (rh + gap), x0 + col * (rw + gap) + rw, listTop + row * (rh + gap) + rh)) }
        }
        lay(band.loot.indices.toList(), left, theirRows)
        lay(bag.slots.indices.filter { Trade.offerable(bag, it) }, mid + colGap / 2f, myRows)
    }

    private fun giving(): List<ItemType> = mine.mapNotNull { bag.slots.getOrNull(it) }
    private fun taking(): List<ItemType> = theirs.mapNotNull { band.loot.getOrNull(it) }

    override fun onTouchEvent(e: MotionEvent): Boolean {
        fun hit(): RectF? = theirRows.firstOrNull { it.second.contains(e.x, e.y) }?.second ?: myRows.firstOrNull { it.second.contains(e.x, e.y) }?.second
            ?: offerRect.takeIf { it.contains(e.x, e.y) } ?: backRect.takeIf { it.contains(e.x, e.y) }
        when (e.actionMasked) {
            MotionEvent.ACTION_DOWN -> { pressed = hit(); invalidate() }
            MotionEvent.ACTION_CANCEL -> { pressed = null; invalidate() }
            MotionEvent.ACTION_UP -> {
                val p = pressed; pressed = null; invalidate()
                if (p == null || !p.contains(e.x, e.y)) return true
                when {
                    p === backRect -> onDone()
                    p === offerRect -> offer()
                    else -> {
                        theirRows.firstOrNull { it.second === p }?.let { (i, _) -> if (!theirs.remove(i)) theirs.add(i) }
                        myRows.firstOrNull { it.second === p }?.let { (i, _) -> if (!mine.remove(i)) mine.add(i) }
                        reply = ""
                    }
                }
            }
        }
        return true
    }

    private fun offer() {
        val deal = Trade.offer(band, bands, bag, mine.toList(), theirs.toList())
        reply = "“" + Trade.reply(deal, band) + "”"
        replyColor = when (deal) { Deal.ACCEPTED, Deal.GENEROUS -> Ui.PICK; Deal.INSULTED -> Ui.DANGER; else -> Ui.GOLD }
        if (deal == Deal.ACCEPTED || deal == Deal.GENEROUS) { mine.clear(); theirs.clear(); rows() }
    }

    override fun onKeyDown(keyCode: Int, event: KeyEvent): Boolean = keyCode == KeyEvent.KEYCODE_BACK || super.onKeyDown(keyCode, event)
    override fun onKeyUp(keyCode: Int, event: KeyEvent): Boolean {
        if (keyCode != KeyEvent.KEYCODE_BACK) return super.onKeyUp(keyCode, event)
        onDone(); return true
    }

    override fun onDraw(c: Canvas) {
        c.drawColor(Ui.BG)
        text.textAlign = Paint.Align.LEFT; text.color = Ui.FG; text.textSize = u * 1.6f; text.typeface = Ui.title
        c.drawText("TRADE", left, u * 2.5f, text); text.typeface = Ui.type
        text.textSize = u * 0.8f; text.color = Ui.DIM
        c.drawText("TAP A THING TO PUT IT ON THE TABLE OR TAKE IT OFF", left + u * 6.5f, u * 2.4f, text)
        val give = giving(); val take = taking()
        val g = give.sumOf { Trade.worth(it, band) }; val t = take.sumOf { Trade.value(it) }
        // the two headings, each with what is on the table from that side
        text.textSize = u * 0.9f; text.typeface = Ui.typeBold; text.color = Ui.GOLD
        c.drawText(who.uppercase(), left, u * 4.6f, text)
        c.drawText("YOUR BAG  ${bag.count}/${game.carry}", mid + u * 0.6f, u * 4.6f, text)
        text.typeface = Ui.type; text.textAlign = Paint.Align.RIGHT; text.color = Ui.DIM
        c.drawText("YOU TAKE  $t", mid - u * 0.6f, u * 4.6f, text)
        c.drawText("YOU GIVE  $g", right, u * 4.6f, text)
        text.textAlign = Paint.Align.LEFT
        if (theirRows.isEmpty()) { text.color = Ui.FAINT; c.drawText("They carry nothing.", left, listTop + u * 1.1f, text) }
        if (myRows.isEmpty()) { text.color = Ui.FAINT; c.drawText("Nothing in the bag to offer.", mid + u * 0.6f, listTop + u * 1.1f, text) }
        for ((i, r) in theirRows) band.loot.getOrNull(i)?.let { row(c, r, it, Trade.value(it), i in theirs) }
        for ((i, r) in myRows) bag.slots.getOrNull(i)?.let { row(c, r, it, Trade.worth(it, band), i in mine) }

        // the meter: left is their way, right is the player's, the middle is even
        val lean = if (g + t == 0) 0.5f else t / (g + t).toFloat()
        fill.color = Ui.EDGE_LO; c.drawRect(meter, fill)
        fill.color = 0x553FC8B4; c.drawRect(meter.left + meter.width() * 0.4f, meter.top, meter.left + meter.width() * 0.6f, meter.bottom, fill)
        Ui.frame(c, meter, u)
        val x = meter.left + meter.width() * lean
        fill.color = if (lean > 0.7f) Ui.DANGER else if (lean > 0.6f || lean < 0.4f) Ui.GOLD else Ui.PICK
        c.drawRect(x - u * 0.12f, meter.top - u * 0.25f, x + u * 0.12f, meter.bottom + u * 0.25f, fill)
        text.textSize = u * 0.65f; text.color = Ui.DIM
        text.textAlign = Paint.Align.RIGHT; c.drawText("THEIR WAY", meter.left - u * 0.5f, meter.bottom, text)
        text.textAlign = Paint.Align.LEFT; c.drawText("YOUR WAY", meter.right + u * 0.5f, meter.bottom, text)
        text.textAlign = Paint.Align.CENTER; text.textSize = u * 0.7f
        c.drawText(when { g + t == 0 -> "NOTHING ON THE TABLE"; lean > 0.7f -> "FAR TOO LITTLE"; lean > 0.6f -> "IN YOUR FAVOUR"; lean < 0.4f -> "IN THEIR FAVOUR"; else -> "ABOUT EVEN" },
            meter.centerX(), meter.top - u * 0.55f, text)
        // what they said to the last offer
        text.textSize = u * 0.9f; text.color = replyColor
        if (reply.isNotEmpty()) c.drawText(reply, width / 2f, height - u * 1.7f, text)

        text.textAlign = Paint.Align.LEFT; text.textSize = u * 1.05f; text.color = if (pressed === backRect) Ui.FG else Ui.DIM
        c.drawText("< Back", backRect.left, backRect.centerY() + u * 0.38f, text)
        Ui.panel(c, offerRect, u, pressed === offerRect)
        text.textAlign = Paint.Align.CENTER; text.color = Ui.FG; text.typeface = Ui.typeBold
        c.drawText("OFFER", offerRect.centerX(), offerRect.centerY() + u * 0.38f, text); text.typeface = Ui.type
    }

    /** One thing in a list: its picture, its name (shrunk to fit) and its value; edged teal while it is on the table. */
    private fun row(c: Canvas, r: RectF, item: ItemType, value: Int, on: Boolean) {
        Ui.panel(c, r, u, on || pressed === r)
        val side = r.height() * 0.8f
        item.sprite?.let { icon(it) }?.let { bmp ->
            val k = min(side / bmp.width, side / bmp.height); val cx = r.left + u * 0.3f + side / 2f
            dst.set(cx - bmp.width * k / 2, r.centerY() - bmp.height * k / 2, cx + bmp.width * k / 2, r.centerY() + bmp.height * k / 2)
            c.drawBitmap(bmp, null, dst, pixels)
        }
        val size = min(u * 0.8f, r.height() * 0.55f); val base = r.centerY() + size * 0.35f
        text.textAlign = Paint.Align.RIGHT; text.textSize = size; text.color = if (on) Ui.PICK else Ui.GOLD
        val v = "$value"; c.drawText(v, r.right - u * 0.4f, base, text)
        val x = r.left + u * 0.6f + side; val room = r.right - u * 0.8f - text.measureText(v) - x
        text.textAlign = Paint.Align.LEFT; text.color = if (on) Ui.PICK else Ui.FG
        val w = text.measureText(item.name); if (w > room && w > 0f) text.textSize = size * room / w
        c.drawText(item.name, x, base, text)
    }
}
