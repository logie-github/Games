package com.logie.brink

import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Typeface
import android.view.MotionEvent
import android.view.View
import kotlin.math.min

/**
 * A sheet over whatever is on screen: a title, a few lines, and a column of choices. It takes every touch until one
 * of the choices is made. Meeting survivors runs on these; the lines are where their dialogue goes.
 */
class PromptView(context: Context, private val title: String, private val lines: List<String>, private val options: List<String>,
                 /** The one speaking, shown from the chest up and bobbing a little; null for a plain notice. */
                 private val face: Face? = null,
                 private val onPick: (Int) -> Unit) : View(context) {
    class Face(val sprites: ZombieSprites, val model: String, val look: com.logie.brink.engine.Look)
    private val head = RectF()
    private val src = android.graphics.Rect()
    private val dst = RectF()
    private val pixels = Paint().apply { isFilterBitmap = false }
    private val textLeft get() = if (face == null) sheet.left + u * 0.9f else head.right + u * 0.8f
    private val sheet = RectF()
    private val rects = ArrayList<RectF>()
    private var wrapped: List<String> = emptyList()
    private var pressed = -1
    private var u = 1f
    private val text = Paint(Paint.ANTI_ALIAS_FLAG).apply { typeface = Typeface.MONOSPACE }
    private val fill = Paint(Paint.ANTI_ALIAS_FLAG)
    private val stroke = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE }

    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
        u = min(w, h) / 22f
        val sw = u * 17f; val pad = u * 0.9f; val bh = u * 1.9f; val gap = u * 0.45f; val lh = u * 1.15f
        text.textSize = u * 0.8f
        val hw = if (face == null) 0f else u * 5.2f
        wrapped = lines.flatMap { wrap(it, sw - 2 * pad - (if (face == null) 0f else hw + u * 0.8f)) }
        val top = maxOf(u * 1.7f + wrapped.size * lh, if (face == null) 0f else hw)
        val sh = pad + top + u * 0.5f + options.size * (bh + gap) + pad - gap
        sheet.set((w - sw) / 2f, (h - sh) / 2f, (w + sw) / 2f, (h + sh) / 2f)
        rects.clear()
        head.set(sheet.left + pad, sheet.top + pad, sheet.left + pad + hw, sheet.top + pad + hw)
        var y = sheet.top + pad + top + u * 0.5f
        for (o in options) { rects.add(RectF(sheet.left + pad, y, sheet.right - pad, y + bh)); y += bh + gap }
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

    override fun onTouchEvent(e: MotionEvent): Boolean {
        when (e.actionMasked) {
            MotionEvent.ACTION_DOWN -> { pressed = rects.indexOfFirst { it.contains(e.x, e.y) }; invalidate() }
            MotionEvent.ACTION_CANCEL -> { pressed = -1; invalidate() }
            MotionEvent.ACTION_UP -> {
                val p = pressed; pressed = -1; invalidate()
                if (p >= 0 && rects[p].contains(e.x, e.y)) onPick(p)
            }
        }
        return true
    }

    override fun onDraw(canvas: Canvas) {
        fill.color = 0x99000000.toInt(); canvas.drawRect(0f, 0f, width.toFloat(), height.toFloat(), fill)
        fill.color = 0xF016141F.toInt(); canvas.drawRoundRect(sheet, u * 0.3f, u * 0.3f, fill)
        stroke.strokeWidth = u * 0.05f; stroke.color = EDGE; canvas.drawRoundRect(sheet, u * 0.3f, u * 0.3f, stroke)
        val pad = u * 0.9f
        text.textAlign = Paint.Align.LEFT; text.color = FG; text.textSize = u * 1.2f
        canvas.drawText(title.uppercase(), textLeft, sheet.top + pad + u * 0.9f, text)
        face?.let { drawHead(canvas, it) }
        text.textSize = u * 0.8f; text.color = DIM
        wrapped.forEachIndexed { i, l -> canvas.drawText(l, textLeft, sheet.top + pad + u * 1.7f + (i + 0.8f) * u * 1.15f, text) }
        text.textAlign = Paint.Align.CENTER; text.textSize = u * 0.85f; text.color = FG
        rects.forEachIndexed { i, r ->
            fill.color = if (pressed == i) 0xE02A2740.toInt() else 0xB416141F.toInt(); canvas.drawRoundRect(r, u * 0.22f, u * 0.22f, fill)
            stroke.color = if (pressed == i) FG else EDGE; canvas.drawRoundRect(r, u * 0.22f, u * 0.22f, stroke)
            canvas.drawText(options[i], r.centerX(), r.centerY() + u * 0.3f, text)
        }
    }

    /** The speaker's head and shoulders, cut from their standing frame facing the lens, rising and falling as they talk. */
    private fun drawHead(canvas: Canvas, f: Face) {
        fill.color = 0xFF24222E.toInt(); canvas.drawRect(head, fill)
        val s = f.sprites; val body = s.bodyPx("low")
        s.frame(0, false, 0f, src)
        // the top 38% of the body, a square around the head
        val side = body * 0.38f; val cx = src.left + s.anchorX; val topY = src.top + s.anchorY - body * 1.03f
        src.set((cx - side / 2).toInt(), topY.toInt(), (cx + side / 2).toInt(), (topY + side).toInt())
        val t = android.os.SystemClock.uptimeMillis() / 1000f
        val bob = (Math.sin(t * 5.2) * 0.022f + Math.sin(t * 1.7) * 0.012f).toFloat() * head.height()
        canvas.save(); canvas.clipRect(head)
        dst.set(head.left, head.top + head.height() * 0.06f + bob, head.right, head.bottom + head.height() * 0.06f + bob)
        canvas.drawBitmap(s.atlas(f.model, "low", f.look), src, dst, pixels)
        canvas.restore()
        stroke.color = EDGE; canvas.drawRect(head, stroke)
        postInvalidateOnAnimation()
    }

    private companion object {
        const val FG = 0xFFE8E6F0.toInt()
        const val DIM = 0xFFB4B0C8.toInt()
        const val EDGE = 0xFF5A5780.toInt()
    }
}
