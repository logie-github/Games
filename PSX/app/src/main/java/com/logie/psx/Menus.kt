package com.logie.psx

import android.content.Context
import android.graphics.*
import java.util.Random
import kotlin.math.sin

/** The PS1 BIOS boot-menu look, built from the BIOS menu sprites in assets/ui. */
object Menus {
    private val p = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
    private val t = Paint(Paint.ANTI_ALIAS_FLAG).apply { typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD) }
    private val dst = RectF()
    private val bmp = HashMap<String, Bitmap>()

    // sprite, x, y (fractions of the screen), height as a fraction of screen height, drift phase
    private class Orb(val sprite: String, val x: Float, val y: Float, val size: Float, val phase: Float)
    private val orbs = listOf(
        Orb("sphere_bigblue", 0.17f, 0.17f, 0.30f, 0f), Orb("sphere_blue", 0.30f, 0.30f, 0.12f, 1.7f),
        Orb("sphere_purple", 0.90f, 0.58f, 0.22f, 3.1f), Orb("sphere_gold", 0.70f, 0.20f, 0.11f, 0.9f),
        Orb("sphere_green", 0.80f, 0.86f, 0.13f, 4.4f), Orb("sphere_red", 0.06f, 0.80f, 0.11f, 2.2f),
        Orb("sphere_yellow", 0.46f, 0.88f, 0.10f, 5.3f),
    )

    fun load(ctx: Context) {
        if (bmp.isNotEmpty()) return
        val names = listOf("bg", "tag_main", "tag_cd", "tag_card", "insert") + orbs.map { it.sprite } + (0..7).map { "splash_$it" }
        for (n in names) ctx.assets.open("ui/$n.png").use { bmp[n] = BitmapFactory.decodeStream(it) }
    }

    private fun draw(c: Canvas, name: String, l: Float, tp: Float, r: Float, b: Float, alpha: Float = 1f) {
        dst.set(l, tp, r, b); p.alpha = (alpha * 255).toInt().coerceIn(0, 255)
        c.drawBitmap(bmp[name]!!, null, dst, p)
    }

    /** Blue radial backdrop with the BIOS spheres drifting. */
    fun background(c: Canvas, w: Float, h: Float, time: Float) {
        draw(c, "bg", 0f, 0f, w, h)
        for (o in orbs) {
            val s = o.size * h
            val x = o.x * w; val y = o.y * h + sin(time * 0.6f + o.phase) * h * 0.012f
            draw(c, o.sprite, x - s / 2, y - s / 2, x + s / 2, y + s / 2)
        }
    }

    /** White title text on one of the rainbow paint splashes. */
    fun label(c: Canvas, text: String, cx: Float, cy: Float, size: Float, alpha: Float = 1f) {
        val a = (alpha * 255).toInt().coerceIn(0, 255)
        t.textSize = size; t.textAlign = Paint.Align.CENTER
        val w = t.measureText(text)
        val sw = w + size * 1.6f; val sh = size * 2.1f
        draw(c, "splash_${(text.hashCode() and 0x7fffffff) % 8}", cx - sw / 2, cy - size * 1.1f, cx + sw / 2, cy - size * 1.1f + sh, alpha)
        t.color = 0xFF14145A.toInt(); t.alpha = a
        c.drawText(text, cx + size * 0.05f, cy + size * 0.05f, t)
        t.color = Color.WHITE; t.alpha = a
        c.drawText(text, cx, cy, t)
    }

    /** Top-right "MAIN MENU" tag. */
    fun tag(c: Canvas, w: Float, h: Float) {
        val th = h * 0.09f; val tw = th * 172f / 47f
        draw(c, "tag_main", w - tw - h * 0.04f, h * 0.04f, w - h * 0.04f, h * 0.04f + th)
    }

    /** "Please insert PlayStation CD-ROM." for an empty shelf. */
    fun insertPrompt(c: Canvas, w: Float, h: Float) {
        val pw = minOf(h * 0.30f * 260f / 138f, w * 0.8f); val ph = pw * 138f / 260f
        draw(c, "insert", (w - pw) / 2, h * 0.14f, (w + pw) / 2, h * 0.14f + ph)
    }

    fun bar(c: Canvas, text: String, w: Float, h: Float) {
        val bh = h * 0.07f
        dst.set(w * 0.03f, h - bh - h * 0.03f, w * 0.97f, h - h * 0.03f)
        p.shader = null; p.style = Paint.Style.FILL
        p.color = 0x889898F0.toInt()
        c.drawRoundRect(dst, bh / 2, bh / 2, p)
        p.color = 0xFF1C1C6E.toInt()
        c.drawCircle(dst.left + bh * 0.3f, dst.centerY(), bh * 0.12f, p)
        c.drawCircle(dst.right - bh * 0.3f, dst.centerY(), bh * 0.12f, p)
        t.textSize = bh * 0.42f; t.textAlign = Paint.Align.CENTER
        t.color = 0xFF14145A.toInt(); t.alpha = 255
        c.drawText(text, dst.centerX(), dst.centerY() + t.textSize * 0.35f, t)
    }
}
