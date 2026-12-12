package com.logie.psx

import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.view.KeyEvent
import android.view.MotionEvent
import android.view.View
import kotlin.math.hypot
import kotlin.math.min

/** Translucent on-screen PS1 pad. Reports presses as Android key codes. */
class PadView(context: Context) : View(context) {
    var onKey: ((keyCode: Int, down: Boolean) -> Unit)? = null
    var onMenu: (() -> Unit)? = null

    // libretro names the pad by SNES layout: its B is the bottom face button and A the right one,
    // so PS Cross = B, Circle = A, Square = Y, Triangle = X. Change here if a core disagrees.
    companion object {
        const val CROSS = KeyEvent.KEYCODE_BUTTON_B
        const val CIRCLE = KeyEvent.KEYCODE_BUTTON_A
        const val SQUARE = KeyEvent.KEYCODE_BUTTON_Y
        const val TRIANGLE = KeyEvent.KEYCODE_BUTTON_X
    }

    private class Btn(val key: Int, val rect: RectF, val round: Boolean = false)

    private val btns = ArrayList<Btn>()
    private var menuRect = RectF()
    private var dpadC = Pair(0f, 0f)
    private var dpadR = 0f
    private val pressed = HashSet<Int>()

    private val fill = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL }
    private val line = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; strokeCap = Paint.Cap.ROUND }
    private val txt = Paint(Paint.ANTI_ALIAS_FLAG).apply { textAlign = Paint.Align.CENTER; color = 0xFFFFFFFF.toInt(); isFakeBoldText = true }

    override fun onSizeChanged(w: Int, h: Int, ow: Int, oh: Int) {
        btns.clear()
        val u = min(w, h).toFloat()
        dpadC = Pair(w * 0.15f, h * 0.68f); dpadR = u * 0.2f
        val fc = Pair(w * 0.85f, h * 0.68f); val sp = u * 0.13f; val br = u * 0.075f
        fun face(key: Int, dx: Float, dy: Float) = btns.add(Btn(key, RectF(fc.first + dx - br, fc.second + dy - br, fc.first + dx + br, fc.second + dy + br), true))
        face(TRIANGLE, 0f, -sp); face(CROSS, 0f, sp); face(SQUARE, -sp, 0f); face(CIRCLE, sp, 0f)
        val sw = u * 0.3f; val sh = u * 0.11f; val m = w * 0.03f; val top = h * 0.05f
        btns.add(Btn(KeyEvent.KEYCODE_BUTTON_L2, RectF(m, top, m + sw, top + sh)))
        btns.add(Btn(KeyEvent.KEYCODE_BUTTON_L1, RectF(m, top + sh * 1.2f, m + sw, top + sh * 2.2f)))
        btns.add(Btn(KeyEvent.KEYCODE_BUTTON_R2, RectF(w - m - sw, top, w - m, top + sh)))
        btns.add(Btn(KeyEvent.KEYCODE_BUTTON_R1, RectF(w - m - sw, top + sh * 1.2f, w - m, top + sh * 2.2f)))
        val pw = u * 0.2f; val ph = u * 0.08f; val py = h * 0.88f
        btns.add(Btn(KeyEvent.KEYCODE_BUTTON_SELECT, RectF(w * 0.5f - pw - u * 0.03f, py, w * 0.5f - u * 0.03f, py + ph)))
        btns.add(Btn(KeyEvent.KEYCODE_BUTTON_START, RectF(w * 0.5f + u * 0.03f, py, w * 0.5f + pw + u * 0.03f, py + ph)))
        menuRect = RectF(w * 0.5f - u * 0.07f, h * 0.03f, w * 0.5f + u * 0.07f, h * 0.03f + u * 0.1f)
    }

    private fun dpadKeys(x: Float, y: Float, out: MutableSet<Int>) {
        val dx = x - dpadC.first; val dy = y - dpadC.second
        val d = hypot(dx, dy)
        if (d > dpadR * 1.3f || d < dpadR * 0.18f) return
        if (dx > d * 0.38f) out.add(KeyEvent.KEYCODE_DPAD_RIGHT)
        if (dx < -d * 0.38f) out.add(KeyEvent.KEYCODE_DPAD_LEFT)
        if (dy > d * 0.38f) out.add(KeyEvent.KEYCODE_DPAD_DOWN)
        if (dy < -d * 0.38f) out.add(KeyEvent.KEYCODE_DPAD_UP)
    }

    override fun onTouchEvent(ev: MotionEvent): Boolean {
        val now = HashSet<Int>()
        val up = ev.actionMasked == MotionEvent.ACTION_UP || ev.actionMasked == MotionEvent.ACTION_CANCEL
        if (ev.actionMasked == MotionEvent.ACTION_DOWN) {
            // A touch that starts away from every control falls through to the gesture layer below.
            val x = ev.x; val y = ev.y
            val probe = HashSet<Int>(); dpadKeys(x, y, probe)
            val onBtn = btns.any { b -> val pad = b.rect.width() * 0.12f; x >= b.rect.left - pad && x <= b.rect.right + pad && y >= b.rect.top - pad && y <= b.rect.bottom + pad }
            if (probe.isEmpty() && !onBtn && !menuRect.contains(x, y)) return false
        }
        if (ev.actionMasked == MotionEvent.ACTION_DOWN || ev.actionMasked == MotionEvent.ACTION_POINTER_DOWN) {
            val i = ev.actionIndex
            if (menuRect.contains(ev.getX(i), ev.getY(i))) { onMenu?.invoke(); return true }
        }
        if (!up) {
            for (i in 0 until ev.pointerCount) {
                if (ev.actionMasked == MotionEvent.ACTION_POINTER_UP && i == ev.actionIndex) continue
                val x = ev.getX(i); val y = ev.getY(i)
                dpadKeys(x, y, now)
                // Slightly generous hit area so thumbs sliding between buttons keep contact.
                for (b in btns) {
                    val pad = b.rect.width() * 0.12f
                    if (x >= b.rect.left - pad && x <= b.rect.right + pad && y >= b.rect.top - pad && y <= b.rect.bottom + pad) now.add(b.key)
                }
            }
        }
        for (k in pressed - now) onKey?.invoke(k, false)
        for (k in now - pressed) onKey?.invoke(k, true)
        pressed.clear(); pressed.addAll(now)
        invalidate()
        return true
    }

    private fun a(k: Int) = if (k in pressed) 0xAA else 0x55

    override fun onDraw(c: Canvas) {
        val u = min(width, height).toFloat()
        line.strokeWidth = u * 0.008f
        // D-pad
        val (dx, dy) = dpadC
        val arm = dpadR * 0.62f; val th = dpadR * 0.36f
        for ((key, r) in listOf(
            KeyEvent.KEYCODE_DPAD_UP to RectF(dx - th, dy - dpadR, dx + th, dy - dpadR + arm + th * 0.4f),
            KeyEvent.KEYCODE_DPAD_DOWN to RectF(dx - th, dy + dpadR - arm - th * 0.4f, dx + th, dy + dpadR),
            KeyEvent.KEYCODE_DPAD_LEFT to RectF(dx - dpadR, dy - th, dx - dpadR + arm + th * 0.4f, dy + th),
            KeyEvent.KEYCODE_DPAD_RIGHT to RectF(dx + dpadR - arm - th * 0.4f, dy - th, dx + dpadR, dy + th),
        )) {
            fill.color = 0xFFFFFFFF.toInt(); fill.alpha = a(key) / 2
            c.drawRoundRect(r, th * 0.3f, th * 0.3f, fill)
            line.color = 0xFFFFFFFF.toInt(); line.alpha = 0x70
            c.drawRoundRect(r, th * 0.3f, th * 0.3f, line)
        }
        // Face buttons
        for (b in btns) {
            val cx = b.rect.centerX(); val cy = b.rect.centerY()
            fill.color = 0xFFFFFFFF.toInt(); fill.alpha = a(b.key) / 2
            if (b.round) c.drawCircle(cx, cy, b.rect.width() / 2, fill) else c.drawRoundRect(b.rect, b.rect.height() / 2, b.rect.height() / 2, fill)
            line.color = 0xFFFFFFFF.toInt(); line.alpha = 0x70
            if (b.round) c.drawCircle(cx, cy, b.rect.width() / 2, line) else c.drawRoundRect(b.rect, b.rect.height() / 2, b.rect.height() / 2, line)
            val s = b.rect.width() * 0.22f
            line.strokeWidth = u * 0.012f
            when (b.key) {
                TRIANGLE -> { line.color = 0xFF3DDC84.toInt(); val p = Path().apply { moveTo(cx, cy - s); lineTo(cx + s, cy + s * 0.8f); lineTo(cx - s, cy + s * 0.8f); close() }; c.drawPath(p, line) }
                CIRCLE -> { line.color = 0xFFFF5A5F.toInt(); c.drawCircle(cx, cy, s, line) }
                CROSS -> { line.color = 0xFF5AA9FF.toInt(); c.drawLine(cx - s, cy - s, cx + s, cy + s, line); c.drawLine(cx + s, cy - s, cx - s, cy + s, line) }
                SQUARE -> { line.color = 0xFFF28CC8.toInt(); c.drawRect(cx - s, cy - s, cx + s, cy + s, line) }
                else -> {
                    txt.textSize = b.rect.height() * 0.5f; txt.alpha = 0xCC
                    val label = when (b.key) {
                        KeyEvent.KEYCODE_BUTTON_L1 -> "L1"; KeyEvent.KEYCODE_BUTTON_L2 -> "L2"
                        KeyEvent.KEYCODE_BUTTON_R1 -> "R1"; KeyEvent.KEYCODE_BUTTON_R2 -> "R2"
                        KeyEvent.KEYCODE_BUTTON_SELECT -> "SELECT"; else -> "START"
                    }
                    c.drawText(label, cx, cy + txt.textSize * 0.35f, txt)
                }
            }
            line.strokeWidth = u * 0.008f
        }
        // Menu
        fill.color = 0xFFFFFFFF.toInt(); fill.alpha = 0x40
        c.drawRoundRect(menuRect, menuRect.height() / 2, menuRect.height() / 2, fill)
        line.color = 0xFFFFFFFF.toInt(); line.alpha = 0xB0; line.strokeWidth = u * 0.012f
        val mx = menuRect.centerX(); val my = menuRect.centerY(); val mw = menuRect.height() * 0.28f
        for (o in listOf(-0.2f, 0f, 0.2f)) c.drawLine(mx - mw, my + o * menuRect.height(), mx + mw, my + o * menuRect.height(), line)
    }
}
