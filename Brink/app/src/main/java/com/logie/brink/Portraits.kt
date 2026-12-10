package com.logie.brink

import android.content.res.AssetManager
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.RectF

/**
 * The six of the party drawn head and shoulders (assets/portraits/<growth id>.webp, made from their own sprites by
 * tools/make_portraits.py), for wherever somebody is met, talked to or listed. Anybody without one (a stranger, a
 * household) has no portrait, and the caller cuts a face from their sprite as before.
 */
object Portraits {
    private val cache = HashMap<String, Bitmap?>()
    private val pixels = Paint().apply { isFilterBitmap = false }
    private val box = RectF()

    /** [model]'s portrait, or null when there is none. Looked for once per model. */
    fun of(assets: AssetManager, model: String): Bitmap? {
        if (cache.containsKey(model)) return cache[model]
        val opts = BitmapFactory.Options().apply { inScaled = false }
        val bmp = try { assets.open("portraits/$model.webp").use { BitmapFactory.decodeStream(it, null, opts) } } catch (e: java.io.IOException) { null }
        cache[model] = bmp
        return bmp
    }

    /**
     * Draws [model]'s portrait filling [r]. With [bob] (a fraction of its height, for somebody talking) it is drawn a
     * little larger than [r], moved by that much and clipped, so the movement never shows an edge. False, with
     * nothing drawn, when there is no portrait.
     */
    fun draw(c: Canvas, assets: AssetManager, model: String, r: RectF, bob: Float? = null): Boolean {
        val bmp = of(assets, model) ?: return false
        val m = if (bob != null) r.height() * 0.04f else 0f
        val dy = (bob ?: 0f) * r.height()
        box.set(r.left - m, r.top - m + dy, r.right + m, r.bottom + m + dy)
        c.save(); c.clipRect(r)
        c.drawBitmap(bmp, null, box, pixels)
        c.restore()
        return true
    }
}
