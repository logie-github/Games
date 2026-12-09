package com.logie.brink

import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.RectF
import android.os.SystemClock
import android.view.MotionEvent
import android.view.View
import com.logie.brink.engine.Nerve
import kotlin.math.min

/**
 * A steady hand: a marker sweeps a bar back and forth and a tap stops it. Stopped inside the marked zone ([zone], a
 * share of the bar) [onDone] gets true (and true again for its gold middle third); stopped outside it, or left to run out, false. The result shows for a moment
 * before the screen goes away.
 */
class TimingView(context: Context, private val title: String, private val zone: Float, private val gold: Float = Nerve.GOLD, private val sweep: Float = Nerve.SWEEP, private val onDone: (hit: Boolean, perfect: Boolean) -> Unit) : View(context) {
    private val bar = RectF()
    private val part = RectF()
    private val zoneStart = (0.15f + Math.random().toFloat() * (0.85f - zone - 0.15f).coerceAtLeast(0f)).coerceAtMost(1f - zone)
    private var start = 0L
    private var stoppedAt = -1f
    private var hit = false
    private var perfect = false
    private var stopTime = 0L
    private var done = false
    private var u = 1f
    private val text = Paint(Paint.ANTI_ALIAS_FLAG).apply { typeface = Ui.typeBold; textAlign = Paint.Align.CENTER }
    private val fill = Paint(Paint.ANTI_ALIAS_FLAG)

    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
        u = min(w, h) / 22f
        val bw = min(w - u * 3f, u * 26f)
        bar.set((w - bw) / 2f, h / 2f - u * 0.9f, (w + bw) / 2f, h / 2f + u * 0.9f)
    }

    private var bounce = 0
    private var shownStart = zoneStart
    private var shownZone = zone
    private fun stop(at: Float, now: Long) {
        if (stoppedAt >= 0f) return
        val (zs, zw) = Nerve.shrunk(zoneStart, zone, bounce); shownStart = zs; shownZone = zw
        stoppedAt = at; hit = Nerve.hit(at, zs, zw); perfect = hit && Nerve.perfect(at, zs, zw, gold); stopTime = now
    }

    override fun onTouchEvent(e: MotionEvent): Boolean {
        if (e.actionMasked == MotionEvent.ACTION_DOWN && start != 0L) {
            val now = SystemClock.uptimeMillis(); bounce = Nerve.bounce((now - start) / 1000f, sweep)
            stop(Nerve.marker((now - start) / 1000f, sweep), now); invalidate()
        }
        return true
    }

    override fun onDraw(c: Canvas) {
        val now = SystemClock.uptimeMillis(); if (start == 0L) start = now + LEAD
        val t = ((now - start) / 1000f).coerceAtLeast(0f)
        if (stoppedAt < 0f) { bounce = Nerve.bounce(t, sweep); val (zs, zw) = Nerve.shrunk(zoneStart, zone, bounce); shownStart = zs; shownZone = zw }
        if (stoppedAt < 0f && t >= sweep * Nerve.SWEEPS) { stop(-1f, now); stoppedAt = Nerve.marker(t, sweep); hit = false }
        c.drawColor(Ui.SHADE)
        text.color = Ui.FG; text.textSize = u * 1.5f; text.typeface = Ui.title
        c.drawText(title.uppercase(), width / 2f, bar.top - u * 2.6f, text); text.typeface = Ui.typeBold
        text.color = Ui.DIM; text.textSize = u * 0.8f
        c.drawText(if (stoppedAt < 0f) "TAP WHEN THE MARKER IS IN THE GREEN" else if (perfect) "THEY GIVE WAY COMPLETELY" else if (hit) "THEY GIVE WAY" else "THEY WILL NOT STAND FOR IT", width / 2f, bar.top - u * 1.1f, text)
        fill.color = 0xFF141B22.toInt(); c.drawRect(bar, fill)
        part.set(bar.left + bar.width() * shownStart, bar.top, bar.left + bar.width() * (shownStart + shownZone), bar.bottom)
        fill.color = if (stoppedAt >= 0f && !hit) 0xFF4A5A40.toInt() else Ui.PICK; c.drawRect(part, fill)
        // the gold middle third: the better result
        part.set(bar.left + bar.width() * (shownStart + shownZone * (1f - gold) / 2f), bar.top, bar.left + bar.width() * (shownStart + shownZone * (1f + gold) / 2f), bar.bottom)
        fill.color = if (stoppedAt >= 0f && !perfect) 0xFF6A6038.toInt() else Ui.GOLD; c.drawRect(part, fill)
        Ui.frame(c, bar, u)
        val at = if (stoppedAt >= 0f) stoppedAt else Nerve.marker(t, sweep)
        val x = bar.left + bar.width() * at
        fill.color = if (stoppedAt < 0f) Ui.FG else if (hit) Ui.GOLD else Ui.DANGER
        c.drawRect(x - u * 0.16f, bar.top - u * 0.55f, x + u * 0.16f, bar.bottom + u * 0.55f, fill)
        if (stoppedAt >= 0f) {
            if (now - stopTime >= SHOW) { if (!done) { done = true; val h = hit; val g = perfect; post { onDone(h, g) } } } else postInvalidateOnAnimation()
        } else postInvalidateOnAnimation()
    }

    private companion object { const val LEAD = 450L; const val SHOW = 800L }
}
