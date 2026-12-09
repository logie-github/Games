package com.logie.brink

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.RadialGradient
import android.graphics.RectF
import android.graphics.Shader
import android.graphics.Typeface
import android.media.AudioAttributes
import android.media.MediaPlayer
import android.os.SystemClock
import android.view.MotionEvent
import android.view.View
import java.util.Random
import kotlin.math.hypot
import kotlin.math.min
import kotlin.math.sin

/**
 * The title screen, over a camera feed tinted blood red ([FeedView.bloodTint]): a dark red vignette with blood
 * running down from the top edge, the Brink logo in white, "Tap to start" pulsing under it, and the rating mark in the
 * bottom-left corner. The first tap plays the bite (assets/sfx/MenuBite.mp3) and calls [onStart].
 *
 * With a run saved ([saved] is what it says of itself), CONTINUE takes it up through [onContinue] and NEW RUN asks
 * first, since the saved run is then gone for good.
 */
class StartView(context: Context, private var permadeath: Boolean = false, private val onPermadeath: (Boolean) -> Unit = {},
                private val saved: String? = null, private val onContinue: () -> Unit = {}, private val onStart: () -> Unit) : View(context) {
    /** Where CONTINUE and NEW RUN are, as last drawn. */
    private val goRect = RectF()
    private val newRect = RectF()
    /** The switch in the bottom-right corner: whether the fallen stay dead. */
    private val deathRect = RectF()
    private fun asset(name: String): Bitmap? = try { context.assets.open(name).use { BitmapFactory.decodeStream(it) } } catch (e: java.io.IOException) { null }
    private val logo = asset("brand/brink_logo.png")
    private val rating = asset("brand/esrb_m.png")
    private val fill = Paint(Paint.ANTI_ALIAS_FLAG)
    private val smooth = Paint(Paint.FILTER_BITMAP_FLAG or Paint.ANTI_ALIAS_FLAG)
    private val text = Paint(Paint.ANTI_ALIAS_FLAG).apply { typeface = Ui.typeBold; textAlign = Paint.Align.CENTER }
    /** The logo is drawn white: its own red would sink into the red picture. */
    private val white = Paint(Paint.FILTER_BITMAP_FLAG or Paint.ANTI_ALIAS_FLAG).apply { colorFilter = android.graphics.PorterDuffColorFilter(0xFFFFFFFF.toInt(), android.graphics.PorterDuff.Mode.SRC_IN) }
    private val vignette = Paint()
    private val dst = RectF()
    private var u = 1f
    private var started = false
    /** The runs of blood from the top edge: x, width and length, as shares of the screen. */
    private val drips = Random(13).let { r -> List(26) { floatArrayOf(r.nextFloat(), 0.004f + r.nextFloat() * 0.012f, 0.03f + r.nextFloat() * r.nextFloat() * 0.5f) } }

    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
        u = min(w, h) / 22f
        vignette.shader = RadialGradient(w / 2f, h / 2f, hypot(w.toFloat(), h.toFloat()) / 2f,
            intArrayOf(0x00000000, 0x66300000, 0xF0180000.toInt()), floatArrayOf(0.25f, 0.7f, 1f), Shader.TileMode.CLAMP)
    }

    override fun onTouchEvent(e: MotionEvent): Boolean {
        if (e.actionMasked != MotionEvent.ACTION_DOWN || started) return true
        if (saved == null) go(onStart)
        else if (goRect.contains(e.x, e.y)) go(onContinue)
        else if (newRect.contains(e.x, e.y)) android.app.AlertDialog.Builder(context).setTitle("Start a new run?")
            .setMessage("The saved run ($saved) will be gone for good.")
            .setPositiveButton("Start again") { _, _ -> if (!started) go(onStart) }
            .setNegativeButton("Keep it", null).show()
        return true
    }
    private fun go(then: () -> Unit) { started = true; bite(); then() }

    /** The bite, played once; the player lets itself go when it is done. */
    private fun bite() {
        try {
            MediaPlayer().apply {
                setAudioAttributes(AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_GAME).setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION).build())
                context.assets.openFd("sfx/MenuBite.mp3").use { setDataSource(it.fileDescriptor, it.startOffset, it.length) }
                setOnCompletionListener { it.release() }
                prepare(); start()
            }
        } catch (e: Exception) { }
    }

    override fun onDraw(c: Canvas) {
        val w = width.toFloat(); val h = height.toFloat()
        c.drawRect(0f, 0f, w, h, vignette)
        // blood from the top edge: a dark band, and runs of different lengths with a bead at the end of each
        fill.color = BLOOD; c.drawRect(0f, 0f, w, u * 0.5f, fill)
        for (d in drips) {
            val x = d[0] * w; val dw = d[1] * w; val len = d[2] * h
            c.drawRoundRect(x - dw / 2, -dw, x + dw / 2, len, dw / 2, dw / 2, fill)
            c.drawCircle(x, len, dw * 0.75f, fill)
        }
        logo?.let {
            // upright screens are narrow: the logo takes more of the width
            val lw = if (w < h) w * 0.72f else min(w * 0.5f, h * 0.9f); val lh = lw * it.height / it.width
            dst.set((w - lw) / 2, h * 0.42f - lh / 2, (w + lw) / 2, h * 0.42f + lh / 2)
            c.drawBitmap(it, null, dst, white)
        }
        val pulse = 0.55f + 0.45f * sin(SystemClock.uptimeMillis() / 1000f * 3.2f)
        text.textSize = u * 1.3f; text.letterSpacing = 0.18f
        val top = if (saved == null) "TAP TO START" else "CONTINUE"; val y = if (saved == null) h * 0.74f else h * 0.68f
        text.color = 0xFF000000.toInt(); text.alpha = (pulse * 200).toInt(); c.drawText(top, w / 2 + u * 0.08f, y + u * 0.08f, text)
        text.color = 0xFFF2E6E0.toInt(); text.alpha = (pulse * 255).toInt(); c.drawText(top, w / 2, y, text)
        if (saved != null) {
            val wide = text.measureText(top)
            text.textSize = u * 0.7f; text.letterSpacing = 0.05f; text.alpha = 220; c.drawText(saved, w / 2, y + u * 1.2f, text)
            goRect.set(w / 2 - maxOf(wide, text.measureText(saved)) / 2 - u, y - u * 1.8f, w / 2 + maxOf(wide, text.measureText(saved)) / 2 + u, y + u * 1.7f)
            text.textSize = u * 1f; text.letterSpacing = 0.18f; text.color = 0xFFB0A8A0.toInt(); text.alpha = 255
            val ny = h * 0.83f; val nw = text.measureText("NEW RUN")
            c.drawText("NEW RUN", w / 2, ny, text)
            newRect.set(w / 2 - nw / 2 - u, ny - u * 1.5f, w / 2 + nw / 2 + u, ny + u * 0.6f)
        }
        deathRect.set(w - u * 13f, h - u * 3.2f, w - u * 0.9f, h - u * 0.9f)
        fill.color = 0xB0000000.toInt(); c.drawRect(deathRect, fill); fill.color = BLOOD
        text.textSize = u * 0.8f; text.letterSpacing = 0.05f; text.alpha = 255; text.color = if (permadeath) 0xFFE05050.toInt() else 0xFFB0A8A0.toInt()
        c.drawText("THE DEAD STAY DEAD", deathRect.centerX(), deathRect.centerY() + u * 0.3f, text)
        rating?.let {
            val rh = u * 4.6f; val rw = rh * it.width / it.height
            dst.set(u * 0.9f, h - u * 0.9f - rh, u * 0.9f + rw, h - u * 0.9f)
            c.drawBitmap(it, null, dst, smooth)
        }
        postInvalidateOnAnimation()
    }

    private companion object { const val BLOOD = 0xFF5A0606.toInt() }
}
