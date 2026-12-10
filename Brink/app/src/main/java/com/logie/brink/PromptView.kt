package com.logie.brink

import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Typeface
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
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
    private val text = Paint(Paint.ANTI_ALIAS_FLAG).apply { typeface = Ui.type }
    private val fill = Paint(Paint.ANTI_ALIAS_FLAG)
    private val stroke = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE }

    /** How much the rows are squeezed to fit the screen (1 when there is room), and the line height that goes with it. */
    private var k = 1f
    private var lh = 1f

    /**
     * Lays the sheet out so that it fits the screen whatever the number of choices: one column while that fits; with
     * four or more choices that do not, a wider sheet with the choices in two columns (an odd last one spans both);
     * and if that is still too tall, lines and buttons are squeezed (to no less than 0.55 of their size).
     */
    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
        u = min(w, h) / 22f
        val pad = u * 0.9f; val room = h - u * 0.8f
        val hw = if (face == null) 0f else u * 5.2f
        var cols = 1; var sw = min(u * 17f, w - u * 0.8f); var rows = options.size; var top = 0f; var bh = 0f; var gap = 0f
        fun measure(): Float {
            bh = u * 1.9f * k; gap = u * 0.45f * k; lh = u * 1.15f * (0.5f + 0.5f * k)
            text.textSize = u * 0.8f * (0.5f + 0.5f * k)
            wrapped = lines.flatMap { wrap(it, sw - 2 * pad - (if (face == null) 0f else hw + u * 0.8f)) }
            rows = (options.size + cols - 1) / cols
            top = maxOf(u * 1.7f + wrapped.size * lh, if (face == null) 0f else hw)
            return pad + top + u * 0.5f + rows * (bh + gap) + pad - gap
        }
        k = 1f; var sh = measure()
        if (sh > room && options.size >= 4) { cols = 2; sw = min(u * 30f, w - u * 0.8f); sh = measure() }
        if (sh > room) { k = ((room - (sh - rows * (bh + gap))) / (rows * (bh + gap))).coerceIn(0.55f, 1f); sh = measure()
            if (sh > room) { k = (k * room / sh).coerceIn(0.55f, 1f); sh = measure() } }
        sheet.set((w - sw) / 2f, (h - sh) / 2f, (w + sw) / 2f, (h + sh) / 2f)
        keepClear(w)
        rects.clear()
        head.set(sheet.left + pad, sheet.top + pad, sheet.left + pad + hw, sheet.top + pad + hw)
        val y0 = sheet.top + pad + top + u * 0.5f; val cg = u * 0.5f; val cw = (sw - 2 * pad - cg * (cols - 1)) / cols
        options.forEachIndexed { i, _ ->
            val row = i / cols; val col = i % cols; val y = y0 + row * (bh + gap)
            val wide = cols > 1 && i == options.size - 1 && col == 0
            val x = sheet.left + pad + col * (cw + cg)
            rects.add(RectF(x, y, if (wide) sheet.right - pad else x + cw, y + bh))
        }
    }

    /**
     * Over the road ([RoadScene] under this sheet), the sheet moves aside off the party standing in the foreground:
     * to the right of them if it fits there, else to the left, else it stays in the middle.
     */
    private fun keepClear(w: Int) {
        val p = parent as? ViewGroup ?: return
        val road = (0 until p.indexOfChild(this)).map { p.getChildAt(it) }.lastOrNull { it is RoadScene } as? RoadScene ?: return
        val them = RectF()
        if (!road.figures(them) || !RectF.intersects(them, sheet)) return
        val gap = u * 0.6f; val edge = u * 0.4f
        when {
            them.right + gap + sheet.width() <= w - edge -> sheet.offsetTo(them.right + gap, sheet.top)
            them.left - gap - sheet.width() >= edge -> sheet.offsetTo(them.left - gap - sheet.width(), sheet.top)
        }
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
        Ui.sheet(canvas, sheet, u); stroke.strokeWidth = u * 0.05f
        val pad = u * 0.9f
        text.textAlign = Paint.Align.LEFT; text.color = FG; text.textSize = u * 1.2f
        canvas.drawText(title.uppercase(), textLeft, sheet.top + pad + u * 0.9f, text)
        face?.let { drawHead(canvas, it) }
        text.textSize = u * 0.8f * (0.5f + 0.5f * k); text.color = DIM
        wrapped.forEachIndexed { i, l -> canvas.drawText(l, textLeft, sheet.top + pad + u * 1.7f + (i + 0.8f) * lh, text) }
        text.textAlign = Paint.Align.CENTER; text.color = FG
        rects.forEachIndexed { i, r ->
            Ui.panel(canvas, r, u, pressed == i)
            // a label too long for its button is drawn smaller
            val size = u * 0.85f * (0.6f + 0.4f * k); text.textSize = size
            val tw = text.measureText(options[i]); if (tw > r.width() - u * 0.6f && tw > 0f) text.textSize = size * (r.width() - u * 0.6f) / tw
            canvas.drawText(options[i], r.centerX(), r.centerY() + text.textSize * 0.35f, text)
        }
    }

    /** The speaker's head and shoulders, cut from their standing frame facing the lens, rising and falling as they talk. */
    private fun drawHead(canvas: Canvas, f: Face) {
        val t = android.os.SystemClock.uptimeMillis() / 1000f
        val sway = (Math.sin(t * 5.2) * 0.022f + Math.sin(t * 1.7) * 0.012f).toFloat()
        // one of the party has a portrait of their own
        if (Portraits.draw(canvas, context.assets, f.model, head, sway)) {
            stroke.color = EDGE; canvas.drawRect(head, stroke); postInvalidateOnAnimation(); return
        }
        fill.color = 0xFF141B22.toInt(); canvas.drawRect(head, fill)
        val s = f.sprites; val body = s.bodyPx("low")
        s.frame(0, false, 0f, src)
        // the top 38% of the body, a square around the head
        val side = body * 0.38f; val cx = src.left + s.anchorX; val topY = src.top + s.anchorY - body * 1.03f
        src.set((cx - side / 2).toInt(), topY.toInt(), (cx + side / 2).toInt(), (topY + side).toInt())
        val bob = sway * head.height()
        canvas.save(); canvas.clipRect(head)
        dst.set(head.left, head.top + head.height() * 0.06f + bob, head.right, head.bottom + head.height() * 0.06f + bob)
        canvas.drawBitmap(s.atlas(f.model, "low", f.look), src, dst, pixels)
        canvas.restore()
        stroke.color = EDGE; canvas.drawRect(head, stroke)
        postInvalidateOnAnimation()
    }

    private companion object {
        const val FG = 0xFFEDF1F4.toInt()
        const val DIM = 0xFFB3BEC7.toInt()
        const val EDGE = 0xFF3D4B57.toInt()
    }
}
