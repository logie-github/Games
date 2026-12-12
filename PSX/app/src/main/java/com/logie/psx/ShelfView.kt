package com.logie.psx

import android.animation.Animator
import android.animation.AnimatorListenerAdapter
import android.animation.ValueAnimator
import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Typeface
import android.view.GestureDetector
import android.view.MotionEvent
import android.view.View
import android.view.animation.DecelerateInterpolator
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

/**
 * The disc collection: a row of discs you swipe through. Tapping the centre disc pulls it out,
 * carries it to the console, drops it on the spindle, closes the lid and spins it up.
 */
class ShelfView(context: Context) : View(context) {
    var onLaunch: ((Game) -> Unit)? = null

    private var games: List<Game> = emptyList()
    private val covers = HashMap<Game, Bitmap>()
    private var pos = 0f
    private var settle: ValueAnimator? = null
    private var launchAnim: ValueAnimator? = null
    private var launching = false
    private var lt = 0f            // ms since launch started
    private var spin = 0f          // degrees
    private var omega = 0f         // degrees / s
    private var lastFrame = 0L
    private var flung = false

    private val label = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0xFFE8EAEE.toInt(); typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD); textAlign = Paint.Align.CENTER }
    private val sub = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0xFF8C93A0.toInt(); textAlign = Paint.Align.CENTER }

    private val cx get() = width / 2f
    private val cy get() = height * 0.45f
    private val r get() = min(height * 0.32f, width * 0.19f)
    private val step get() = r * 1.5f

    val selected: Game? get() = games.getOrNull(pos.roundToInt())

    fun setGames(list: List<Game>) {
        val keep = selected
        games = list
        pos = keep?.let { k -> list.indexOfFirst { it.file == k.file } }?.takeIf { it >= 0 }?.toFloat() ?: 0f
        Thread {
            for (g in list) {
                val f = g.coverFile ?: continue
                val o = BitmapFactory.Options().apply { inSampleSize = 2 }
                BitmapFactory.decodeFile(f.path, o)?.let { bmp ->
                    val s = min(bmp.width, bmp.height)
                    val sq = Bitmap.createBitmap(bmp, (bmp.width - s) / 2, (bmp.height - s) / 2, s, s)
                    post { covers[g] = Bitmap.createScaledBitmap(sq, 512, 512, true); invalidate() }
                }
            }
        }.start()
        invalidate()
    }

    fun reset() {
        launchAnim?.cancel(); launching = false; lt = 0f; omega = 0f; invalidate()
    }

    // ---- Input -------------------------------------------------------------------------------

    private val gestures = GestureDetector(context, object : GestureDetector.SimpleOnGestureListener() {
        override fun onDown(e: MotionEvent): Boolean { settle?.cancel(); flung = false; return !launching }
        override fun onScroll(e1: MotionEvent?, e2: MotionEvent, dx: Float, dy: Float): Boolean {
            if (launching) return false
            pos = (pos + dx / step).coerceIn(-0.3f, max(0, games.size - 1) + 0.3f)
            invalidate(); return true
        }
        override fun onFling(e1: MotionEvent?, e2: MotionEvent, vx: Float, vy: Float): Boolean {
            if (launching) return false
            flung = true
            settleTo((pos - vx / step * 0.16f).roundToInt()); return true
        }
        override fun onSingleTapUp(e: MotionEvent): Boolean {
            if (launching || games.isEmpty()) return false
            val dx = e.x - cx
            val i = pos.roundToInt()
            when {
                abs(dx) <= r && abs(e.y - cy) <= r -> launch()
                dx > r -> settleTo(i + 1)
                dx < -r -> settleTo(i - 1)
            }
            return true
        }
    })

    override fun onTouchEvent(ev: MotionEvent): Boolean {
        val h = gestures.onTouchEvent(ev)
        if ((ev.actionMasked == MotionEvent.ACTION_UP || ev.actionMasked == MotionEvent.ACTION_CANCEL) && !flung && !launching) {
            settleTo(pos.roundToInt())
        }
        return h || ev.actionMasked == MotionEvent.ACTION_DOWN
    }

    private fun settleTo(index: Int) {
        val t = index.coerceIn(0, max(0, games.size - 1)).toFloat()
        settle?.cancel()
        settle = ValueAnimator.ofFloat(pos, t).apply {
            duration = 260; interpolator = DecelerateInterpolator()
            addUpdateListener { pos = it.animatedValue as Float; invalidate() }
            start()
        }
    }

    // ---- Launch sequence ---------------------------------------------------------------------

    private companion object {
        const val T_LIFT = 600f
        const val T_HOVER = 1500f
        const val T_DROP = 2100f
        const val T_LID = 2800f
        const val T_END = 4300f
        const val SPIN_MAX = 900f
    }

    fun launch() {
        val g = selected ?: return
        if (launching) return
        settle?.cancel()
        pos = pos.roundToInt().toFloat()
        launching = true; lt = 0f; spin = 0f; omega = 0f; lastFrame = 0L
        launchAnim = ValueAnimator.ofFloat(0f, T_END).apply {
            duration = T_END.toLong()
            interpolator = null
            addUpdateListener {
                lt = it.animatedValue as Float
                val now = System.nanoTime()
                val dt = if (lastFrame == 0L) 0f else (now - lastFrame) / 1e9f
                lastFrame = now
                omega = if (lt < T_LID) 0f else SPIN_MAX * min(1f, (lt - T_LID) / 1100f)
                spin = (spin + omega * dt) % 360f
                invalidate()
            }
            addListener(object : AnimatorListenerAdapter() {
                var cancelled = false
                override fun onAnimationCancel(a: Animator) { cancelled = true }
                override fun onAnimationEnd(a: Animator) { if (!cancelled) onLaunch?.invoke(g) }
            })
            start()
        }
    }

    private fun ease(x: Float): Float { val c = x.coerceIn(0f, 1f); return c * c * (3 - 2 * c) }
    private fun seg(a: Float, b: Float) = ((lt - a) / (b - a)).coerceIn(0f, 1f)

    // ---- Drawing -----------------------------------------------------------------------------

    override fun onDraw(c: Canvas) {
        val w = width.toFloat(); val h = height.toFloat()
        DiscArt.background(c, w, h, cx, cy, r)
        if (games.isEmpty()) return

        val lift = ease(seg(0f, T_LIFT))
        val hover = ease(seg(T_LIFT, T_HOVER))
        val drop = ease(seg(T_HOVER, T_DROP))
        val lid = ease(seg(T_DROP + 100f, T_LID))
        val consoleA = if (launching) hover else 0f
        val shelfA = 1f - lift

        // Other discs fade away as the chosen one is taken out.
        if (shelfA > 0.01f) {
            val order = games.indices.filter { abs(it - pos) < 4.5f }.sortedByDescending { abs(it - pos) }
            for (i in order) {
                val d = i - pos
                if (launching && i == pos.roundToInt()) continue
                val ad = abs(d)
                val x = cx + (if (d < 0) -1 else 1) * (min(ad, 1f) * step + max(ad - 1f, 0f) * step * 0.5f)
                val s = max(0.3f, 1f - 0.28f * ad)
                val rr = r * s
                val a = (1f - 0.17f * ad).coerceIn(0.1f, 1f) * shelfA
                DiscArt.shadow(c, x + rr * 0.05f, cy + rr * 0.08f, rr, a * 0.8f)
                DiscArt.disc(c, x, cy, rr, 0f, games[i].title, games[i].color, covers[games[i]], a)
            }
        }

        val sel = games[pos.roundToInt().coerceIn(0, games.size - 1)]

        if (launching) {
            DiscArt.console(c, cx, cy, r, consoleA)
            DiscArt.spindle(c, cx, cy, r, consoleA)
            // Height above the tray: 0 in the tray, 1 hovering. Drawn size and shadow offset follow it.
            val up = if (lt < T_HOVER) max(lift * 0.35f, hover) else 1f - drop
            val sc = 1f + 0.22f * up
            val y = cy - r * 0.22f * up
            DiscArt.shadow(c, cx + r * 0.05f + r * 0.1f * up, y + r * (0.08f + 0.2f * up), r * sc, 0.8f - 0.25f * up)
            DiscArt.disc(c, cx, y, r * sc, spin, sel.title, sel.color, covers[sel], 1f)
            DiscArt.lid(c, cx, cy, r, lid)
        }

        // Title.
        val ta = if (launching) 0f else 1f
        if (ta > 0f) {
            label.textSize = h * 0.055f
            label.alpha = (255 * ta).toInt()
            c.drawText(sel.title, cx, cy + r * 1.38f, label)
            sub.textSize = h * 0.032f
            c.drawText("${pos.roundToInt() + 1} / ${games.size}", cx, cy + r * 1.38f + h * 0.065f, sub)
        }
    }
}
