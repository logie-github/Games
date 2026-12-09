package com.logie.brink

import android.app.Activity
import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.RectF
import android.view.KeyEvent
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import com.logie.brink.engine.Game
import com.logie.brink.engine.Topic

/**
 * The tutorial: cards ([Topic]) shown once each, the first time what they are about is met, and remembered in the
 * "brink" preferences under "tut_" and the card's key. Cards lie over the whole window, one at a time in the order
 * they were asked for, and wait while a [Curtain] is shut. Camp > Help ([HelpView]) reads any of them again.
 */
object Tutorial {
    private const val PREFS = "brink"
    private const val PREFIX = "tut_"

    private class Item(val topic: Topic, val then: () -> Unit)
    private val queue = ArrayList<Item>()
    private var card: TutorialCard? = null

    /** A card is on screen or about to be: Back does nothing meanwhile. */
    val up get() = card != null || queue.isNotEmpty()

    private fun prefs(c: Context) = c.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
    fun seen(c: Context, t: Topic) = prefs(c).getBoolean(PREFIX + t.key, false)
    private fun mark(c: Context, t: Topic) = prefs(c).edit().putBoolean(PREFIX + t.key, true).apply()

    /** Shows [t] when it has not been seen before, and runs [then] once it is closed; seen already, [then] runs at once. */
    fun show(a: Activity, t: Topic, then: () -> Unit = {}) {
        if (seen(a, t)) { then(); return }
        mark(a, t); read(a, t, then)
    }

    /** Shows [t] whether or not it was seen before. */
    fun read(a: Activity, t: Topic, then: () -> Unit = {}) { queue.add(Item(t, then)); pump(a) }

    /** The opening sequence, the first time the base is shown. */
    fun intro(a: Activity) { for (t in Topic.openers) show(a, t) }

    /** The cards that what is going on at the base calls for. Nothing is shown before the opening has been. */
    fun state(a: Activity, game: Game) {
        if (!seen(a, Topic.openers.first())) return
        for (t in Topic.due(game)) show(a, t)
    }

    /**
     * Called as [v] is about to be put up. A first fight or first loadout is held back behind its card and [go] puts
     * it up afterwards (true is returned, and the caller stops). With [home], the base is coming up: the opening and
     * whatever the state of things calls for follow once it is on screen (and only if it still is).
     */
    fun gate(a: Activity, game: Game, v: View, home: Boolean, go: () -> Unit): Boolean {
        val t = when (v) { is BattleView -> Topic.FIGHT; is LoadoutView -> Topic.TRIP; else -> null }
        if (t != null && !seen(a, t)) { show(a, t, go); return true }
        if (home) a.window.decorView.postDelayed({ if (v.isShown) { intro(a); state(a, game) } }, 420L)
        return false
    }

    /** Keeps [v] out of sight (and its clock from starting) until the card for [t] has been read. */
    fun hold(a: Activity, t: Topic, v: View) {
        if (seen(a, t)) return
        v.visibility = View.INVISIBLE
        show(a, t) { v.visibility = View.VISIBLE }
    }

