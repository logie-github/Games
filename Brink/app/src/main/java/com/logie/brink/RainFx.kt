package com.logie.brink

import android.graphics.Canvas
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Shader
import com.logie.brink.engine.Cover
import com.logie.brink.engine.Rain
import com.logie.brink.engine.Snow

/**
 * The sky over an outdoor picture: the season's tint, rain as a grey-blue wash with slanted streaks falling through
 * it, and snow as flakes near and far. The season's tint and the snow are set by whoever knows the game's section of
 * the day ([season], [snow]) and go over every picture [draw] is asked for, the cameras and the road map alike.
 */
object RainFx {
    private val wash = Paint()
    private val streak = Paint(Paint.ANTI_ALIAS_FLAG).apply { strokeCap = Paint.Cap.ROUND }
    private val flake = Paint(Paint.ANTI_ALIAS_FLAG)
    private val lying = Paint()
    private var lyingKey = 0f
    /** The season's colour for this section of the day, alpha first; 0 draws none. */
    var season = 0
    /** Snow coming down this section. */
    var snow = Snow.NONE

    fun draw(c: Canvas, r: RectF, rain: Rain, now: Long) {
        if (season ushr 24 != 0) { wash.color = season; c.drawRect(r, wash) }
        snow(c, r, snow, now)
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

    /**
     * Falling snow over [r]: every flake has a depth of its own, and the near ones are larger, brighter and faster
     * than the far ones. Light snow drifts straight down with a little sway; heavy snow is more of it, driven
     * sideways, behind a thin white haze.
     */
    fun snow(c: Canvas, r: RectF, snow: Snow, now: Long) {
        if (snow == Snow.NONE) return
        val heavy = snow == Snow.HEAVY
        c.save(); c.clipRect(r)
        if (heavy) { wash.color = 0x16F0F4FA; c.drawRect(r, wash) }
        val h = r.height(); val w = r.width(); val t = now / 1000f; val wind = if (heavy) 0.35f else 0.06f
        for (i in 0 until snow.flakes) {
            // a column, a depth and a phase from the flake's number alone, so nothing is kept between frames
            val a = ((i * 2654435761L) and 0xFFFF) / 65535f; val b = ((i * 40503L + 977) and 0xFFFF) / 65535f; val depth = ((i * 9176L + 331) and 0xFF) / 255f
            val size = h * (0.0016f + 0.0042f * depth * depth)
            val fall = ((b + t * (0.07f + 0.16f * depth) * (if (heavy) 1.6f else 1f)) % 1f) * (h + size * 2f)
            val sway = kotlin.math.sin(t * (0.6f + a) + i) * h * 0.008f * (0.4f + depth)
            val x = r.left + (a * (1f + wind) - wind) * w + fall * wind + sway
            flake.color = 0x00F4F7FB or ((70 + (150 * depth).toInt()) shl 24)
            c.drawCircle(x, r.top + fall - size, size, flake)
        }
        c.restore()
    }

    /**
     * Snow lying, until the plates have snow of their own: a soft white wash over [r] that is nothing at the top
     * third and strongest along the bottom, as heavy as the [cover].
     */
    fun lying(c: Canvas, r: RectF, cover: Cover) {
        if (cover == Cover.NONE) return
        val key = r.top * 31f + r.bottom + cover.ordinal * 0.37f
        if (key != lyingKey || lying.shader == null) { lyingKey = key; val a = (cover.white * 255).toInt()
            lying.shader = LinearGradient(0f, r.top, 0f, r.bottom, intArrayOf(0x00F2F5FA, 0x00F2F5FA, (a * 2 / 3 shl 24) or 0xF2F5FA, (a shl 24) or 0xF2F5FA),
                floatArrayOf(0f, 0.35f, 0.7f, 1f), Shader.TileMode.CLAMP) }
        c.drawRect(r, lying)
    }
}
