package com.logie.brink

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path
import android.os.SystemClock
import android.view.MotionEvent
import android.view.View
import kotlin.math.hypot
import kotlin.math.min

/**
 * The screen closes in a circle to black, a card with [title] (and [sub] under it) shows for a moment, and the circle
 * opens again on whatever [mid] put up while it was shut. It lies over everything and takes every touch; [done] runs
 * when it has opened, and is where the caller takes it away.
 */
class Curtain(context: Context, private val title: String, private val sub: String, private val mid: () -> Unit, private val done: () -> Unit) : View(context) {
    private var start = 0L
    private var swapped = false
    private var finished = false
    private val fill = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.BLACK }
    private val text = Paint(Paint.ANTI_ALIAS_FLAG).apply { textAlign = Paint.Align.CENTER }
    private val hole = Path()

    override fun onTouchEvent(e: MotionEvent) = true

    override fun onDraw(c: Canvas) {
        val now = SystemClock.uptimeMillis(); if (start == 0L) start = now
        val t = (now - start).toFloat()
        if (t >= CLOSE && !swapped) { swapped = true; mid() }
        // how open the circle is: 1 at the ends, 0 while the card is up
        val open = when {
            t < CLOSE -> 1f - t / CLOSE
            t < CLOSE + HOLD -> 0f
            else -> ((t - CLOSE - HOLD) / OPEN).coerceAtMost(1f)
        }
        val w = width.toFloat(); val h = height.toFloat()
        if (open <= 0f) c.drawRect(0f, 0f, w, h, fill)
        else {
            hole.rewind(); hole.fillType = Path.FillType.EVEN_ODD
            hole.addRect(0f, 0f, w, h, Path.Direction.CW)
            hole.addCircle(w / 2f, h / 2f, hypot(w, h) / 2f * open * open, Path.Direction.CW)
            c.drawPath(hole, fill)
        }
        if (t >= CLOSE * 0.7f && t < CLOSE + HOLD) {
            val u = min(w, h) / 22f
            val k = min(((t - CLOSE * 0.7f) / 220f).coerceIn(0f, 1f), ((CLOSE + HOLD - t) / 220f).coerceIn(0f, 1f))
            text.typeface = Ui.title; text.textSize = u * 2.6f; text.color = Ui.FG; text.alpha = (255 * k).toInt()
            c.drawText(title, w / 2f, h / 2f + u * (1f - k) * 0.6f, text)
            if (sub.isNotEmpty()) { text.typeface = Ui.type; text.textSize = u * 0.9f; text.color = Ui.DIM; text.alpha = (255 * k).toInt(); c.drawText(sub, w / 2f, h / 2f + u * 1.9f, text) }
        }
        if (t >= CLOSE + HOLD + OPEN) { if (!finished) { finished = true; post { done() } } } else postInvalidateOnAnimation()
    }

    private companion object { const val CLOSE = 380f; const val HOLD = 950f; const val OPEN = 420f }   // milliseconds
}
