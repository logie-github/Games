package com.logie.brink

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Typeface
import android.view.MotionEvent
import android.view.View
import com.logie.brink.engine.Game
import com.logie.brink.engine.Room
import kotlin.math.hypot
import kotlin.math.min

/**
 * The base menu, drawn over the current room's shot (a [FeedView] underneath, which
 * [onRoomChanged] points at the room): the room's name, small buttons for the rooms that
 * can be entered from it down the left side, "Back" in the bottom-left to return to the
 * room the player came from, CAMERAS in the bottom-right and STATUS in the top-right.
 */
class BaseView(context: Context, game: Game, private val onOpenCameras: () -> Unit, private val onOpenMenu: () -> Unit,
               private val onRoomChanged: (roomId: String) -> Unit = {}) : View(context) {
    private val walk = game.walk

    private class Item(val label: String, val rect: RectF, val action: () -> Unit)
    private val items = ArrayList<Item>()
    private val backRect = RectF()
    private val menuRect = RectF()
    private val camRect = RectF()
    private var pressed: RectF? = null
    private var downX = 0f
    private var downY = 0f

    private val text = Paint(Paint.ANTI_ALIAS_FLAG).apply { typeface = Typeface.MONOSPACE }
    private val fill = Paint(Paint.ANTI_ALIAS_FLAG)
    private val stroke = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE }

    private var u = 1f   // layout unit, scaled to the screen

    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) = layout()

    private fun layout() {
        if (width == 0 || height == 0) return
        u = min(width, height) / 22f
        onRoomChanged(walk.room.id)
        items.clear()
        // Small buttons down the left side, squeezed to fit when a room has many doorways.
        val doors = walk.room.doors
        val top = u * 4.4f; val bottom = height - u * 3.6f
        val gap = u * 0.3f
        val rowH = min(u * 1.6f, ((bottom - top + gap) / doors.size.coerceAtLeast(1)) - gap)
        doors.forEachIndexed { i, r ->
            val y = top + i * (rowH + gap)
            items.add(Item(r.name, RectF(u * 1f, y, u * 9.5f, y + rowH)) { go(r) })
        }
        backRect.set(u * 1f, height - u * 3f, u * 8f, height - u * 0.9f)
        menuRect.set(width - u * 7.5f, u * 0.9f, width - u * 1f, u * 3f)
        camRect.set(width - u * 8.5f, height - u * 3f, width - u * 1f, height - u * 0.9f)
        invalidate()
    }

    private fun go(r: Room) { if (walk.enter(r)) layout() }

    override fun onTouchEvent(e: MotionEvent): Boolean {
        when (e.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                downX = e.x; downY = e.y
                pressed = items.firstOrNull { it.rect.contains(e.x, e.y) }?.rect
                    ?: backRect.takeIf { walk.canGoBack && it.contains(e.x, e.y) }
                    ?: menuRect.takeIf { it.contains(e.x, e.y) }
                    ?: camRect.takeIf { it.contains(e.x, e.y) }
                invalidate()
                // Anything that is not a button belongs to the room underneath.
                if (pressed == null) return false
            }
            MotionEvent.ACTION_CANCEL -> { pressed = null; invalidate() }
            MotionEvent.ACTION_UP -> {
                val p = pressed; pressed = null; invalidate()
                if (p == null || hypot(e.x - downX, e.y - downY) > u * 1.5f || !p.contains(e.x, e.y)) return true
                if (p === menuRect) onOpenMenu()
                else if (p === camRect) onOpenCameras()
                else if (p === backRect) { if (walk.back()) layout() }
                else items.firstOrNull { it.rect === p }?.action?.invoke()
            }
        }
        return true
    }

    override fun onDraw(canvas: Canvas) {
        text.textAlign = Paint.Align.LEFT; text.setShadowLayer(u * 0.15f, 0f, 0f, Color.BLACK)
        text.color = DIM; text.textSize = u * 0.8f
        canvas.drawText("BASE", u * 1f, u * 1.6f, text)
        text.color = FG; text.textSize = u * 1.7f
        canvas.drawText(walk.room.name.uppercase(), u * 1f, u * 3.5f, text)
        text.clearShadowLayer()

        stroke.strokeWidth = u * 0.05f
        for (it in items) {
            val down = pressed === it.rect
            panel(canvas, it.rect, down)
            text.color = FG; text.textSize = min(u * 0.85f, it.rect.height() * 0.5f)
            canvas.drawText(it.label, it.rect.left + u * 0.5f, it.rect.centerY() + text.textSize * 0.35f, text)
            text.textAlign = Paint.Align.RIGHT; text.color = DIM
            canvas.drawText(">", it.rect.right - u * 0.45f, it.rect.centerY() + text.textSize * 0.35f, text)
            text.textAlign = Paint.Align.LEFT
        }

        text.textSize = u * 0.95f; text.textAlign = Paint.Align.CENTER; text.color = FG
        for ((r, label) in listOf(menuRect to "STATUS", camRect to "CAMERAS")) {
            panel(canvas, r, pressed === r)
            canvas.drawText(label, r.centerX(), r.centerY() + u * 0.33f, text)
        }
        text.textAlign = Paint.Align.LEFT

        text.textSize = u * 1.05f; text.setShadowLayer(u * 0.15f, 0f, 0f, Color.BLACK)
        text.color = if (!walk.canGoBack) FAINT else if (pressed === backRect) FG else DIM
        canvas.drawText("< Back", backRect.left, backRect.centerY() + u * 0.38f, text)
        text.clearShadowLayer()
    }

    /** A translucent button, so the room shows through. */
    private fun panel(canvas: Canvas, r: RectF, down: Boolean) {
        fill.color = if (down) PANEL_DOWN else PANEL; canvas.drawRoundRect(r, u * 0.22f, u * 0.22f, fill)
        stroke.color = if (down) FG else EDGE_COLOR; canvas.drawRoundRect(r, u * 0.22f, u * 0.22f, stroke)
    }

    private companion object {
        const val BG = 0xFF0B0A10.toInt()
        const val FG = 0xFFE8E6F0.toInt()
        const val DIM = 0xFF9A96B0.toInt()
        const val FAINT = 0xFF6A6680.toInt()
        const val PANEL = 0xB416141F.toInt()
        const val PANEL_DOWN = 0xE02A2740.toInt()
        const val EDGE_COLOR = 0xFF5A5780.toInt()
    }
}
