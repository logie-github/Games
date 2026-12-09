package com.logie.brink

import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.RectF
import com.logie.brink.engine.Rain

/** Rain over a picture: a grey-blue wash as heavy as the weather, and slanted streaks falling through it. */
object RainFx {
    private val wash = Paint()
    private val streak = Paint(Paint.ANTI_ALIAS_FLAG).apply { strokeCap = Paint.Cap.ROUND }

    fun draw(c: Canvas, r: RectF, rain: Rain, now: Long) {
        if (rain == Rain.CLEAR) return
        wash.color = ((rain.tint * 255).toInt() shl 24) or 0x2A3C52
        c.save(); c.clipRect(r); c.drawRect(r, wash)
        val h = r.height(); val w = r.width(); val len = h * (0.035f + 0.02f * rain.ordinal)
        streak.strokeWidth = h * 0.0022f; streak.color = 0x00C8D8E8 or ((70 + 25 * rain.ordinal) shl 24)
        val t = now / 1000f
        for (i in 0 until rain.streaks) {
            // each streak has a column and a speed of its own, from its number alone, so nothing is kept between frames
            val a = ((i * 2654435761L) and 0xFFFF) / 65535f; val b = ((i * 40503L + 977) and 0xFFFF) / 65535f
            val fall = ((b + t * (1.3f + a * 0.9f)) % 1f) * (h + len)
            val x = r.left + ((a * 1.15f - 0.1f) * w) + fall * 0.18f; val y = r.top + fall - len
            c.drawLine(x, y, x + len * 0.18f, y + len, streak)
        }
        c.restore()
    }
}
