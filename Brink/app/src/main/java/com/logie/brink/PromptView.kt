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
                 private val onPick: (Int) -> Unit) : View(context) {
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
        wrapped = lines.flatMap { wrap(it, sw - 2 * pad) }
        val sh = pad + u * 1.7f + wrapped.size * lh + u * 0.5f + options.size * (bh + gap) + pad - gap
        sheet.set((w - sw) / 2f, (h - sh) / 2f, (w + sw) / 2f, (h + sh) / 2f)
        rects.clear()
        var y = sheet.top + pad + u * 1.7f + wrapped.size * lh + u * 0.5f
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
        canvas.drawText(title.uppercase(), sheet.left + pad, sheet.top + pad + u * 0.9f, text)
        text.textSize = u * 0.8f; text.color = DIM
        wrapped.forEachIndexed { i, l -> canvas.drawText(l, sheet.left + pad, sheet.top + pad + u * 1.7f + (i + 0.8f) * u * 1.15f, text) }
        text.textAlign = Paint.Align.CENTER; text.textSize = u * 0.85f; text.color = FG
        rects.forEachIndexed { i, r ->
            fill.color = if (pressed == i) 0xE02A2740.toInt() else 0xB416141F.toInt(); canvas.drawRoundRect(r, u * 0.22f, u * 0.22f, fill)
            stroke.color = if (pressed == i) FG else EDGE; canvas.drawRoundRect(r, u * 0.22f, u * 0.22f, stroke)
            canvas.drawText(options[i], r.centerX(), r.centerY() + u * 0.3f, text)
        }
    }

    private companion object {
        const val FG = 0xFFE8E6F0.toInt()
        const val DIM = 0xFFB4B0C8.toInt()
        const val EDGE = 0xFF5A5780.toInt()
    }
}
