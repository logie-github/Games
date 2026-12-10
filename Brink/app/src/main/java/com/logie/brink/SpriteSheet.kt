package com.logie.brink

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Rect
import android.graphics.RectF

/**
 * One baked sprite atlas (tools/bake_zombies.py: a row of frames per heading) as the views draw it. Nothing is
 * decoded here: [draw] takes the rows it needs from the app's sprite cache ([Sprites]), which decodes the atlas when
 * they are not there.
 *
 * Callers think in the baked atlas: [draw] takes a source rectangle in it (a frame, or part of one, as
 * [ZombieSprites.frame] and the face crops give) and draws it as `Canvas.drawBitmap` would have drawn it from the
 * whole decoded atlas.
 */
class SpriteAtlas internal constructor(name: String, private val rows: Int, private val frameH: Int, private val load: () -> List<SpriteSheet>) {
    private val keys = Array(rows) { "$name@$it" }

    /** The baked atlas's height, from the atlas itself. */
    val height: Int get() = Sprites.row(keys, 0, load).atlasHeight

    fun draw(c: Canvas, src: Rect, dst: RectF, paint: Paint?) {
        if (src.width() <= 0 || src.height() <= 0) return
        val r0 = Math.floorDiv(src.top, frameH).coerceAtLeast(0); val r1 = Math.floorDiv(src.bottom - 1, frameH).coerceAtMost(rows - 1)
        for (r in r0..r1) Sprites.row(keys, r, load).draw(c, src, dst, paint)
    }
}

/**
 * One row (one heading) of a sprite atlas as it is kept in memory: every frame cut down to the pixels it actually has,
 * packed side by side.
 *
 * The baked atlases give each frame a 152x192 cell, and a body fills only part of it; decoded whole, one atlas is
 * 8 MB, though a figure on screen only ever shows one heading of it at a time. Here each frame keeps the box round its
 * opaque pixels, grown by one clear pixel on every side so that whatever is sampled at its edge is the same clear
 * pixel it was in the cell, with a clear pixel between boxes.
 *
 * [draw] takes a source rectangle in the whole baked atlas and draws the part of it that lies in this row and has
 * anything in it, onto the matching part of the destination. The mapping from source to destination is the one the
 * whole rectangle had, so every pixel lands where it did when the whole atlas was drawn (scaled, up to the last bit of
 * a float: see SpriteSheetTest).
 */
class SpriteSheet private constructor(
    private val bitmap: Bitmap?,
    private val row: Int,
    val atlasHeight: Int,
    private val frameW: Int,
    private val frameH: Int,
    private val cols: Int,
    /** Per frame: its box in the frame's cell (left, top, right, bottom; right <= left when the frame is empty), then
     *  where the box sits in [bitmap] (x, y). */
    private val boxes: IntArray,
) {
    /** Bytes the packed pixels take. */
    val bytes: Int get() = bitmap?.let { it.width * it.height * 4 } ?: 0

    private val part = Rect()
    private val to = RectF()

    /** Draws what of [src] (in the whole baked atlas) lies in this row into the matching part of [dst], with [paint]. */
    fun draw(c: Canvas, src: Rect, dst: RectF, paint: Paint?) {
        val bmp = bitmap ?: return
        if (src.width() <= 0 || src.height() <= 0) return
        val sx = dst.width() / src.width(); val sy = dst.height() / src.height()
        val c0 = Math.floorDiv(src.left, frameW).coerceAtLeast(0); val c1 = Math.floorDiv(src.right - 1, frameW).coerceAtMost(cols - 1)
        for (col in c0..c1) {
            val i = col * 6
            if (boxes[i + 2] <= boxes[i]) continue
            val ox = col * frameW + boxes[i]; val oy = row * frameH + boxes[i + 1]
            val l = maxOf(src.left, ox); val t = maxOf(src.top, oy)
            val r = minOf(src.right, col * frameW + boxes[i + 2]); val b = minOf(src.bottom, row * frameH + boxes[i + 3])
            if (l >= r || t >= b) continue
            part.set(boxes[i + 4] + l - ox, boxes[i + 5] + t - oy, boxes[i + 4] + r - ox, boxes[i + 5] + b - oy)
            to.set(dst.left + (l - src.left) * sx, dst.top + (t - src.top) * sy, dst.left + (r - src.left) * sx, dst.top + (b - src.top) * sy)
            c.drawBitmap(bmp, part, to, paint)
        }
    }

    companion object {
        /** Clear pixels kept round each frame's box, and left between boxes. */
        private const val RING = 1
        private const val GAP = 1

        /**
         * [atlas] (frames of [frameW] x [frameH] in a grid) cut down and packed, a sheet per row. [atlas] is only
         * read: the caller, which decoded it for this, can recycle it afterwards, since it is never drawn.
         */
        fun pack(atlas: Bitmap, frameW: Int, frameH: Int): List<SpriteSheet> {
            val w = atlas.width; val h = atlas.height
            val cols = w / frameW; val rows = h / frameH
            val band = IntArray(w * frameH)
            return List(rows) { r ->
                atlas.getPixels(band, 0, w, 0, r * frameH, w, frameH)
                val boxes = IntArray(cols * 6)
                var x = GAP; var shelf = 0
                for (col in 0 until cols) {
                    var l = frameW; var t = frameH; var rr = -1; var b = -1
                    for (y in 0 until frameH) {
                        val line = y * w + col * frameW
                        for (xx in 0 until frameW) if (band[line + xx] ushr 24 != 0) {
                            if (xx < l) l = xx
                            if (xx > rr) rr = xx
                            if (y < t) t = y
                            b = y
                        }
                    }
                    if (rr < 0) continue                                // nothing in this frame
                    val i = col * 6
                    boxes[i] = (l - RING).coerceAtLeast(0); boxes[i + 1] = (t - RING).coerceAtLeast(0)
                    boxes[i + 2] = (rr + 1 + RING).coerceAtMost(frameW); boxes[i + 3] = (b + 1 + RING).coerceAtMost(frameH)
                    boxes[i + 4] = x; boxes[i + 5] = GAP
                    x += boxes[i + 2] - boxes[i] + GAP
                    shelf = maxOf(shelf, boxes[i + 3] - boxes[i + 1])
                }
                if (shelf == 0) return@List SpriteSheet(null, r, h, frameW, frameH, cols, boxes)
                // The boxes' pixels copied across. getPixels gives colours with their alpha taken out and createBitmap
                // puts it back; the sheets' alpha is 0, 254 or 255, for which that comes back to the very same pixel.
                val packW = x; val packH = shelf + 2 * GAP
                val px = IntArray(packW * packH)
                for (col in 0 until cols) {
                    val i = col * 6
                    if (boxes[i + 2] <= boxes[i]) continue
                    val bw = boxes[i + 2] - boxes[i]
                    for (y in boxes[i + 1] until boxes[i + 3])
                        System.arraycopy(band, y * w + col * frameW + boxes[i], px, (GAP + y - boxes[i + 1]) * packW + boxes[i + 4], bw)
                }
                SpriteSheet(Bitmap.createBitmap(px, packW, packH, Bitmap.Config.ARGB_8888), r, h, frameW, frameH, cols, boxes)
            }
        }
    }
}
