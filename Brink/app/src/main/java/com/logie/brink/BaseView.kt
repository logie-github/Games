package com.logie.brink

import android.content.Context
import android.graphics.Canvas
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
 * The base menu: the room the player is in and a row for each room that can be entered
 * from it. "Back" in the bottom-left returns to the room the player came from.
 */
class BaseView(context: Context, game: Game, private val onOpenCameras: () -> Unit, private val onOpenMenu: () -> Unit,
               private val onLookAround: (roomId: String) -> Unit = {}) : View(context) {
    private val walk = game.walk

    private class Item(val label: String, val rect: RectF, val action: () -> Unit)
    private val items = ArrayList<Item>()
    private val backRect = RectF()
    private val menuRect = RectF()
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
        items.clear()
        val entries = ArrayList<Pair<String, () -> Unit>>()
        for (r in walk.room.doors) entries.add(r.name to { go(r) })
        // Rooms that have a shot of their own can be looked around.
        if (walk.room.id in LOOKABLE) entries.add("Look Around" to { onLookAround(walk.room.id) })
        // The camera monitor lives in the office.
        if (walk.room.id == "office") entries.add("Security Cameras" to onOpenCameras)

        // One column when it fits, otherwise two; rows are sized for a thumb.
        val top = u * 5.2f; val bottom = height - u * 3.6f
        val rowH = u * 2.1f; val gap = u * 0.45f
        val perCol = ((bottom - top + gap) / (rowH + gap)).toInt().coerceAtLeast(1)
        val cols = (entries.size + perCol - 1) / perCol
        val colW = min(u * 16f, (width - u * 3f - (cols - 1) * u) / cols)
        entries.forEachIndexed { i, (label, action) ->
            val c = i / perCol; val r = i % perCol
            val x = u * 1.5f + c * (colW + u); val y = top + r * (rowH + gap)
            items.add(Item(label, RectF(x, y, x + colW, y + rowH), action))
        }
        backRect.set(u * 1.5f, height - u * 3f, u * 8.5f, height - u * 0.9f)
        menuRect.set(width - u * 7.5f, u * 0.9f, width - u * 1.5f, u * 3f)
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
                invalidate()
            }
            MotionEvent.ACTION_CANCEL -> { pressed = null; invalidate() }
            MotionEvent.ACTION_UP -> {
                val p = pressed; pressed = null; invalidate()
                if (p == null || hypot(e.x - downX, e.y - downY) > u * 1.5f || !p.contains(e.x, e.y)) return true
                if (p === menuRect) onOpenMenu()
                else if (p === backRect) { if (walk.back()) layout() }
                else items.firstOrNull { it.rect === p }?.action?.invoke()
            }
        }
        return true
    }

    override fun onDraw(canvas: Canvas) {
        canvas.drawColor(BG)
        text.textAlign = Paint.Align.LEFT
        text.color = DIM; text.textSize = u * 0.9f
        canvas.drawText("BASE", u * 1.5f, u * 1.9f, text)
        text.color = FG; text.textSize = u * 2f
        canvas.drawText(walk.room.name.uppercase(), u * 1.5f, u * 4.1f, text)

        stroke.strokeWidth = u * 0.06f
        text.textSize = u * 1.05f
        for (it in items) {
            val down = pressed === it.rect
            fill.color = if (down) PANEL_DOWN else PANEL; canvas.drawRoundRect(it.rect, u * 0.25f, u * 0.25f, fill)
            stroke.color = if (down) FG else EDGE_COLOR; canvas.drawRoundRect(it.rect, u * 0.25f, u * 0.25f, stroke)
            text.color = FG
            canvas.drawText(it.label, it.rect.left + u * 0.9f, it.rect.centerY() + u * 0.37f, text)
            text.textAlign = Paint.Align.RIGHT; text.color = DIM
            canvas.drawText(">", it.rect.right - u * 0.8f, it.rect.centerY() + u * 0.37f, text)
            text.textAlign = Paint.Align.LEFT
        }

        val menuDown = pressed === menuRect
        fill.color = if (menuDown) PANEL_DOWN else PANEL; canvas.drawRoundRect(menuRect, u * 0.25f, u * 0.25f, fill)
        stroke.color = if (menuDown) FG else EDGE_COLOR; canvas.drawRoundRect(menuRect, u * 0.25f, u * 0.25f, stroke)
        text.color = FG; text.textAlign = Paint.Align.CENTER
        canvas.drawText("STATUS", menuRect.centerX(), menuRect.centerY() + u * 0.37f, text)
        text.textAlign = Paint.Align.LEFT

        text.textSize = u * 1.15f
        text.color = if (!walk.canGoBack) FAINT else if (pressed === backRect) FG else DIM
        canvas.drawText("< Back", backRect.left, backRect.centerY() + u * 0.4f, text)
    }

    private companion object {
        /** Rooms with a plate in assets/rooms. */
        val LOOKABLE = setOf("kitchen", "living", "office", "game", "workshop")
        const val BG = 0xFF0B0A10.toInt()
        const val FG = 0xFFE8E6F0.toInt()
        const val DIM = 0xFF9A96B0.toInt()
        const val FAINT = 0xFF3A3748.toInt()
        const val PANEL = 0xFF16141F.toInt()
        const val PANEL_DOWN = 0xFF2A2740.toInt()
        const val EDGE_COLOR = 0xFF34304A.toInt()
    }
}
