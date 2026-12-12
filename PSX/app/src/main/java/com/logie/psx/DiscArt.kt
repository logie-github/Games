package com.logie.psx

import android.graphics.*

/** All drawing for discs and the console scene, shared by the shelf and the loading overlay. */
object DiscArt {
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val text = Paint(Paint.ANTI_ALIAS_FLAG).apply { typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD) }
    private val path = Path()
    private val rect = RectF()

    /** A disc seen label side up. [rot] spins the print; the glare stays put like on a real disc. */
    fun disc(c: Canvas, cx: Float, cy: Float, r: Float, rot: Float, title: String, color: Int, cover: Bitmap?, alpha: Float = 1f) {
        val a = (alpha * 255).toInt().coerceIn(0, 255)
        c.save()
        c.rotate(rot, cx, cy)
        paint.shader = null
        paint.style = Paint.Style.FILL
        paint.alpha = a
        paint.color = 0xFF16181D.toInt(); paint.alpha = a
        c.drawCircle(cx, cy, r, paint)

        // Printed band.
        path.reset()
        path.addCircle(cx, cy, r * 0.96f, Path.Direction.CW)
        path.addCircle(cx, cy, r * 0.32f, Path.Direction.CCW)
        c.save()
        c.clipPath(path)
        if (cover != null) {
            rect.set(cx - r, cy - r, cx + r, cy + r)
            paint.alpha = a
            c.drawBitmap(cover, null, rect, paint)
        } else {
            paint.shader = RadialGradient(cx, cy, r, intArrayOf(shade(color, 0.75f), color, shade(color, 0.9f)), floatArrayOf(0.3f, 0.7f, 1f), Shader.TileMode.CLAMP)
            paint.alpha = a
            c.drawCircle(cx, cy, r, paint)
            paint.shader = null
        }
        c.restore()

        if (cover == null) {
            // Title along the top of the band.
            val rr = r * 0.60f
            val arcLen = Math.PI.toFloat() * rr * 0.92f
            text.textSize = r * 0.115f
            var w = text.measureText(title)
            if (w > arcLen) { text.textSize *= arcLen / w; w = arcLen }
            text.color = 0xFF14161B.toInt(); text.alpha = a
            path.reset()
            rect.set(cx - rr, cy - rr, cx + rr, cy + rr)
            path.addArc(rect, 180f, 180f)
            c.drawTextOnPath(title, path, (Math.PI.toFloat() * rr - w) / 2f, 0f, text)
            // Bottom label.
            text.textSize = r * 0.06f
            path.reset()
            path.addArc(rect, 180f, -180f)
            text.alpha = (a * 0.55f).toInt()
            val s = "PLAYSTATION"
            val sw = text.measureText(s)
            c.drawTextOnPath(s, path, (Math.PI.toFloat() * rr - sw) / 2f, r * 0.0f, text)
        }

        // Clear hub ring and spindle hole.
        paint.color = 0xFFB9BEC8.toInt(); paint.alpha = (a * 0.55f).toInt()
        c.drawCircle(cx, cy, r * 0.32f, paint)
        paint.color = 0xFF0C0D10.toInt(); paint.alpha = a
        c.drawCircle(cx, cy, r * 0.085f, paint)
        paint.style = Paint.Style.STROKE
        paint.strokeWidth = r * 0.012f
        paint.color = 0xFFFFFFFF.toInt(); paint.alpha = (a * 0.25f).toInt()
        c.drawCircle(cx, cy, r * 0.32f, paint)
        c.drawCircle(cx, cy, r * 0.97f, paint)
        paint.style = Paint.Style.FILL
        c.restore()

        // Fixed glare: two opposite wedges across the disc.
        c.save()
        path.reset(); path.addCircle(cx, cy, r, Path.Direction.CW)
        c.clipPath(path)
        val g = (0x40 * alpha).toInt().coerceIn(0, 255) shl 24 or 0xFFFFFF
        val z = 0x00FFFFFF
        paint.shader = SweepGradient(cx, cy, intArrayOf(z, z, g, z, z, g, z), floatArrayOf(0f, 0.08f, 0.14f, 0.2f, 0.58f, 0.64f, 1f))
        paint.alpha = 255
        c.drawCircle(cx, cy, r, paint)
        paint.shader = null
        c.restore()
    }

    /** Console top view: grey body, tray recess and spindle. */
    fun console(c: Canvas, cx: Float, cy: Float, r: Float, alpha: Float) {
        val a = (alpha * 255).toInt().coerceIn(0, 255)
        rect.set(cx - r * 1.75f, cy - r * 1.3f, cx + r * 1.75f, cy + r * 1.3f)
        paint.shader = LinearGradient(0f, rect.top, 0f, rect.bottom, 0xFF9A9EA6.toInt(), 0xFF6D727A.toInt(), Shader.TileMode.CLAMP)
        paint.alpha = a
        c.drawRoundRect(rect, r * 0.2f, r * 0.2f, paint)
        paint.shader = null
        paint.style = Paint.Style.STROKE; paint.strokeWidth = r * 0.02f
        paint.color = 0xFFFFFFFF.toInt(); paint.alpha = (a * 0.35f).toInt()
        c.drawRoundRect(rect, r * 0.2f, r * 0.2f, paint)
        paint.style = Paint.Style.FILL
        paint.color = 0xFF22252B.toInt(); paint.alpha = a
        c.drawCircle(cx, cy, r * 1.08f, paint)
        paint.color = 0xFF31353D.toInt(); paint.alpha = a
        c.drawCircle(cx, cy, r * 1.02f, paint)
    }

    fun spindle(c: Canvas, cx: Float, cy: Float, r: Float, alpha: Float) {
        paint.color = 0xFFC8CCD4.toInt(); paint.alpha = (alpha * 255).toInt().coerceIn(0, 255)
        c.drawCircle(cx, cy, r * 0.13f, paint)
    }

    /** Lid with a round window; [p] 0 = lifted clear of the console, 1 = closed. */
    fun lid(c: Canvas, cx: Float, cy: Float, r: Float, p: Float) {
        if (p <= 0f) return
        val e = 1f - (1f - p) * (1f - p)
        val dy = -(1f - e) * r * 3.6f
        rect.set(cx - r * 1.75f, cy - r * 1.3f + dy, cx + r * 1.75f, cy + r * 1.3f + dy)
        // Shadow cast on the console while it comes down.
        paint.color = 0xFF000000.toInt(); paint.alpha = (70 * e).toInt()
        path.reset()
        path.addRoundRect(rect.left + r * 0.05f, rect.top + r * 0.12f, rect.right + r * 0.05f, rect.bottom + r * 0.12f, r * 0.2f, r * 0.2f, Path.Direction.CW)
        path.addCircle(cx, cy + dy, r * 1.0f, Path.Direction.CCW)
        c.drawPath(path, paint)
        path.reset()
        path.addRoundRect(rect, r * 0.2f, r * 0.2f, Path.Direction.CW)
        path.addCircle(cx, cy + dy, r * 1.0f, Path.Direction.CCW)
        c.save()
        c.clipPath(path)
        paint.alpha = 255
        paint.shader = LinearGradient(0f, rect.top, 0f, rect.bottom, 0xF5B4B8C0.toInt(), 0xF58B9099.toInt(), Shader.TileMode.CLAMP)
        c.drawRect(rect, paint)
        paint.shader = null
        c.restore()
        paint.style = Paint.Style.STROKE; paint.strokeWidth = r * 0.02f
        paint.color = 0xFFFFFFFF.toInt(); paint.alpha = 90
        c.drawCircle(cx, cy + dy, r * 1.0f, paint)
        paint.style = Paint.Style.FILL
    }

    fun background(c: Canvas, w: Float, h: Float, cx: Float, cy: Float, r: Float) {
        paint.shader = LinearGradient(0f, 0f, 0f, h, 0xFF0D0F13.toInt(), 0xFF1C2028.toInt(), Shader.TileMode.CLAMP)
        paint.alpha = 255
        c.drawRect(0f, 0f, w, h, paint)
        paint.shader = RadialGradient(cx, cy, r * 2.4f, 0x33FFFFFF, 0x00FFFFFF, Shader.TileMode.CLAMP)
        c.drawRect(0f, 0f, w, h, paint)
        paint.shader = null
    }

    fun shadow(c: Canvas, cx: Float, cy: Float, r: Float, alpha: Float) {
        paint.shader = RadialGradient(cx, cy, r * 1.12f, intArrayOf(0xAA000000.toInt(), 0xAA000000.toInt(), 0x00000000), floatArrayOf(0f, 0.86f, 1f), Shader.TileMode.CLAMP)
        paint.alpha = (alpha * 255).toInt().coerceIn(0, 255)
        c.drawCircle(cx, cy, r * 1.12f, paint)
        paint.shader = null
    }

    private fun shade(color: Int, f: Float): Int {
        val hsv = FloatArray(3); Color.colorToHSV(color, hsv); hsv[2] = (hsv[2] * f).coerceIn(0f, 1f)
        return Color.HSVToColor(hsv)
    }
}
