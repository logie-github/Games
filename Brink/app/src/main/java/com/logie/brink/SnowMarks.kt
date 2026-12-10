package com.logie.brink

import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Path
import com.logie.brink.engine.Age
import com.logie.brink.engine.Vec2
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin

/**
 * Marks pressed into lying snow, drawn as shapes on the ground through whatever lens a picture has: [Ground] takes a
 * point on the ground (metres) to the picture's pixels, or to null when it is behind the lens. The street views
 * ([StreetPicture]) and the base's own cameras ([FeedView]) both draw theirs with it, at the picture's full size, so
 * a print is a boot print and not a pixel or two.
 *
 * Each mark goes into two paths: the [Marks.dent] pressed down into the snow, darker, and the [Marks.rim] of snow
 * pushed up round it, lighter and a little larger, drawn first.
 */
object SnowMarks {
    fun interface Ground { fun at(p: Vec2): Vec2? }

    /** What one trail leaves: the dents and the rims round them. */
    class Marks { val dent = Path(); val rim = Path()
        fun clear() { dent.reset(); rim.reset() }
        val isEmpty get() = dent.isEmpty && rim.isEmpty }

    /** The prints' measures in metres: stride, step to either side of the line walked, sole length and width, heel. */
    const val STRIDE = 0.70f
    const val SPLAY = 0.12f
    private const val SOLE_L = 0.27f
    private const val SOLE_W = 0.11f
    private const val HEEL = 0.09f
    /** How much larger than the dent its rim is. */
    private const val RIM = 1.35f
    /** The most a far print is drawn larger than its size, to read at all. */
    private const val BOLDEST = 2f
    /** Fresh, a few hours old, nearly gone: how strongly the marks show, and how much larger (softer) they have gone. */
    private val STRENGTH = floatArrayOf(1.0f, 0.68f, 0.40f)
    private val SIZE = floatArrayOf(1.0f, 1.12f, 1.3f)
    fun strength(a: Age) = STRENGTH[a.ordinal]
    fun size(a: Age) = SIZE[a.ordinal]

    private val pts = FloatArray(32)

    /** A ground oval centred at [c], [a] metres along [u] and [b] across it, into [into]. False when any of it is behind the lens. */
    private fun oval(into: Path, g: Ground, c: Vec2, u: Vec2, a: Float, b: Float): Boolean {
        val v = Vec2(-u.y, u.x)
        for (k in 0 until 16) {
            val t = k * (Math.PI * 2.0 / 16).toFloat()
            val p = g.at(c + u * (a * cos(t)) + v * (b * sin(t))) ?: return false
            pts[k * 2] = p.x; pts[k * 2 + 1] = p.y
        }
        into.moveTo(pts[0], pts[1])
        for (k in 1 until 16) into.lineTo(pts[k * 2], pts[k * 2 + 1])
        into.close()
        return true
    }

    /**
     * [grow], or more where a print of that size at [c] heading [u] would come out under [least] pixels long in the
     * picture (far off, or seen end on), up to [BOLDEST] times: a print a few pixels across does not read as one.
     */
    private fun bolder(g: Ground, c: Vec2, u: Vec2, grow: Float, least: Float): Float {
        if (least <= 0f) return grow
        val v = Vec2(-u.y, u.x); val a = SOLE_L / 2f * grow; val b = SOLE_W / 2f * grow
        val p0 = g.at(c - u * a) ?: return grow; val p1 = g.at(c + u * a) ?: return grow
        val q0 = g.at(c - v * b) ?: return grow; val q1 = g.at(c + v * b) ?: return grow
        val px = max(p0.dist(p1), q0.dist(q1) * SOLE_L / SOLE_W)
        return if (px >= least || px <= 0f) grow else grow * min(BOLDEST, least / px)
    }

    /** One boot print centred at [c], heading [u] (a unit vector): a sole ahead, a heel behind, [grow] times life size. */
    fun boot(m: Marks, g: Ground, c: Vec2, u: Vec2, grow: Float) {
        for ((into, k) in listOf(m.rim to grow * RIM, m.dent to grow)) {
            oval(into, g, c + u * (0.06f * grow), u, SOLE_L / 2f * k, SOLE_W / 2f * k)
            oval(into, g, c - u * (0.12f * grow), u, HEEL / 2f * k, HEEL / 2f * 0.9f * k)
        }
    }

