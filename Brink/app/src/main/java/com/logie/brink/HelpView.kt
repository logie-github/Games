package com.logie.brink

import android.app.Activity
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.RectF
import android.view.KeyEvent
import android.view.MotionEvent
import android.view.View
import com.logie.brink.engine.Topic
import kotlin.math.min

/**
 * Camp > Help: every tutorial card by its title, the opening ones first. A tap reads the card again; the ones not met
 * yet are listed dimmer and can be read all the same. Upright the list is one column, on its side three.
 */
class HelpView(private val activity: Activity, private val onBack: () -> Unit) : View(activity) {
    private val topics = Topic.values()
    private val rects = Array(topics.size) { RectF() }
    private val backRect = RectF()
    private var pressed: RectF? = null
    private var u = 1f
    private var left = 0f
    private var right = 0f
    private val text = Paint(Paint.ANTI_ALIAS_FLAG).apply { typeface = Ui.type }

    init { isFocusable = true; isFocusableInTouchMode = true }
    override fun onAttachedToWindow() { super.onAttachedToWindow(); requestFocus() }

    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
        u = min(w, h) / 22f
        val cw = min(w - u * 2f, u * 34f); left = (w - cw) / 2f; right = left + cw
        backRect.set(right - u * 6f, u * 1.0f, right, u * 3.2f)
        val cols = if (w > h) 3 else 1; val rows = (topics.size + cols - 1) / cols
        val top = u * 5.6f; val gap = u * 0.35f; val colGap = u * 0.5f
        val rh = min(u * 1.9f, (h - top - u * 0.6f + gap) / rows - gap)
        val colW = (cw - colGap * (cols - 1)) / cols
        // filled down each column in turn, so the opening cards stay together at the start
        for (i in topics.indices) {
            val col = i / rows; val row = i % rows
            val x = left + col * (colW + colGap); val y = top + row * (rh + gap)
            rects[i].set(x, y, x + colW, y + rh)
        }
    }

    override fun onTouchEvent(e: MotionEvent): Boolean {
        when (e.actionMasked) {
            MotionEvent.ACTION_DOWN -> { pressed = rects.firstOrNull { it.contains(e.x, e.y) } ?: backRect.takeIf { it.contains(e.x, e.y) }; invalidate() }
            MotionEvent.ACTION_CANCEL -> { pressed = null; invalidate() }
            MotionEvent.ACTION_UP -> {
                val p = pressed; pressed = null; invalidate()
                if (p == null || !p.contains(e.x, e.y)) return true
                if (p === backRect) onBack() else Tutorial.read(activity, topics[rects.indexOf(p)]) { requestFocus(); invalidate() }
            }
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
        c.drawText("HELP", left, u * 2.6f, text); text.typeface = Ui.type
        text.textSize = u * 0.8f; text.color = Ui.DIM
        fit(c, "Everything the game explains, to read again. A tap opens a card.", left, u * 4.3f, right - left)
        text.textSize = u * 1.05f; text.color = if (pressed === backRect) Ui.FG else Ui.DIM
        c.drawText("< Back", backRect.left, backRect.centerY() + u * 0.38f, text)
        topics.forEachIndexed { i, t ->
            val r = rects[i]
            Ui.panel(c, r, u, pressed === r)
            text.textSize = min(u * 0.85f, r.height() * 0.5f)
            text.color = if (t.opening) Ui.GOLD else if (Tutorial.seen(activity, t)) Ui.FG else Ui.DIM
            fit(c, t.title, r.left + u * 0.8f, r.centerY() + text.textSize * 0.36f, r.width() - u * 1.6f)
        }
    }

    /** Draws [s] at the paint's size, or smaller when it would not fit in [room]. */
    private fun fit(c: Canvas, s: String, x: Float, y: Float, room: Float) {
        val size = text.textSize
        val w = text.measureText(s); if (w > room) text.textSize = size * room / w
        c.drawText(s, x, y, text); text.textSize = size
    }
}
