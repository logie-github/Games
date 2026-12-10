package com.logie.brink

import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.RectF
import android.os.SystemClock
import android.view.MotionEvent
import android.view.View
import kotlin.math.min

/**
 * Somebody talking: a box along the bottom of the screen with their face, their name ([who]) and a line about them
 * ([sub]), and what they say coming out a letter at a time. A tap finishes the line, the next tap moves to the next
 * one. On the last line the [options] stand in a column above the box; with a single option there is no button and a
 * tap goes on. [gauge] gives how they feel about the player (0 to 100, and the word for it), shown as a bar that
 * moves when it changes. With [seconds] the choice is on a clock, and running out of it is [onPick] with -1.
 */
class TalkView(context: Context, private val face: PromptView.Face, private val who: String, private val sub: String, private val lines: List<String>,
               private val options: List<String>, private val gauge: (() -> Pair<Int, String>)? = null, private val seconds: Float? = null,
               private val onPick: (Int) -> Unit) : View(context) {
    private val box = RectF()
    private val head = RectF()
    private val rects = ArrayList<RectF>()
    private val src = android.graphics.Rect()
    private val dst = RectF()
    private var wrapped: List<List<String>> = emptyList()
    private var line = 0
    private var lineStart = 0L
    private var optionsAt = 0L
    private var pressed = -1
    private var done = false
    private var shownGauge = -1f
    private var u = 1f
    private val text = Paint(Paint.ANTI_ALIAS_FLAG).apply { typeface = Ui.type }
    private val fill = Paint(Paint.ANTI_ALIAS_FLAG)
    private val stroke = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE }
    private val pixels = Paint().apply { isFilterBitmap = false }
    private val said = lines.filter { it.isNotEmpty() }.ifEmpty { listOf("...") }
    private val choosing get() = options.size > 1

    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
        u = min(w, h) / 22f
        val bw = min(w - u * 1.2f, u * 34f); val bh = u * 7.4f
        box.set((w - bw) / 2f, h - bh - u * 0.6f, (w + bw) / 2f, h - u * 0.6f)
        val hs = bh - u * 1.4f
        head.set(box.left + u * 0.7f, box.top + u * 0.7f, box.left + u * 0.7f + hs, box.top + u * 0.7f + hs)
        text.textSize = u * 0.95f
        wrapped = said.map { wrap(it, box.right - head.right - u * 1.7f) }
        rects.clear()
        if (choosing) {
            val ow = min(u * 12f, bw * 0.45f); val oh = min(u * 1.9f, (box.top - u * 1.2f) / options.size - u * 0.3f); val gap = u * 0.3f
            var y = box.top - u * 0.5f - options.size * (oh + gap) + gap
            for (o in options) { rects.add(RectF(box.right - ow, y, box.right, y + oh)); y += oh + gap }
        }
    }

    private fun wrap(s: String, width: Float): List<String> {
        val out = ArrayList<String>(); var cur = ""
        for (word in s.split(' ')) {
            val next = if (cur.isEmpty()) word else "$cur $word"
            if (text.measureText(next) > width && cur.isNotEmpty()) { out.add(cur); cur = word } else cur = next
        }
        if (cur.isNotEmpty()) out.add(cur)
        return out
    }

    private fun letters(now: Long) = ((now - lineStart) / 1000f * SPEED).toInt()
    private fun whole(now: Long) = letters(now) >= said[line].length
    private val last get() = line == said.size - 1
    private fun finish(i: Int) { if (!done) { done = true; onPick(i) } }

    override fun onTouchEvent(e: MotionEvent): Boolean {
        if (done) return true
        val now = SystemClock.uptimeMillis()
        when (e.actionMasked) {
            MotionEvent.ACTION_DOWN -> { pressed = if (last) rects.indexOfFirst { it.contains(e.x, e.y) } else -1; invalidate() }
            MotionEvent.ACTION_CANCEL -> { pressed = -1; invalidate() }
            MotionEvent.ACTION_UP -> {
                val p = pressed; pressed = -1; invalidate()
                if (p >= 0) { if (rects[p].contains(e.x, e.y)) finish(p) }
                else if (!whole(now)) lineStart = now - 60_000L                 // the rest of the line at once
                else if (!last) { line++; lineStart = now }
                else if (!choosing) finish(0)
            }
        }
        return true
    }

    override fun onDraw(c: Canvas) {
        val now = SystemClock.uptimeMillis(); if (lineStart == 0L) lineStart = now
        Ui.sheet(c, box, u)
        // the face, bobbing while the words are still coming
        val t = now / 1000f
        val sway = if (whole(now)) 0f else (Math.sin(t * 9.0) * 0.03f).toFloat()
        // one of the party has a portrait of their own; anybody else is cut from their sprite
        if (!Portraits.draw(c, context.assets, face.model, head, sway)) {
            fill.color = 0xFF141B22.toInt(); c.drawRect(head, fill)
            val s = face.sprites; val body = s.bodyPx("low")
            s.frame(0, false, 0f, src)
            val side = body * 0.38f; val fx = src.left + s.anchorX; val topY = src.top + s.anchorY - body * 1.03f
            src.set((fx - side / 2).toInt(), topY.toInt(), (fx + side / 2).toInt(), (topY + side).toInt())
            val bob = sway * head.height()
            c.save(); c.clipRect(head)
            dst.set(head.left, head.top + head.height() * 0.06f + bob, head.right, head.bottom + head.height() * 0.06f + bob)
            c.drawBitmap(s.atlas(face.model, "low", face.look), src, dst, pixels)
            c.restore()
        }
        stroke.strokeWidth = u * 0.06f; stroke.color = 0xFF3D4B57.toInt(); c.drawRect(head, stroke)

        val left = head.right + u * 0.9f
        text.textAlign = Paint.Align.LEFT; text.typeface = Ui.typeBold; text.color = Ui.FG; text.textSize = u * 1.05f
        c.drawText(who.uppercase(), left, box.top + u * 1.6f, text)
        val nameW = text.measureText(who.uppercase())
        text.typeface = Ui.type; text.color = Ui.DIM; text.textSize = u * 0.7f
        if (sub.isNotEmpty()) c.drawText(sub, left + nameW + u * 0.7f, box.top + u * 1.6f, text)
        // how they feel about the player: a bar that slides to where things stand now
        gauge?.invoke()?.let { (level, word) ->
            if (shownGauge < 0f) shownGauge = level.toFloat()
            shownGauge += (level - shownGauge) * 0.08f
            val gw = u * 6f; val g = RectF(box.right - u * 0.9f - gw, box.top + u * 1.05f, box.right - u * 0.9f, box.top + u * 1.45f)
            fill.color = 0xFF141B22.toInt(); c.drawRect(g, fill)
            val k = (shownGauge / 100f).coerceIn(0f, 1f)
            fill.color = if (word == "HOSTILE" || k < 0.2f) Ui.DANGER else if (k < 0.6f) Ui.GOLD else Ui.PICK
            c.drawRect(g.left, g.top, g.left + gw * k, g.bottom, fill)
            stroke.strokeWidth = u * 0.05f; stroke.color = 0xFF3D4B57.toInt(); c.drawRect(g, stroke)
            val moving = level - shownGauge
            text.textAlign = Paint.Align.RIGHT; text.textSize = u * 0.6f
            text.color = if (moving > 0.5f) Ui.PICK else if (moving < -0.5f) Ui.DANGER else Ui.DIM
            c.drawText(word + (if (moving > 0.5f) "  +" else if (moving < -0.5f) "  -" else ""), g.right, g.bottom + u * 0.75f, text)
            text.textAlign = Paint.Align.LEFT
        }
        // the words
        val full = said[line]; var shown = letters(now).coerceAtMost(full.length)
        val spoken = full.startsWith("“")
        text.color = if (spoken) Ui.FG else Ui.DIM; text.textSize = u * 0.95f
        var y = box.top + u * 3.3f
        for (row in wrapped.getOrElse(line) { emptyList() }) {
            if (shown <= 0) break
            c.drawText(row.take(shown), left, y, text); shown -= row.length + 1; y += u * 1.3f
        }
        if (whole(now)) {
            if (last && optionsAt == 0L) optionsAt = now
            // a mark to tap on, unless there is a choice to make
            if (!(last && choosing) && (now / 400) % 2 == 0L) { text.color = Ui.FG; text.textAlign = Paint.Align.RIGHT; c.drawText("▼", box.right - u * 0.9f, box.bottom - u * 0.8f, text); text.textAlign = Paint.Align.LEFT }
        }
        if (last && choosing) {
            text.textAlign = Paint.Align.CENTER; text.textSize = u * 0.85f
            rects.forEachIndexed { i, r -> Ui.panel(c, r, u, pressed == i); text.color = Ui.FG; c.drawText(options[i], r.centerX(), r.centerY() + u * 0.3f, text) }
            text.textAlign = Paint.Align.LEFT
            if (seconds != null && optionsAt != 0L) {
                val leftS = seconds - (now - optionsAt) / 1000f
                fill.color = if (leftS < seconds * 0.3f) Ui.DANGER else Ui.FG
                c.drawRect(box.left, box.top - u * 0.3f, box.left + box.width() * (leftS / seconds).coerceIn(0f, 1f), box.top - u * 0.12f, fill)
                if (leftS <= 0f) { post { finish(-1) }; return }
            }
        }
        postInvalidateOnAnimation()
    }

    private companion object { const val SPEED = 48f }   // letters a second
}
