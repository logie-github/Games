package com.logie.brink

import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Typeface
import android.view.MotionEvent
import android.view.View
import com.logie.brink.engine.Growth
import com.logie.brink.engine.Player
import com.logie.brink.engine.Stat
import kotlin.math.min

/** The character sheet: level and experience, the four stats with a button each to put a point in, and what they come to. */
class StatsView(context: Context, private val player: Player, private val onBack: () -> Unit) : View(context) {
    private val plus = Array(Stat.values().size) { RectF() }
    private val backRect = RectF()
    private var pressed: RectF? = null
    private var u = 1f
    private val text = Paint(Paint.ANTI_ALIAS_FLAG).apply { typeface = Ui.type }
    private val fill = Paint(Paint.ANTI_ALIAS_FLAG)
    private val stroke = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE }
    private var left = 0f
    private var right = 0f
    private fun rowY(i: Int) = u * (6.6f + i * 2.2f)

    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
        u = min(w, h) / 22f
        val cw = min(w - u * 2f, u * 30f); left = (w - cw) / 2f; right = left + cw
        for (i in plus.indices) plus[i].set(right - u * 2.2f, rowY(i) - u * 1.3f, right, rowY(i) + u * 0.5f)
        backRect.set(right - u * 6f, u * 1.0f, right, u * 3.2f)
    }

    override fun onTouchEvent(e: MotionEvent): Boolean {
        when (e.actionMasked) {
            MotionEvent.ACTION_DOWN -> { pressed = plus.firstOrNull { it.contains(e.x, e.y) } ?: backRect.takeIf { it.contains(e.x, e.y) }; invalidate() }
            MotionEvent.ACTION_CANCEL -> { pressed = null; invalidate() }
            MotionEvent.ACTION_UP -> {
                val p = pressed; pressed = null; invalidate()
                if (p == null || !p.contains(e.x, e.y)) return true
                if (p === backRect) onBack() else player.raise(Stat.values()[plus.indexOf(p)])
            }
        }
        return true
    }

    override fun onDraw(c: Canvas) {
        c.drawColor(0xFF050505.toInt())
        text.textAlign = Paint.Align.LEFT; text.color = FG; text.textSize = u * 1.7f; text.typeface = Ui.title
        c.drawText(player.name, left, u * 2.6f, text); text.typeface = Ui.type
        text.textSize = u * 0.9f; text.color = DIM
        fit(c, if (player.toNext == 0) "LEVEL ${player.level}  (TOP)   EXP ${player.xp}" else "LEVEL ${player.level}   EXP ${player.xp}   NEXT LEVEL IN ${player.toNext}", left, u * 4.1f)
        text.color = if (player.points > 0) GOLD else DIM
        c.drawText("POINTS TO SPEND: ${player.points}", left, u * 5.3f, text)
        stroke.strokeWidth = u * 0.05f
        Stat.values().forEachIndexed { i, s ->
            val y = rowY(i); val v = player.stat(s)
            text.textAlign = Paint.Align.LEFT; text.color = FG; text.textSize = u * 1.1f; c.drawText(s.label.uppercase(), left, y - u * 0.5f, text)
            text.color = DIM; text.textSize = u * 0.65f; fit(c, s.effect, left, y + u * 0.45f)
            // the bar, out of the most a stat can be
            val bl = left + u * 11f; val br = right - u * 6f
            fill.color = 0xFF10120F.toInt(); c.drawRect(bl, y - u * 1.0f, br, y - u * 0.3f, fill)
            fill.color = if (v >= Growth.MAX_STAT) GOLD else 0xFF8FB87A.toInt(); c.drawRect(bl, y - u * 1.0f, bl + (br - bl) * v / Growth.MAX_STAT, y - u * 0.3f, fill)
            text.textAlign = Paint.Align.RIGHT; text.color = FG; text.textSize = u * 1.1f; c.drawText("$v", right - u * 3f, y - u * 0.25f, text)
            val r = plus[i]; val can = player.canRaise(s)
            Ui.panel(c, r, u, pressed === r && can); stroke.color = if (can) FG else 0xFF55564E.toInt()
            text.textAlign = Paint.Align.CENTER; text.color = stroke.color; c.drawText("+", r.centerX(), r.centerY() + u * 0.38f, text)
        }
        text.textAlign = Paint.Align.LEFT; text.color = DIM; text.textSize = u * 0.75f
        val y = rowY(4) + u * 0.2f
        fit(c, "HEALTH ${player.health}/${player.maxHealth}   DAMAGE +${player.damageBonus}   ARMOUR ${player.armour}   SPEED +${player.speedBonus}", left, y)
        fit(c, "DODGE ${pc(player.dodge)}   CRITICAL ${pc(player.critChance)}   HEALING ${pc(player.healing)}   EXP ${pc(player.learning)}", left, y + u * 1.1f)
        // what the levels have taught, and what is still to come
        com.logie.brink.engine.Perk.of(player.growth.id).forEachIndexed { i, p ->
            text.color = if (player.has(p)) GOLD else 0xFF55564E.toInt(); text.textSize = u * 0.7f
            fit(c, "LV ${p.level}  ${p.label.uppercase()}: ${p.effect}", left, y + u * (2.2f + i * 0.9f))
        }
        text.textSize = u * 1.05f; text.color = if (pressed === backRect) FG else DIM
        c.drawText("< Back", backRect.left, backRect.centerY() + u * 0.38f, text)
    }

    /** Draws [s] at the paint's size, or smaller when it would not fit between the margins (narrow, upright screens). */
    private fun fit(c: Canvas, s: String, x: Float, y: Float) {
        val size = text.textSize; val room = right - left
        val w = text.measureText(s); if (w > room) text.textSize = size * room / w
        c.drawText(s, x, y, text); text.textSize = size
    }

    private fun pc(v: Float) = "${Math.round(v * 100)}%"

    private companion object {
        const val FG = 0xFFD8D4C4.toInt()
        const val DIM = 0xFF8C8A7C.toInt()
        const val GOLD = 0xFFC8B060.toInt()
    }
}
