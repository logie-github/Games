package com.logie.brink

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Path
import android.graphics.Rect
import android.graphics.RectF
import android.graphics.Region
import android.os.Build
import com.logie.brink.engine.Limb
import com.logie.brink.engine.Stump
import com.logie.brink.engine.Stumps

/**
 * Draws one frame of a human atlas for somebody who has lost a hand or a foot. The atlases are baked whole, so the
 * limb is taken off as the frame is drawn: where the missing part stands clear of the body ([Stump.State.FREE]) it is
 * clipped out of the drawing, so whatever is behind the figure shows there, and a short pale dressing with a spot of
 * red is drawn on the end of the limb; where it lies in front of the body ([Stump.State.OVER]) clipping would cut a
 * hole in the body, so the dressing is drawn over it; where it is behind the body ([Stump.State.HIDDEN]) nothing is
 * done. Where each of these is in a frame comes from [Stumps], which follows the rig the atlases were baked from.
 * The dressing takes the frame's own tint, so it sits in the room's light with the figure.
 */
object StumpPainter {
    private val wrap = Paint().apply { style = Paint.Style.STROKE; strokeCap = Paint.Cap.ROUND; color = 0xFFBCB4A0.toInt() }
    private val seep = Paint().apply { color = 0xFF96281F.toInt() }
    private val cut = Path()
    private val found = ArrayList<Stump>(2)

    /** The stumps of [lost] on the walk frame [src] of a set whose frames are [frameW] wide and whose standing body is
     *  [bodyPx] tall, or on the frame of [pose] when that is not null. */
    fun of(lost: Set<Limb>, model: String, heading: Int, src: Rect, frameW: Int, bodyPx: Float, pose: String?): List<Stump> {
        found.clear()
        for (limb in lost) (if (pose != null) Stumps.pose(limb, model, heading, pose, bodyPx) else Stumps.walk(limb, model, heading, src.left / frameW, bodyPx))?.let { found.add(it) }
        return found
    }

    /** Draws the frame [src] of [sheet] into [dst] with [paint] as `Canvas.drawBitmap` would, less what [stumps] take
     *  off. ([anchorX], [anchorY]) is the frame's foot anchor in frame pixels. */
    @Suppress("DEPRECATION")
    fun draw(c: Canvas, sheet: Bitmap, src: Rect, dst: RectF, paint: Paint?, stumps: List<Stump>, anchorX: Float, anchorY: Float) {
        if (stumps.none { it.state != Stump.State.HIDDEN } || src.width() == 0 || src.height() == 0) { c.drawBitmap(sheet, src, dst, paint); return }
        val kx = dst.width() / src.width(); val ky = dst.height() / src.height()
        cut.rewind()
        for (s in stumps) if (s.state == Stump.State.FREE) for (k in 0..4) {
            val t = k / 4f
            cut.addCircle(dst.left + (anchorX + s.ax + (s.bx - s.ax) * t) * kx, dst.top + (anchorY + s.ay + (s.by - s.ay) * t) * ky, s.r * kx, Path.Direction.CW)
        }
        c.save()
        if (!cut.isEmpty) { if (Build.VERSION.SDK_INT >= 26) c.clipOutPath(cut) else c.clipPath(cut, Region.Op.DIFFERENCE) }
        c.drawBitmap(sheet, src, dst, paint)
        c.restore()
        wrap.colorFilter = paint?.colorFilter; seep.colorFilter = paint?.colorFilter
        wrap.alpha = paint?.alpha ?: 255; seep.alpha = paint?.alpha ?: 255
        for (s in stumps) {
            if (s.state == Stump.State.HIDDEN) continue
            val jx = dst.left + (anchorX + s.jx) * kx; val jy = dst.top + (anchorY + s.jy) * ky
            if (s.state == Stump.State.FREE) {
                // the dressing runs down the limb to where it now ends
                wrap.strokeWidth = WRAP * kx
                c.drawLine(dst.left + (anchorX + s.ux) * kx, dst.top + (anchorY + s.uy) * ky, jx, jy, wrap)
                c.drawCircle(jx, jy, SEEP * kx, seep)
            } else {
                // in front of the body: the dressing covers what would have been cut away
                val ex = dst.left + (anchorX + (s.ax + s.bx) / 2f) * kx; val ey = dst.top + (anchorY + (s.ay + s.by) / 2f) * ky
                wrap.strokeWidth = WRAP * 1.3f * kx
                c.drawLine(jx, jy, ex, ey, wrap)
                c.drawCircle(ex, ey, SEEP * kx, seep)
            }
        }
    }

    /** Width of the dressing and size of the red on it, in frame pixels. */
    private const val WRAP = 5f
    private const val SEEP = 1.4f
}
