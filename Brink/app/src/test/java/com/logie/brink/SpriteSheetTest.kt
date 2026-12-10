package com.logie.brink

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.PorterDuff
import android.graphics.PorterDuffColorFilter
import android.graphics.Rect
import android.graphics.RectF
import app.cash.paparazzi.Paparazzi
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import kotlin.random.Random

/**
 * The cut-down sprite sheets ([SpriteSheet], drawn through [SpriteAtlas]) draw what the whole decoded atlas drew:
 * every frame of a spread of atlases, drawn both ways with the real graphics library (layoutlib, through Paparazzi) at
 * the sizes and slants the views use, and with the views' paints.
 *
 * Drawn at its own size a frame comes out pixel for pixel the same. Scaled, the part of a frame drawn maps onto the
 * screen by the same sum done in a different order, so the two can round differently in the last bit of a float: a
 * screen pixel whose centre falls within about a millionth of a pixel of the edge between two of the sprite's pixels
 * can take the one next to it. That is the same as moving the figure a millionth of a pixel; here it is held to a
 * small share of the pixels drawn.
 */
class SpriteSheetTest {
    @get:Rule val paparazzi = Paparazzi()
    private val context get() = paparazzi.context

    private fun decode(path: String): Bitmap =
        context.assets.open(path).use { BitmapFactory.decodeStream(it, null, BitmapFactory.Options().apply { inScaled = false })!! }

    /** How the views map a frame onto their canvas: shrunk, as drawn, enlarged, slanted like a feed's figure, and lying down like its dead. */
    private val placings: List<Matrix> by lazy { listOf(
        Matrix().apply { setScale(0.37f, 0.37f); postTranslate(3.3f, 1.7f) },
        Matrix(),
        Matrix().apply { setScale(2.31f, 2.31f); postTranslate(-0.4f, 5.25f) },
        Matrix().apply { setPolyToPoly(floatArrayOf(76f, 170f, 76f, 46.4f, 199.6f, 170f), 0, floatArrayOf(181.3f, 402.7f, 176.2f, 101.9f, 482.1f, 397.6f), 0, 3) },
        Matrix().apply { setPolyToPoly(floatArrayOf(76f, 170f, 76f, 46.4f, 199.6f, 170f), 0, floatArrayOf(40.5f, 220.25f, 230.7f, 205.6f, 52.7f, 391.1f), 0, 3) },
    ) }
    private val paints by lazy { listOf(
        null,
        Paint().apply { isFilterBitmap = false },
        Paint().apply { isFilterBitmap = false; colorFilter = TimeOfDay.NIGHT.indoorFilter },
        Paint().apply { isFilterBitmap = false; colorFilter = PorterDuffColorFilter(0x99FF2020.toInt(), PorterDuff.Mode.SRC_ATOP) },
        Paint().apply { isFilterBitmap = true },
    ) }

    private fun pixels(draw: (Canvas) -> Unit): IntArray {
        val b = Bitmap.createBitmap(W, H, Bitmap.Config.ARGB_8888)
        draw(Canvas(b))
        return IntArray(W * H).also { b.getPixels(it, 0, W, 0, 0, W, H) }
    }

    /** Pixels that differ, and pixels drawn, at each placing. */
    private val differ = LongArray(5)
    private val inked = LongArray(5)

    /** Every frame of [atlas] (the whole decoded one) against [sheet], in every placing, with every paint. */
    private fun compare(what: String, atlas: Bitmap, sheet: SpriteAtlas, frameW: Int, frameH: Int) {
        val src = Rect(); val dst = RectF(0f, 0f, frameW.toFloat(), frameH.toFloat())
        var drawn = 0
        for (row in 0 until atlas.height / frameH) for (col in 0 until atlas.width / frameW) for (k in placings.indices) {
            src.set(col * frameW, row * frameH, (col + 1) * frameW, (row + 1) * frameH)
            val m = placings[k]; val p = paints[(row * 3 + col + k) % paints.size]
            val before = pixels { it.concat(m); it.drawBitmap(atlas, src, dst, p) }
            val after = pixels { it.concat(m); sheet.draw(it, src, dst, p) }
            val n = before.indices.count { before[it] != after[it] }
            if (k == 1) assertEquals("$what frame $col,$row at its own size: pixels that differ", 0, n)
            differ[k] += n.toLong(); inked[k] += before.count { it != 0 }.toLong()
            if (before.any { it != 0 }) drawn++
        }
        assertTrue("$what: something was drawn", drawn > 0)
    }

