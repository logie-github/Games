package com.logie.brink

import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Typeface

/**
 * The look of every menu: slate cards with rounded corners and a soft shadow under them, a thin amber rule along the
 * top of a sheet, pill buttons that light teal when pressed, and plain condensed lettering in cool white. Amber marks
 * what matters, teal what is picked, coral what is dangerous.
 */
object Ui {
    const val BG = 0xFF0C1116.toInt()
    const val FG = 0xFFEDF1F4.toInt()
    const val DIM = 0xFF93A1AD.toInt()
    const val FAINT = 0xFF55626D.toInt()
    const val EDGE = 0xFF3D4B57.toInt()
    const val EDGE_HI = 0xFF5E7080.toInt()
    const val EDGE_LO = 0xFF1B242C.toInt()
    const val PANEL = 0xE01A232C.toInt()
    const val PANEL_DOWN = 0xF0274253.toInt()
    const val SHEET = 0xF2151C24.toInt()
    const val SHADE = 0xB0060A0E.toInt()
    const val PICK = 0xFF3FC8B4.toInt()
    const val DANGER = 0xFFE5534B.toInt()
    const val GOLD = 0xFFF2B544.toInt()

    /** Condensed sans lettering for everything read, and a heavy one for titles. */
    val type: Typeface = Typeface.create("sans-serif-condensed", Typeface.NORMAL)
    val typeBold: Typeface = Typeface.create("sans-serif-condensed", Typeface.BOLD)
    val title: Typeface = Typeface.create("sans-serif-black", Typeface.NORMAL)

    private val fill = Paint(Paint.ANTI_ALIAS_FLAG)
    private val line = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE }
    private val box = RectF()

    /** A thin rounded outline around [r] (a meter, a slot); amber when [lit]. [u] is the screen's unit (a 22nd of its
     *  short side). */
    fun frame(c: Canvas, r: RectF, u: Float, lit: Boolean = false) {
        val rad = minOf(u * 0.22f, r.height() / 2f)
        line.strokeWidth = u * 0.07f; line.color = if (lit) GOLD else EDGE_HI
        c.drawRoundRect(r, rad, rad, line)
    }

    /** A button or small panel: a pill, teal-edged while pressed. */
    fun panel(c: Canvas, r: RectF, u: Float, down: Boolean = false) {
        val rad = minOf(u * 0.55f, r.height() / 2f)
        fill.color = 0x50000000; box.set(r); box.offset(0f, u * 0.12f); c.drawRoundRect(box, rad, rad, fill)
        fill.color = if (down) PANEL_DOWN else PANEL; c.drawRoundRect(r, rad, rad, fill)
        line.strokeWidth = u * 0.06f; line.color = if (down) PICK else EDGE
        c.drawRoundRect(r, rad, rad, line)
    }

    /** A sheet over the screen: a card of text and choices, with an amber rule along its top. */
    fun sheet(c: Canvas, r: RectF, u: Float) {
        val rad = u * 0.7f
        fill.color = 0x66000000; box.set(r); box.offset(0f, u * 0.25f); c.drawRoundRect(box, rad, rad, fill)
        fill.color = SHEET; c.drawRoundRect(r, rad, rad, fill)
        line.strokeWidth = u * 0.06f; line.color = EDGE; c.drawRoundRect(r, rad, rad, line)
        fill.color = GOLD; c.drawRoundRect(r.left + rad, r.top + u * 0.28f, r.left + rad + u * 2.4f, r.top + u * 0.42f, u * 0.07f, u * 0.07f, fill)
    }
}
