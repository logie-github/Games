package com.logie.brink

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Shader
import android.graphics.Typeface
import android.os.SystemClock
import android.view.MotionEvent
import android.view.View
import kotlin.math.hypot
import kotlin.math.min

/**
 * The updater as the player sees it, drawn over a screen: a pill under the top-right button whenever a newer build
 * is out (and while it downloads), and a panel with what is new, a Download button, the progress, and the Install
 * button that leads to the system's own confirmation. The panel opens by itself the first time a build is found.
 */
class UpdateOverlay(private val view: View, private val context: Context) {
    private var open = false
    private val pill = RectF()
    private val sheet = RectF()
    private class Button(val label: String, val rect: RectF, val run: () -> Unit)
    private val buttons = ArrayList<Button>()
    private var pressed: RectF? = null
    private var downX = 0f
    private var downY = 0f
    private var u = 1f

    private val fill = Paint(Paint.ANTI_ALIAS_FLAG)
    private val stroke = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE }
    private val text = Paint(Paint.ANTI_ALIAS_FLAG).apply { typeface = Typeface.MONOSPACE }

    /** Start listening; call when the screen appears. */
    fun attach() {
        Updater.listener = { s -> onState(s) }
        Updater.check(context)
        onState(Updater.state)
    }

    fun detach() { Updater.listener = null }

    private fun onState(s: Updater.State) {
        if (s.phase == Updater.Phase.AVAILABLE || s.phase == Updater.Phase.READY) {
            if (!announced) { announced = true; open = true }                 // say so once per launch, then leave it to the pill
        }
        if (!s.pending) open = false
        view.invalidate()
    }

    /** Draws the pill and, when open, the panel. [anchor] is the button the pill hangs under; [unit] is the screen's layout unit. */
    fun draw(c: Canvas, w: Int, h: Int, unit: Float, anchor: RectF) {
        val s = Updater.state
        u = unit
        if (!s.pending) return
        // the pill
        val label = when (s.phase) {
            Updater.Phase.AVAILABLE -> "UPDATE AVAILABLE"
            Updater.Phase.DOWNLOADING -> "DOWNLOADING ${(s.progress * 100).toInt()}%"
            Updater.Phase.READY -> "READY TO INSTALL"
            Updater.Phase.INSTALLING -> "INSTALLING..."
            else -> "UPDATE FAILED"
        }
        pill.set(anchor.right - u * 10.5f, anchor.bottom + u * 0.5f, anchor.right, anchor.bottom + u * 1.9f)
        val pulse = if (s.phase == Updater.Phase.AVAILABLE || s.phase == Updater.Phase.READY) 0.6f + 0.4f * Math.sin(SystemClock.uptimeMillis() / 300.0).toFloat() else 1f
        val tint = if (s.phase == Updater.Phase.FAILED) 0xFFE05050.toInt() else 0xFFFFC040.toInt()
        fill.color = (((0x60 * pulse).toInt() shl 24) or (tint and 0xFFFFFF)); c.drawRoundRect(pill, u * 0.7f, u * 0.7f, fill)
        stroke.color = tint; stroke.strokeWidth = u * 0.1f; c.drawRoundRect(pill, u * 0.7f, u * 0.7f, stroke)
        if (s.phase == Updater.Phase.DOWNLOADING) { fill.color = 0x66FFC040; c.drawRoundRect(RectF(pill.left, pill.top, pill.left + pill.width() * s.progress, pill.bottom), u * 0.7f, u * 0.7f, fill) }
        text.textAlign = Paint.Align.CENTER; text.textSize = u * 0.72f; text.color = Color.WHITE
        c.drawText(label, pill.centerX(), pill.centerY() + u * 0.26f, text)
        if (s.phase == Updater.Phase.AVAILABLE || s.phase == Updater.Phase.READY || s.phase == Updater.Phase.FAILED || s.phase == Updater.Phase.DOWNLOADING) view.postInvalidateOnAnimation()
        if (open) drawPanel(c, w, h, s)
    }

    private fun drawPanel(c: Canvas, w: Int, h: Int, s: Updater.State) {
        val (title, lines, actions) = content(s)
        buttons.clear()
        val width = min(u * 19f, w * 0.9f); val pad = u * 0.9f; val rowH = u * 0.95f; val bh = u * 1.9f; val gap = u * 0.4f
        val bar = s.phase == Updater.Phase.DOWNLOADING
        val height = pad + u * 1.9f + lines.size * rowH + (if (bar) u * 1.8f else 0f) + u * 0.6f + actions.size * (bh + gap) + pad - gap
        sheet.set((w - width) / 2f, (h - height) / 2f, (w + width) / 2f, (h + height) / 2f)
        fill.color = 0x99000000.toInt(); c.drawRect(0f, 0f, w.toFloat(), h.toFloat(), fill)
        fill.shader = LinearGradient(0f, sheet.top, 0f, sheet.bottom, 0xFF22262E.toInt(), 0xFF101218.toInt(), Shader.TileMode.CLAMP)
        c.drawRoundRect(sheet, u * 0.3f, u * 0.3f, fill); fill.shader = null
        stroke.color = 0xFFFFC040.toInt(); stroke.strokeWidth = u * 0.12f; c.drawRoundRect(sheet, u * 0.3f, u * 0.3f, stroke)
        text.textAlign = Paint.Align.LEFT; text.color = Color.WHITE; text.textSize = u * 1.2f
        c.drawText(title, sheet.left + pad, sheet.top + pad + u * 0.9f, text)
        var y = sheet.top + pad + u * 1.9f + rowH * 0.7f
        text.textSize = u * 0.72f
        for (l in lines) {
            text.color = if (l.startsWith("!")) 0xFFFF8A70.toInt() else if (l.startsWith("·")) 0xFFC8C4DC.toInt() else 0xFF9A96B0.toInt()
            c.drawText(l.removePrefix("!"), sheet.left + pad, y, text); y += rowH
        }
        if (bar) {
            val r = RectF(sheet.left + pad, y - rowH * 0.3f, sheet.right - pad, y - rowH * 0.3f + u * 0.7f)
            fill.color = 0xFF2A2C36.toInt(); c.drawRect(r, fill)
            fill.color = 0xFFFFC040.toInt(); c.drawRect(r.left, r.top, r.left + r.width() * s.progress, r.bottom, fill)
            y += u * 1.8f
        }
        y += u * 0.1f
        for ((label, run) in actions) {
            val r = RectF(sheet.left + pad, y, sheet.right - pad, y + bh); y += bh + gap
            buttons.add(Button(label, r, run))
            val down = pressed?.contains(r.centerX(), r.centerY()) == true      // the buttons are rebuilt every frame: compare places, not objects
            fill.color = if (down) 0xFF4A4630.toInt() else 0xFF2E2C3C.toInt(); c.drawRoundRect(r, u * 0.22f, u * 0.22f, fill)
            stroke.color = if (down) Color.WHITE else 0xFF8A86A8.toInt(); stroke.strokeWidth = u * 0.06f; c.drawRoundRect(r, u * 0.22f, u * 0.22f, stroke)
            text.textAlign = Paint.Align.CENTER; text.textSize = u * 0.95f; text.color = Color.WHITE
            c.drawText(label, r.centerX(), r.centerY() + u * 0.33f, text)
        }
    }

    private fun content(s: Updater.State): Triple<String, List<String>, List<Pair<String, () -> Unit>>> {
        val close = "Close" to { open = false; view.invalidate() }
        return when (s.phase) {
            Updater.Phase.AVAILABLE -> Triple("UPDATE AVAILABLE",
                listOf("Build ${s.latest} is out. You have build ${s.installed}.", "", "What's new:") + s.notes.map { "· " + it.take(46) },
                listOf("Download" to { Updater.download(context) }, "Later" to close.second))
            Updater.Phase.DOWNLOADING -> Triple("DOWNLOADING",
                listOf("Build ${s.latest}", megabytes(s)), listOf("Hide" to close.second))
            Updater.Phase.READY -> Triple("READY TO INSTALL",
                listOfNotNull("Build ${s.latest} has been downloaded.", "Android will ask you to confirm the update.", s.error?.let { "!$it" }),
                listOf("Install" to { Updater.install(context) }, "Later" to close.second))
            Updater.Phase.INSTALLING -> Triple("INSTALLING",
                listOf("Confirm in the system dialog.", "The game restarts when it is done."), listOf(close))
            else -> Triple("UPDATE FAILED",
                listOf("!" + (s.error ?: "Something went wrong.")), listOf("Try again" to { Updater.retry(context) }, close))
        }
    }

    private fun megabytes(s: Updater.State): String {
        fun mb(b: Long) = "%.1f".format(b / 1048576.0)
        return if (s.total > 0) "${(s.progress * 100).toInt()}%   ${mb(s.received)} / ${mb(s.total)} MB" else "${mb(s.received)} MB"
    }

    /** Returns true when the overlay used the touch. */
    fun onTouch(e: MotionEvent, hasPill: Boolean = Updater.state.pending): Boolean {
        if (!hasPill) return false
        when (e.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                downX = e.x; downY = e.y
                pressed = if (open) buttons.firstOrNull { it.rect.contains(e.x, e.y) }?.rect else pill.takeIf { it.contains(e.x, e.y) }
                view.invalidate()
                return open || pressed != null
            }
            MotionEvent.ACTION_UP -> {
                val p = pressed; pressed = null
                val consumed = open || p != null
                if (hypot(e.x - downX, e.y - downY) < u * 1.5f) {
                    if (open) {
                        val b = buttons.firstOrNull { p != null && it.rect.contains(downX, downY) && it.rect.contains(e.x, e.y) }
                        if (b != null) b.run() else if (!sheet.contains(e.x, e.y)) open = false
                    } else if (p != null && p.contains(e.x, e.y)) open = true
                }
                view.invalidate()
                return consumed
            }
            MotionEvent.ACTION_CANCEL -> { pressed = null; view.invalidate(); return open }
        }
        return open
    }

    private companion object { @Volatile var announced = false }
}