    @Test fun framesDrawTheSame() {
        val sets = listOf(Sprites.zombies(context) to "zombies", Sprites.humans(context) to "humans", Sprites.npcs(context) to "npcs")
        for ((set, dir) in sets) for (model in set.models.shuffled(Random(3)).take(2)) for (pitch in listOf("low", "mid")) {
            compare("$dir/${model.id}_$pitch", decode("$dir/${model.id}_$pitch.png"), set.atlas(model.id, pitch), set.frameW, set.frameH)
            if (set.poses.isNotEmpty())
                compare("$dir/${model.id}_pose_$pitch", decode("$dir/${model.id}_pose_$pitch.png"), set.poseAtlas(model.id, pitch), set.frameW, set.frameH)
        }
        println("SPRITE SHEETS: pixels that differ / pixels drawn, by placing: " + placings.indices.joinToString { "${differ[it]}/${inked[it]}" })
        for (k in placings.indices) assertTrue("placing $k: ${differ[k]} of ${inked[k]} pixels differ", differ[k] * 50 < inked[k])
    }

    /** The head-and-shoulders crop the sheets and the talk cut from a standing frame, scaled up into a square. */
    @Test fun faceCropsDrawTheSame() {
        val set = Sprites.humans(context)
        for (model in set.models) {
            val atlas = decode("humans/${model.id}_low.png")
            val body = set.bodyPx("low"); val src = Rect(); set.frame(0, false, 0f, src)
            val side = body * 0.38f; val cx = src.left + set.anchorX; val topY = src.top + set.anchorY - body * 1.03f
            src.set((cx - side / 2).toInt(), topY.toInt(), (cx + side / 2).toInt(), (topY + side).toInt())
            val dst = RectF(10.5f, 12.25f, 210.5f, 212.25f)
            val p = Paint().apply { isFilterBitmap = false }
            val before = pixels { it.drawBitmap(atlas, src, dst, p) }
            val after = pixels { set.atlas(model.id, "low").draw(it, src, dst, p) }
            assertEquals("${model.id} face: pixels that differ", 0, before.indices.count { before[it] != after[it] })
        }
    }

    /** A recoloured look is cut down from the recoloured atlas like any other. */
    @Test fun looksDrawTheSame() {
        val set = Sprites.npcs(context)
        val model = set.models.first { set.hasLooks(it.id) }.id
        val look = set.rollLook(model, Random(11))
        assertTrue(!look.plain)
        val whole = set.atlas(model, "low", look)
        // the plain atlas differs from the look, so drawing the look must not give the plain pixels
        val src = Rect(); set.frame(0, false, 0f, src); val dst = RectF(0f, 0f, set.frameW.toFloat(), set.frameH.toFloat())
        val plain = pixels { set.atlas(model, "low").draw(it, src, dst, null) }
        val looked = pixels { whole.draw(it, src, dst, null) }
        assertTrue("the look changes the figure", plain.indices.any { plain[it] != looked[it] })
        assertEquals(set.frameH * 8, whole.height)
        // one sprite set per sheet, whoever asks
        assertTrue(Sprites.npcs(context) === set)
        assertTrue(Sprites.zombies(context) === Sprites.of(context, "zombies", "zombies.json"))
    }

    @Test fun budgetAndTrim() {
        assertEquals(16 shl 20, Sprites.budgetFor(64))            // an eighth would be 8 MB: no less than 16
        assertEquals(24 shl 20, Sprites.budgetFor(192))
        assertEquals(48 shl 20, Sprites.budgetFor(512))           // no more than 48
        val set = Sprites.zombies(context); val src = Rect(); set.frame(0, false, 0f, src)
        set.atlas(set.models.first().id, "mid").draw(Canvas(Bitmap.createBitmap(4, 4, Bitmap.Config.ARGB_8888)), src, RectF(0f, 0f, 4f, 4f), null)
        assertTrue(Sprites.bytes in 1..Sprites.budget)
        @Suppress("DEPRECATION") Sprites.trim(android.content.ComponentCallbacks2.TRIM_MEMORY_UI_HIDDEN)
        assertEquals("let go of in the background", 0, Sprites.bytes)
    }

    private companion object { const val W = 520; const val H = 460 }
}
