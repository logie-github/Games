package com.logie.brink

import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Typeface
import android.os.SystemClock
import android.view.MotionEvent
import android.view.View
import kotlin.math.ceil
import kotlin.math.min
import kotlin.math.sin

/**
 * The moment of meeting somebody: HOSTILE on the left, FRIENDLY on the right, and underneath the one speaking (head
 * and shoulders, bobbing) with what they just said. When they came up to the player there is a countdown in the
 * middle, and running out of it leaves the choice to them ([onPick] with null).
 */
class StanceView(context: Context, private val face: PromptView.Face, private val title: String, private val line: String,
                 private val seconds: Float?, private val onPick: (hostile: Boolean?) -> Unit) : View(context) {
    private val left = RectF()
    private val right = RectF()
    private val head = RectF()
    private val src = android.graphics.Rect()
    private val dst = RectF()
    private var pressed: RectF? = null
    private var done = false
    private var start = 0L
    private var u = 1f
    private val text = Paint(Paint.ANTI_ALIAS_FLAG).apply { typeface = Typeface.create(Typeface.MONOSPACE, Typeface.BOLD) }
    private val fill = Paint(Paint.ANTI_ALIAS_FLAG)
    private val stroke = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE }
    private val pixels = Paint().apply { isFilterBitmap = false }

    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
        u = min(w, h) / 22f
        val bw = min(w * 0.3f, u * 11f); val top = h * 0.16f; val bh = h * 0.34f
        left.set(w / 2f - u * 3.6f - bw, top, w / 2f - u * 3.6f, top + bh)
        right.set(w / 2f + u * 3.6f, top, w / 2f + u * 3.6f + bw, top + bh)
        val hs = u * 5.2f
        head.set(left.left, h * 0.62f, left.left + hs, h * 0.62f + hs)
    }

    private fun finish(hostile: Boolean?) { if (!done) { done = true; onPick(hostile) } }

    override fun onTouchEvent(e: MotionEvent): Boolean {
        if (done) return true
        when (e.actionMasked) {
            MotionEvent.ACTION_DOWN -> { pressed = left.takeIf { it.contains(e.x, e.y) } ?: right.takeIf { it.contains(e.x, e.y) }; invalidate() }
            MotionEvent.ACTION_CANCEL -> pressed = null
            MotionEvent.ACTION_UP -> { val p = pressed; pressed = null; if (p != null && p.contains(e.x, e.y)) finish(p === left) }
        }
        return true
    }

    override fun onDraw(c: Canvas) {
        val now = SystemClock.uptimeMillis(); if (start == 0L) start = now
        c.drawColor(0xB0000000.toInt())
        for ((r, label, colour) in listOf(Triple(left, "HOSTILE", RED), Triple(right, "FRIENDLY", GREEN))) {
            fill.color = if (pressed === r) (colour and 0x00FFFFFF) or 0x66000000 else 0xD016141F.toInt(); c.drawRoundRect(r, u * 0.4f, u * 0.4f, fill)
            stroke.strokeWidth = u * 0.12f; stroke.color = colour; c.drawRoundRect(r, u * 0.4f, u * 0.4f, stroke)
            text.textAlign = Paint.Align.CENTER; text.color = colour; text.textSize = u * 1.5f
            c.drawText(label, r.centerX(), r.centerY() + u * 0.5f, text)
        }
        if (seconds != null) {
            val leftS = seconds - (now - start) / 1000f
            val cx = width / 2f; val cy = left.centerY(); val rad = u * 2.6f
            fill.color = 0xD016141F.toInt(); c.drawCircle(cx, cy, rad, fill)
            stroke.strokeWidth = u * 0.3f; stroke.color = 0xFF3A3850.toInt(); c.drawCircle(cx, cy, rad, stroke)
            stroke.color = if (leftS < 1f) RED else FG
            c.drawArc(cx - rad, cy - rad, cx + rad, cy + rad, -90f, 360f * (leftS / seconds).coerceIn(0f, 1f), false, stroke)
            text.color = stroke.color; text.textSize = u * 2.8f
            c.drawText("${ceil(leftS.coerceAtLeast(0f)).toInt()}", cx, cy + u * 1.0f, text)
            if (leftS <= 0f) { post { finish(null) }; return }
        }
        // the speaker and the line
        fill.color = 0xFF24222E.toInt(); c.drawRect(head, fill)
        val s = face.sprites; val body = s.bodyPx("low")
        s.frame(0, false, 0f, src)
        val side = body * 0.38f; val fx = src.left + s.anchorX; val topY = src.top + s.anchorY - body * 1.03f
        src.set((fx - side / 2).toInt(), topY.toInt(), (fx + side / 2).toInt(), (topY + side).toInt())
        val t = now / 1000f
        val bob = (sin(t * 5.2f) * 0.022f + sin(t * 1.7f) * 0.012f) * head.height()
        c.save(); c.clipRect(head)
        dst.set(head.left, head.top + head.height() * 0.06f + bob, head.right, head.bottom + head.height() * 0.06f + bob)
        c.drawBitmap(s.atlas(face.model, "low", face.look), src, dst, pixels)
        c.restore()
        stroke.strokeWidth = u * 0.06f; stroke.color = 0xFF5A5780.toInt(); c.drawRect(head, stroke)
        text.textAlign = Paint.Align.LEFT; text.color = DIM; text.textSize = u * 0.8f
        c.drawText(title.uppercase(), head.right + u * 0.9f, head.top + u * 1.0f, text)
        text.color = FG; text.textSize = u * 1.05f
        var y = head.top + u * 2.6f
        for (l in wrap("“$line”", right.right - head.right - u * 0.9f)) { c.drawText(l, head.right + u * 0.9f, y, text); y += u * 1.45f }
        postInvalidateOnAnimation()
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

    private companion object {
        const val FG = 0xFFE8E6F0.toInt()
        const val DIM = 0xFF9A96B0.toInt()
        const val RED = 0xFFE06060.toInt()
        const val GREEN = 0xFF60D080.toInt()
    }
}