    /**
     * Somebody walking along [line] (ground points in order), keeping [side] metres to the right of it: left and right
     * prints in turn, a stride apart. [keep] says whether a print can go where it would fall (on snow, in the picture);
     * prints that would come out under [least] pixels long are drawn larger.
     */
    fun steps(m: Marks, g: Ground, line: List<Vec2>, side: Float, grow: Float, keep: (Vec2) -> Boolean = { true }, least: Float = 0f) {
        var i = 0
        along(line, STRIDE, STRIDE / 2f) { p, u ->
            val v = Vec2(-u.y, u.x)
            val k = bolder(g, p, u, grow, least)
            val c = p + v * (side + (if (i % 2 == 0) -SPLAY else SPLAY) * k)
            if (keep(c)) boot(m, g, c, u, k)
            i++
        }
    }

    /** The dead dragged along [line]: two furrows from the feet and a scuff now and then where they stumbled. */
    fun drag(m: Marks, g: Ground, line: List<Vec2>, grow: Float, seed: Int, keep: (Vec2) -> Boolean = { true }, least: Float = 0f) {
        val rnd = java.util.Random(seed.toLong())
        var i = 0
        along(line, 0.22f, 0.11f) { p, u ->
            val v = Vec2(-u.y, u.x); val sway = sin(i * 0.9f) * 0.05f
            val k = bolder(g, p, u, grow, least)
            for (s in floatArrayOf(-0.17f, 0.17f)) {
                val c = p + v * ((s + sway) * k + (rnd.nextFloat() - 0.5f) * 0.04f)
                if (!keep(c)) continue
                oval(m.rim, g, c, u, 0.15f * k, 0.08f * k); oval(m.dent, g, c, u, 0.13f * k, 0.045f * k)
            }
            if (i % 5 == 2) { val c = p + v * ((rnd.nextFloat() - 0.5f) * 0.5f * k); if (keep(c)) boot(m, g, c, u, k * 0.9f) }
            i++
        }
    }

    /** Blood spattered round [c]: a few drops of all sizes. */
    fun blood(m: Marks, g: Ground, c: Vec2, seed: Int, keep: (Vec2) -> Boolean = { true }) {
        val rnd = java.util.Random(seed.toLong())
        repeat(14) { k ->
            val d = if (k == 0) 0f else 0.15f + rnd.nextFloat() * 0.7f; val t = rnd.nextFloat() * 6.2832f
            val p = c + Vec2(cos(t), sin(t)) * d
            if (!keep(p)) return@repeat
            val r = if (k == 0) 0.32f else 0.04f + rnd.nextFloat() * 0.1f
            val u = Vec2(cos(t), sin(t))
            oval(m.rim, g, p, u, r * 1.25f, r * 0.9f); oval(m.dent, g, p, u, r, r * 0.7f)
        }
    }

    /** Calls [at] every [step] metres along [line], starting [first] in, with the point and the way the line runs there. */
    private inline fun along(line: List<Vec2>, step: Float, first: Float, at: (Vec2, Vec2) -> Unit) {
        var need = first
        for (k in 0 until line.size - 1) {
            val a = line[k]; val b = line[k + 1]; val len = a.dist(b)
            if (len < 1e-4f) continue
            val u = (b - a) * (1f / len)
            var s = need
            while (s <= len) { at(a + u * s, u); s += step }
            need = s - len
        }
    }

    private val paint = Paint(Paint.ANTI_ALIAS_FLAG)

    /** Paints [m]: its rims in [light], then its dents in [dark], both at [strength] of their alpha. */
    fun paint(c: Canvas, m: Marks, dark: Int, light: Int, strength: Float) {
        paint.color = light; paint.alpha = ((light ushr 24) * strength).toInt(); c.drawPath(m.rim, paint)
        paint.color = dark; paint.alpha = ((dark ushr 24) * strength).toInt(); c.drawPath(m.dent, paint)
    }
}
