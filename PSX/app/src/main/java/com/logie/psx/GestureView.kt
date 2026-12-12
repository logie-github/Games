package com.logie.psx

import android.content.Context
import android.os.Handler
import android.os.Looper
import android.view.KeyEvent
import android.view.MotionEvent
import android.view.View
import android.view.ViewConfiguration
import kotlin.math.abs

/**
 * Touch gestures anywhere on the screen that is not a pad control:
 *   tap = Cross, hold = Circle (held while the finger stays down), double tap = Square,
 *   tap then hold = Triangle (held), swipe = D-pad direction.
 * A lone tap fires after [DOUBLE_MS] so a second tap can turn it into a double tap.
 */
class GestureView(context: Context) : View(context) {
    var onKey: ((keyCode: Int, down: Boolean) -> Unit)? = null
    /** True when a touch at this screen position belongs to a control underneath (the on-screen pad). */
    var passThrough: ((x: Float, y: Float) -> Boolean)? = null

    // Button each gesture presses; 0 = does nothing.
    var tapKey = CROSS
    var holdKey = CIRCLE
    var doubleKey = SQUARE
    var tapHoldKey = TRIANGLE
    var swipeDpad = true

    companion object {
        const val CROSS = 1; const val CIRCLE = 2; const val SQUARE = 3; const val TRIANGLE = 4
        const val UP = 5; const val DOWN = 6; const val LEFT = 7; const val RIGHT = 8
        const val L1 = 9; const val R1 = 10; const val L2 = 11; const val R2 = 12; const val START = 13; const val SELECT = 14
        const val DOUBLE_MS = 220L   // window for the second tap
        const val HOLD_MS = 300L     // press longer than this is a hold
        const val PULSE_MS = 90L     // how long a tap keeps its button down
    }

    private val h = Handler(Looper.getMainLooper())
    private val slop = ViewConfiguration.get(context).scaledTouchSlop * 2f
    private var downX = 0f; private var downY = 0f
    private var moved = false
    private var held = 0                  // key currently held by a long press, or 0
    private var second = false            // this touch is the second of a tap pair
    private var lastTapUp = 0L
    private var pendingCross: Runnable? = null
    private var holdCheck: Runnable? = null
    private var longPress = false

    private fun pulse(key: Int) {
        if (key == 0) return
        onKey?.invoke(key, true)
        h.postDelayed({ onKey?.invoke(key, false) }, PULSE_MS)
    }

    override fun onTouchEvent(ev: MotionEvent): Boolean {
        when (ev.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                if (passThrough?.invoke(ev.rawX, ev.rawY) == true) return false
                downX = ev.x; downY = ev.y; moved = false; longPress = false
                val now = ev.eventTime
                second = pendingCross != null && now - lastTapUp <= DOUBLE_MS
                if (second) { pendingCross?.let { h.removeCallbacks(it) }; pendingCross = null }
                val key = if (second) tapHoldKey else holdKey
                holdCheck = Runnable {
                    if (!moved) { longPress = true; if (key != 0) { held = key; onKey?.invoke(key, true) } }
                }.also { h.postDelayed(it, HOLD_MS) }
            }
            MotionEvent.ACTION_MOVE -> if (!moved && held == 0) {
                val dx = ev.x - downX; val dy = ev.y - downY
                if (abs(dx) > slop || abs(dy) > slop) {
                    moved = true
                    holdCheck?.let { h.removeCallbacks(it) }
                    if (!swipeDpad) return true
                    val key = if (abs(dx) > abs(dy)) (if (dx > 0) RIGHT else LEFT)
                              else (if (dy > 0) DOWN else UP)
                    pulse(key)
                    second = false
                }
            }
            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                holdCheck?.let { h.removeCallbacks(it) }
                if (held != 0) { onKey?.invoke(held, false); held = 0 }
                else if (!moved && !longPress && ev.actionMasked == MotionEvent.ACTION_UP) {
                    if (second) { pulse(doubleKey); lastTapUp = 0L }
                    else {
                        lastTapUp = ev.eventTime
                        pendingCross = Runnable { pendingCross = null; pulse(tapKey) }.also { h.postDelayed(it, DOUBLE_MS) }
                    }
                }
                second = false
            }
        }
        return true
    }
}
