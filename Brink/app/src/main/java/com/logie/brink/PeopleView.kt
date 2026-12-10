package com.logie.brink

import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.RectF
import android.view.KeyEvent
import android.view.MotionEvent
import android.view.View
import com.logie.brink.engine.Band
import com.logie.brink.engine.Betrayal
import com.logie.brink.engine.Game
import com.logie.brink.engine.Reactions
import com.logie.brink.engine.Morals
import com.logie.brink.engine.Player
import com.logie.brink.engine.Standing
import kotlin.math.min

/**
 * Camp > People: a card for everybody in the party. Each has the name and health, where they stand between right and
 * wrong as a word, their approval of how things are run as a bar with the marks at which they say so
 * ([Morals.SOUR]) and leave ([Morals.LEAVES]), wounds and a bite with the days left, and limbs lost. Whoever leads
 * is not judged, so their card says that instead of a bar. How the leader has behaved is written under the title.
 * Everybody but the leader has a TALK button ([onTalk]), and what has been noticed about them (on the way to leaving,
 * [Reactions.note]; looking for a way to turn, [Betrayal.note]) is written on the card's last line. The households
 * living at the base by choice stand in a row along the bottom, each with anything noticed about it; a tap is [onHouse].
 */
class PeopleView(context: Context, private val game: Game, private val onTalk: (Player) -> Unit = {}, private val onHouse: (Band) -> Unit = {},
                 private val onBack: () -> Unit) : View(context) {
    /** The buttons drawn last time, each with the person or household it is for. */
    private val talkRects = ArrayList<Pair<Any, RectF>>()
    private var pressedTalk: RectF? = null
    private val backRect = RectF()
    private val card = RectF()
    private val bar = RectF()
    private val pic = RectF()
    private var pressed = false
    private var u = 1f
    private var left = 0f
    private var right = 0f
    private val text = Paint(Paint.ANTI_ALIAS_FLAG).apply { typeface = Ui.type }
    private val fill = Paint(Paint.ANTI_ALIAS_FLAG)

    init { isFocusable = true; isFocusableInTouchMode = true }
    override fun onAttachedToWindow() { super.onAttachedToWindow(); requestFocus() }

    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
        u = min(w, h) / 22f
        val cw = min(w - u * 2f, u * 34f); left = (w - cw) / 2f; right = left + cw
        backRect.set(right - u * 6f, u * 1.0f, right, u * 3.2f)
    }

    override fun onTouchEvent(e: MotionEvent): Boolean {
        when (e.actionMasked) {
            MotionEvent.ACTION_DOWN -> { pressed = backRect.contains(e.x, e.y); pressedTalk = talkRects.firstOrNull { it.second.contains(e.x, e.y) }?.second; invalidate() }
            MotionEvent.ACTION_CANCEL -> { pressed = false; pressedTalk = null; invalidate() }
            MotionEvent.ACTION_UP -> { val p = pressed; pressed = false; val t = pressedTalk; pressedTalk = null; invalidate()
                if (p && backRect.contains(e.x, e.y)) onBack()
                else if (t != null && t.contains(e.x, e.y)) talkRects.firstOrNull { it.second == t }?.first?.let { who -> if (who is Player) onTalk(who) else if (who is Band) onHouse(who) } }
        }
        return true
    }

    override fun onKeyDown(keyCode: Int, event: KeyEvent): Boolean = keyCode == KeyEvent.KEYCODE_BACK || super.onKeyDown(keyCode, event)
    override fun onKeyUp(keyCode: Int, event: KeyEvent): Boolean {
        if (keyCode != KeyEvent.KEYCODE_BACK) return super.onKeyUp(keyCode, event)
        onBack(); return true
    }

    override fun onDraw(c: Canvas) {
        c.drawColor(Ui.BG)
        text.textAlign = Paint.Align.LEFT; text.color = Ui.FG; text.textSize = u * 1.7f; text.typeface = Ui.title
        c.drawText("PEOPLE", left, u * 2.6f, text); text.typeface = Ui.type
        text.textSize = u * 0.85f; text.color = Ui.DIM
        val lead = "HOW ${game.player.growth.name.uppercase()} HAS LED:  "
        c.drawText(lead, left, u * 4.2f, text)
        text.color = Ui.GOLD; c.drawText("${Standing.word(game.morality)} (${signed(game.morality)})", left + text.measureText(lead), u * 4.2f, text)
        text.textSize = u * 1.05f; text.color = if (pressed) Ui.FG else Ui.DIM
        c.drawText("< Back", backRect.left, backRect.centerY() + u * 0.38f, text)

        // the cards: one column upright, two on its side when there are more than three, shrunk to fit the screen
        val held = pressedTalk; talkRects.clear()
        val party = game.party.toList(); if (party.isEmpty()) return
        val cols = if (width > height && party.size > 3) 2 else 1; val rows = (party.size + cols - 1) / cols
        // the households living here have a row of their own along the bottom
        val homes = game.neighborhood.bands.residents.take(4); val strip = if (homes.isEmpty()) 0f else u * 2.6f
        if (homes.isNotEmpty()) {
            val gap = u * 0.4f; val hw = (right - left - gap * (homes.size - 1)) / homes.size; val y = height - u * 2.6f
            homes.forEachIndexed { i, b ->
                val r = RectF(left + i * (hw + gap), y, left + i * (hw + gap) + hw, y + u * 1.9f); talkRects.add(b to r)
                Ui.panel(c, r, u, held != null && held == r)
                val note = Betrayal.note(game, b)
                text.textAlign = Paint.Align.LEFT; text.textSize = u * 0.7f; text.color = if (note != null) Ui.GOLD else Ui.FG
                fit(c, b.title.uppercase() + ": " + (note ?: "${b.summary}. Nothing noticed."), r.left + u * 0.5f, r.centerY() + u * 0.25f, r.width() - u * 1.0f)
            }
        }
        val top = u * 5.2f; val room = height - top - u * 0.6f - strip
        val k = min(1f, room / (rows * u * (CARD + GAP)))
        val v = u * k; val ch = v * CARD; val gap = v * GAP; val colGap = u * 0.6f
        val colW = (right - left - colGap * (cols - 1)) / cols
        party.forEachIndexed { i, p ->
            val x = left + (i % cols) * (colW + colGap); val y = top + (i / cols) * (ch + gap)
            card.set(x, y, x + colW, y + ch)
            person(c, p, v, held)
        }
    }

    /** One person's card in [card]; [v] is the unit the inside of it is laid out in. */
    private fun person(c: Canvas, p: Player, v: Float, held: RectF? = null) {
        Ui.panel(c, card, u)
        // their portrait down the card's left side when that leaves the rest its room, else beside the top two lines
        val full = card.height() - v * 1.0f; val inner = card.width() - v * 1.8f
        val side = if (inner - full - v * 0.6f >= v * 15f) full else v * 2.5f
        pic.set(card.left + v * 0.5f, card.top + v * 0.45f, card.left + v * 0.5f + side, card.top + v * 0.45f + side)
        val drawn = Portraits.draw(c, context.assets, p.growth.id, pic)
        if (drawn) Ui.frame(c, pic, v)
        val l = if (drawn && side == full) pic.right + v * 0.6f else card.left + v * 0.9f
        val lt = if (drawn) pic.right + v * 0.6f else l
        val r = card.right - v * 0.9f; val t = card.top
        // the name, what they are doing, and their health
        text.textAlign = Paint.Align.LEFT; text.typeface = Ui.typeBold; text.color = Ui.FG; text.textSize = v * 1.1f
        val name = p.growth.name.uppercase(); c.drawText(name, lt, t + v * 1.45f, text)
        val nameW = text.measureText(name)
        text.typeface = Ui.type; text.textSize = v * 0.65f; text.color = Ui.PICK
        val role = if (p === game.player) "LEADING" else if (p === game.companion) "GOES ALONG" else ""
        c.drawText(role, lt + nameW + v * 0.6f, t + v * 1.45f, text)
        text.textAlign = Paint.Align.RIGHT; text.textSize = v * 0.75f; text.color = if (p.health * 3 < p.maxHealth) Ui.DANGER else Ui.DIM
        c.drawText("HEALTH ${p.health}/${p.maxHealth}", r, t + v * 1.4f, text)
        // where they stand
        text.textAlign = Paint.Align.LEFT; text.textSize = v * 0.8f; text.color = Ui.GOLD
        val word = Standing.word(p.align); c.drawText(word, lt, t + v * 2.6f, text)
        val wordW = text.measureText(word)
        text.color = Ui.FAINT; c.drawText("  (${signed(p.align)})", lt + wordW, t + v * 2.6f, text)
        // what they make of how things are run
        text.color = Ui.DIM; text.textSize = v * 0.7f
        if (p === game.player) c.drawText("Leads. The others judge what is done to people.", l, t + v * 3.85f, text)
        else {
            c.drawText("APPROVAL", l, t + v * 3.85f, text)
            bar.set(l + v * 4.6f, t + v * 3.3f, r - v * 7.2f, t + v * 3.95f)
            val a = p.approval.coerceIn(0, 100)
            fill.color = Ui.EDGE_LO; c.drawRect(bar, fill)
            fill.color = if (a <= Morals.LEAVES) Ui.DANGER else if (a <= Morals.SOUR) Ui.GOLD else Ui.PICK
            c.drawRect(bar.left, bar.top, bar.left + bar.width() * a / 100f, bar.bottom, fill)
            Ui.frame(c, bar, v)
            // the two marks: where they say so, and where they go
            text.textAlign = Paint.Align.CENTER; text.textSize = v * 0.5f
            mark(c, Morals.LEAVES, Ui.DANGER, v); mark(c, Morals.SOUR, Ui.GOLD, v)
            text.textAlign = Paint.Align.RIGHT; text.textSize = v * 0.7f
            text.color = if (a <= Morals.LEAVES) Ui.DANGER else if (a <= Morals.SOUR) Ui.GOLD else Ui.FG
            c.drawText("$a  ${Standing.mood(a)}", r, t + v * 3.85f, text)
        }
        // what is wrong with them
        text.textAlign = Paint.Align.LEFT; text.textSize = v * 0.7f
        val wounds = p.wounds.entries.sortedBy { it.key.ordinal }
        text.color = if (wounds.isEmpty()) Ui.FAINT else Ui.FG
        fit(c, if (wounds.isEmpty()) "No wounds." else "Wounds: " + wounds.joinToString(", ") { "${it.key.label} (${days(it.value)})" } + ".", l, t + v * 5.35f, r - l)
        val bite = p.bitten; val lost = p.lost.sortedBy { it.ordinal }
        val grave = listOfNotNull(bite?.let { "BITTEN on the ${it.first.label}: ${days(it.second)} left." },
            if (lost.isEmpty()) null else "Lost for good: " + lost.joinToString(", ") { it.label } + ".")
        // what has been noticed about them: getting ready to go, or looking for a way to turn
        val seen = if (p === game.player) emptyList() else listOfNotNull(Reactions.note(p), Betrayal.note(game, p))
        text.color = if (bite != null) Ui.DANGER else if (seen.isNotEmpty()) Ui.GOLD else Ui.DIM
        if (grave.isNotEmpty() || seen.isNotEmpty()) fit(c, (grave + seen).joinToString("  "), l, t + v * 6.35f, r - l)
        if (p !== game.player) {
            val b = RectF(r - v * 4.4f, t + v * 1.85f, r, t + v * 2.95f)
            talkRects.add(p to b); Ui.panel(c, b, v, held != null && held == b)
            text.textAlign = Paint.Align.CENTER; text.textSize = v * 0.7f; text.color = Ui.FG
            c.drawText("TALK", b.centerX(), b.centerY() + v * 0.25f, text); text.textAlign = Paint.Align.LEFT
        }
    }

    /** A tick through the approval bar at [at], with the number under it. */
    private fun mark(c: Canvas, at: Int, color: Int, v: Float) {
        val x = bar.left + bar.width() * at / 100f
        fill.color = color; c.drawRect(x - v * 0.05f, bar.top - v * 0.15f, x + v * 0.05f, bar.bottom + v * 0.15f, fill)
        text.color = color; c.drawText("$at", x, bar.bottom + v * 0.72f, text)
    }

    private fun signed(n: Int) = if (n > 0) "+$n" else "$n"
    private fun days(n: Int) = if (n == 1) "1 day" else "$n days"

    /** Draws [s] at the paint's size, or smaller when it would not fit in [room]. */
    private fun fit(c: Canvas, s: String, x: Float, y: Float, room: Float) {
        val size = text.textSize
        val w = text.measureText(s); if (w > room) text.textSize = size * room / w
        c.drawText(s, x, y, text); text.textSize = size
    }

    private companion object {
        /** A card's height and the gap under it, in units. */
        const val CARD = 7f
        const val GAP = 0.45f
    }
}
