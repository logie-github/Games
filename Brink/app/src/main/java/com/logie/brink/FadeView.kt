package com.logie.brink

import android.content.Context
import android.graphics.Canvas
import android.os.SystemClock
import android.view.MotionEvent
import android.view.View

/** The screen goes to black, holds a moment, and [then] runs with the black still up (the caller takes it down). */
class FadeView(context: Context, private val then: () -> Unit) : View(context) {
    private var start = 0L
    private var done = false
    override fun onTouchEvent(e: MotionEvent) = true
    override fun onDraw(c: Canvas) {
        val now = SystemClock.uptimeMillis(); if (start == 0L) start = now
        val t = (now - start) / 1000f
        c.drawColor(((t / FADE).coerceIn(0f, 1f) * 255).toInt() shl 24)
        if (t >= FADE + HOLD) { if (!done) { done = true; post { then() } } } else postInvalidateOnAnimation()
    }
    private companion object { const val FADE = 0.7f; const val HOLD = 0.9f }
}