    private fun pump(a: Activity) {
        if (card != null || queue.isEmpty()) return
        if (a.isFinishing || a.isDestroyed) { queue.clear(); return }
        val top = a.window.decorView as ViewGroup
        // under a shut curtain nothing could be read: wait for it to open
        if ((0 until top.childCount).any { top.getChildAt(it) is Curtain }) { top.postDelayed({ pump(a) }, 150L); return }
        val item = queue.removeAt(0)
        val openers = Topic.openers; val at = openers.indexOf(item.topic)
        lateinit var c: TutorialCard
        c = TutorialCard(a, item.topic.title, item.topic.body, if (at >= 0) "${at + 1} / ${openers.size}" else "",
            if (queue.isNotEmpty()) "Next" else "OK", { if (card === c) card = null }) {
            top.removeView(c); card = null; item.then(); pump(a)
        }
        card = c
        top.addView(c, ViewGroup.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
        c.alpha = 0f; c.animate().alpha(1f).setDuration(160L).start()
    }
}

/**
 * One tutorial card over everything: a [title], the [body] wrapped under it, [page] in the corner when it is one of a
 * sequence, and one button. It takes every touch and the Back key until the button is tapped ([onClose]); [onGone]
 * runs if it is taken off the window any other way.
 */
class TutorialCard(context: Context, private val title: String, private val body: String, private val page: String, private val button: String,
                   private val onGone: () -> Unit, private val onClose: () -> Unit) : View(context) {
    private val sheet = RectF()
    private val ok = RectF()
    private var wrapped: List<String> = emptyList()
    private var pressed = false
    private var closed = false
    private var u = 1f
    private val text = Paint(Paint.ANTI_ALIAS_FLAG).apply { typeface = Ui.type }
    private val fill = Paint(Paint.ANTI_ALIAS_FLAG)

    init { isFocusable = true; isFocusableInTouchMode = true }

    override fun onAttachedToWindow() { super.onAttachedToWindow(); requestFocus() }
    override fun onDetachedFromWindow() { super.onDetachedFromWindow(); if (!closed) onGone() }

    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
        u = minOf(w, h) / 22f
        val sw = minOf(w - u * 1.2f, u * 19f); val pad = u * 0.9f; val lh = u * 1.2f; val bh = u * 1.9f
        text.textSize = u * 0.85f
        wrapped = wrap(body, sw - 2 * pad)
        val sh = pad + u * 1.9f + wrapped.size * lh + u * 0.7f + bh + pad
        sheet.set((w - sw) / 2f, (h - sh) / 2f, (w + sw) / 2f, (h + sh) / 2f)
        ok.set(sheet.left + pad, sheet.bottom - pad - bh, sheet.right - pad, sheet.bottom - pad)
    }

    private fun wrap(line: String, width: Float): List<String> {
        val out = ArrayList<String>(); var cur = ""
        for (word in line.split(' ')) {
            val next = if (cur.isEmpty()) word else "$cur $word"
            if (text.measureText(next) > width && cur.isNotEmpty()) { out.add(cur); cur = word } else cur = next
        }
        if (cur.isNotEmpty()) out.add(cur)
        return out
    }

    private fun close() { if (!closed) { closed = true; onClose() } }

    override fun onTouchEvent(e: MotionEvent): Boolean {
        when (e.actionMasked) {
            MotionEvent.ACTION_DOWN -> { pressed = ok.contains(e.x, e.y); invalidate() }
            MotionEvent.ACTION_CANCEL -> { pressed = false; invalidate() }
            MotionEvent.ACTION_UP -> { val p = pressed; pressed = false; invalidate(); if (p && ok.contains(e.x, e.y)) close() }
        }
        return true
    }

    override fun onKeyDown(keyCode: Int, event: KeyEvent): Boolean = keyCode == KeyEvent.KEYCODE_BACK || super.onKeyDown(keyCode, event)
    override fun onKeyUp(keyCode: Int, event: KeyEvent): Boolean = keyCode == KeyEvent.KEYCODE_BACK || super.onKeyUp(keyCode, event)

    override fun onDraw(c: Canvas) {
        fill.color = Ui.SHADE; c.drawRect(0f, 0f, width.toFloat(), height.toFloat(), fill)
        Ui.sheet(c, sheet, u)
        val pad = u * 0.9f; val left = sheet.left + pad
        text.textAlign = Paint.Align.LEFT; text.typeface = Ui.typeBold; text.color = Ui.GOLD; text.textSize = u * 1.2f
        c.drawText(title.uppercase(), left, sheet.top + pad + u * 1.1f, text)
        text.typeface = Ui.type
        if (page.isNotEmpty()) { text.textAlign = Paint.Align.RIGHT; text.color = Ui.FAINT; text.textSize = u * 0.75f; c.drawText(page, sheet.right - pad, sheet.top + pad + u * 1.05f, text) }
        text.textAlign = Paint.Align.LEFT; text.color = Ui.FG; text.textSize = u * 0.85f
        wrapped.forEachIndexed { i, l -> c.drawText(l, left, sheet.top + pad + u * 1.9f + (i + 0.8f) * u * 1.2f, text) }
        Ui.panel(c, ok, u, pressed)
        text.textAlign = Paint.Align.CENTER; text.color = Ui.FG
        c.drawText(button, ok.centerX(), ok.centerY() + u * 0.3f, text)
    }
}
