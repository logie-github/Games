package com.logie.brink

import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Typeface

/**
 * The look of every menu, after the survival-horror games of the late nineties: black panels with hard corners in a
 * bevelled gunmetal frame (lit from the top left), typewriter lettering in bone white, a dull green for what is
 * picked and red for danger. No rounded corners and no colour in the chrome.
 */
object Ui {
    const val BG = 0xFF050505.toInt()
    const val FG = 0xFFD8D4C4.toInt()
    const val DIM = 0xFF8C8A7C.toInt()
    const val FAINT = 0xFF55564E.toInt()
    const val EDGE = 0xFF6E7468.toInt()
    const val EDGE_HI = 0xFF9AA092.toInt()
    const val EDGE_LO = 0xFF2A2E28.toInt()
    const val PANEL = 0xD8000000.toInt()
    const val PANEL_DOWN = 0xF01E2A1A.toInt()
    const val SHEET = 0xF6040404.toInt()
    const val SHADE = 0xB0000000.toInt()
    const val PICK = 0xFF8FB87A.toInt()
    const val DANGER = 0xFFC0392B.toInt()
    const val GOLD = 0xFFC8B060.toInt()

    /** Typewriter lettering for everything read, and a heavier serif for titles. */
    val type: Typeface = Typeface.create("serif-monospace", Typeface.NORMAL)
    val typeBold: Typeface = Typeface.create("serif-monospace", Typeface.BOLD)
    val title: Typeface = Typeface.create(Typeface.SERIF, Typeface.BOLD)

    private val fill = Paint()
    private val line = Paint().apply { style = Paint.Style.STROKE; strokeCap = Paint.Cap.SQUARE }

    /** The bevelled frame around [r]: a lit edge along the top and left, a shadowed one along the bottom and right,
     *  and a thin dark line just inside. [u] is the screen's unit (a 22nd of its short side). */
    fun frame(c: Canvas, r: RectF, u: Float, lit: Boolean = false) {
        val w = u * 0.09f; line.strokeWidth = w
        line.color = if (lit) FG else EDGE_HI
        c.drawLine(r.left, r.top, r.right, r.top, line); c.drawLine(r.left, r.top, r.left, r.bottom, line)
        line.color = if (lit) EDGE_HI else EDGE_LO
        c.drawLine(r.left, r.bottom, r.right, r.bottom, line); c.drawLine(r.right, r.top, r.right, r.bottom, line)
        line.color = EDGE_LO; line.strokeWidth = w * 0.6f
        c.drawRect(r.left + w * 1.6f, r.top + w * 1.6f, r.right - w * 1.6f, r.bottom - w * 1.6f, line)
    }

    /** A button or small panel. */
    fun panel(c: Canvas, r: RectF, u: Float, down: Boolean = false) {
        fill.color = if (down) PANEL_DOWN else PANEL; c.drawRect(r, fill)
        frame(c, r, u, down)
    }

    /** A sheet over the screen: a window of text and choices. */
    fun sheet(c: Canvas, r: RectF, u: Float) {
        fill.color = SHEET; c.drawRect(r, fill)
        frame(c, r, u)
        line.color = EDGE; line.strokeWidth = u * 0.04f
        c.drawRect(r.left + u * 0.32f, r.top + u * 0.32f, r.right - u * 0.32f, r.bottom - u * 0.32f, line)
    }
}
