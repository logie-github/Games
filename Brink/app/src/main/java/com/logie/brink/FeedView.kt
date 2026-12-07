package com.logie.brink

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.BitmapShader
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.Path
import android.graphics.Rect
import android.graphics.RectF
import android.graphics.Shader
import android.graphics.Typeface
import android.os.SystemClock
import android.view.MotionEvent
import android.view.View
import com.logie.brink.engine.Actor
import com.logie.brink.engine.ActorState
import com.logie.brink.engine.Camera
import com.logie.brink.engine.Polygon
import com.logie.brink.engine.Simulation
import com.logie.brink.engine.Vec2
import com.logie.brink.engine.World
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.Random
import kotlin.math.hypot
import kotlin.math.min

/**
 * The security monitor. Each feed is composited the way pre-rendered adventure games do it:
 *   1. the background plate,
 *   2. actors, farthest first, scaled by distance to the horizon,
 *   3. after each actor, every foreground cut-out that actor is standing behind,
 *      repainted from the plate itself through a BitmapShader.
 */
class FeedView(context: Context) : View(context) {
    private val world = World.parse(context.assets.open("feeds/world.json").bufferedReader().use { it.readText() })
    private val sprites = ZombieSprites(context.assets)
    private val sim = Simulation(world, sprites.models).apply { repeat(3) { spawnProwler() } }
    private val rnd = Random()

    private class Feed(val cam: Camera, val plate: Bitmap) {
        /** Paints plate pixels; used to redraw cut-outs in image coordinates. */
        val platePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { shader = BitmapShader(plate, Shader.TileMode.CLAMP, Shader.TileMode.CLAMP) }
        val cutouts = cam.occluders.map { pathOf(it.poly) }
        val walkPath = Path().apply { cam.walk.forEach { addPath(pathOf(it)) } }
        val holePath = Path().apply { cam.holes.forEach { addPath(pathOf(it)) } }
    }

    private val feeds = world.cameras.map { cam ->
        val opts = BitmapFactory.Options().apply { inPreferredConfig = Bitmap.Config.RGB_565; inScaled = false }
        Feed(cam, context.assets.open("feeds/${cam.image}").use { BitmapFactory.decodeStream(it, null, opts)!! })
    }

    private var current = 2            // start on the porch feed
    private var showLayers = false
    private var puppet: Actor? = null  // tap-to-walk test figure, layers mode only
    private var lastFrame = 0L
    private var staticUntil = 0L

    private val feedRect = RectF()
    private val toView = Matrix()
    private val toImage = Matrix()
    private val buttons = ArrayList<Pair<RectF, Int>>()   // index >= 0 camera, -1 layers toggle
    private val spriteMatrix = Matrix()
    private val actorBounds = RectF()
    private val frameSrc = Rect()
    private val frameDst = RectF()

    private val pixelPaint = Paint().apply { isFilterBitmap = false }
    private val shadowPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0x66000000 }
    private val hud = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0xFFE8E6F0.toInt(); typeface = Typeface.MONOSPACE }
    private val fill = Paint(Paint.ANTI_ALIAS_FLAG)
    private val stroke = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE }
    private val scanPaint = Paint().apply {
        val tile = Bitmap.createBitmap(1, 4, Bitmap.Config.ARGB_8888).apply { setPixel(0, 3, 0x30000000) }
        shader = BitmapShader(tile, Shader.TileMode.REPEAT, Shader.TileMode.REPEAT)
    }
    private val noise = Bitmap.createBitmap(160, 120, Bitmap.Config.ARGB_8888).apply {
        val px = IntArray(width * height) { val v = rnd.nextInt(256); Color.argb(255, v, v, v) }
        setPixels(px, 0, width, 0, 0, width, height)
    }
    private val noisePaint = Paint().apply { isFilterBitmap = false }
    private val clock = SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.US)

    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
        buttons.clear()
        val landscape = w > h
        val panel = if (landscape) w * 0.22f else h * 0.24f
        val area = if (landscape) RectF(0f, 0f, w - panel, h.toFloat()) else RectF(0f, 0f, w.toFloat(), h - panel)
        val cam = feeds[0].cam
        val s = min(area.width() / cam.width, area.height() / cam.height)
        val fw = cam.width * s; val fh = cam.height * s
        feedRect.set(area.centerX() - fw / 2, area.centerY() - fh / 2, area.centerX() + fw / 2, area.centerY() + fh / 2)
        // Camera buttons in a grid, then the layers toggle.
        val pr = if (landscape) RectF(w - panel, 0f, w.toFloat(), h.toFloat()) else RectF(0f, h - panel, w.toFloat(), h.toFloat())
        val cols = if (landscape) 2 else 4
        val rows = if (landscape) 4 else 2
        val cw = pr.width() / cols; val ch = pr.height() / rows; val pad = min(cw, ch) * 0.08f
        for (i in 0..feeds.size) {
            val c = i % cols; val r = i / cols
            val rect = RectF(pr.left + c * cw + pad, pr.top + r * ch + pad, pr.left + (c + 1) * cw - pad, pr.top + (r + 1) * ch - pad)
            buttons.add(rect to if (i < feeds.size) i else -1)
        }
    }

    override fun onTouchEvent(e: MotionEvent): Boolean {
        if (e.actionMasked != MotionEvent.ACTION_DOWN) return true
        for ((rect, id) in buttons) if (rect.contains(e.x, e.y)) {
            if (id >= 0) { if (id != current) { current = id; staticUntil = SystemClock.uptimeMillis() + 260 } }
            else { showLayers = !showLayers; if (!showLayers) { puppet?.let { sim.actors.remove(it) }; puppet = null } }
            return true
        }
        if (showLayers && feedRect.contains(e.x, e.y)) {
            // Layers mode: tap the ground to walk a test figure there and check depth sorting.
            val pt = floatArrayOf(e.x, e.y); toImage.mapPoints(pt)
            val target = Vec2(pt[0], pt[1]); val camId = feeds[current].cam.id
            val p = puppet
            if (p == null || p.cam.id != camId) {
                p?.let { sim.actors.remove(it) }
                puppet = sim.spawnAt(camId, target, autonomous = false)
            } else sim.walkTo(p, target)
        }
        return true
    }

    override fun onDraw(canvas: Canvas) {
        val now = SystemClock.uptimeMillis()
        val dt = if (lastFrame == 0L) 0f else min(0.1f, (now - lastFrame) / 1000f)
        lastFrame = now
        sim.update(dt)

        canvas.drawColor(0xFF0B0A10.toInt())
        val feed = feeds[current]; val cam = feed.cam
        toView.setRectToRect(RectF(0f, 0f, cam.width.toFloat(), cam.height.toFloat()), feedRect, Matrix.ScaleToFit.FILL)
        toView.invert(toImage)

        canvas.save()
        canvas.clipRect(feedRect)
        canvas.concat(toView)                       // from here on: image pixel coordinates
        canvas.drawBitmap(feed.plate, 0f, 0f, pixelPaint)
        for (a in sim.visibleIn(cam.id)) drawActor(canvas, feed, a)
        if (showLayers) drawLayers(canvas, feed)
        canvas.restore()

        drawMonitorEffects(canvas, now)
        drawHud(canvas, cam, now)
        drawButtons(canvas, now)
        postInvalidateOnAnimation()
    }

    private fun drawActor(canvas: Canvas, feed: Feed, a: Actor) {
        val cam = feed.cam
        val foot = a.pos; val head = cam.head(foot)
        val up = head - foot; val len = up.length()
        if (len < 3f) return
        // Affine map from frame pixels to the plate: the frame's foot anchor lands on the
        // actor's foot, and one body height above it lands on the projected head.
        val body = sprites.bodyPx(cam.sprites)
        val ax = sprites.anchorX; val ay = sprites.anchorY
        val src = floatArrayOf(ax, ay, ax, ay - body, ax + body, ay)
        val dst = floatArrayOf(foot.x, foot.y, head.x, head.y, foot.x - up.y, foot.y + up.x)
        spriteMatrix.setPolyToPoly(src, 0, dst, 0, 3)
        val halfW = len * 0.2f

        canvas.drawOval(foot.x - halfW * 1.1f, foot.y - halfW * 0.3f, foot.x + halfW * 1.1f, foot.y + halfW * 0.3f, shadowPaint)
        sprites.frame(a.heading, a.state == ActorState.WALKING, a.phase, frameSrc)
        frameDst.set(0f, 0f, sprites.frameW.toFloat(), sprites.frameH.toFloat())
        canvas.save(); canvas.concat(spriteMatrix)
        canvas.drawBitmap(sprites.atlas(a.model.id, cam.sprites), frameSrc, frameDst, pixelPaint)
        canvas.restore()

        // Repaint whatever scenery this actor is standing behind.
        actorBounds.set(frameDst); spriteMatrix.mapRect(actorBounds)
        actorBounds.union(foot.x - halfW * 1.1f, foot.y - halfW * 0.3f, foot.x + halfW * 1.1f, foot.y + halfW * 0.3f)
        cam.occluders.forEachIndexed { i, o ->
            if (o.hides(foot) && actorBounds.intersects(o.minX, o.minY, o.maxX, o.maxY)) {
                canvas.save(); canvas.clipRect(actorBounds)
                canvas.drawPath(feed.cutouts[i], feed.platePaint)
                canvas.restore()
            }
        }
    }

    private fun drawLayers(canvas: Canvas, feed: Feed) {
        fill.color = 0x4040E060; canvas.drawPath(feed.walkPath, fill)
        fill.color = 0x70202020; canvas.drawPath(feed.holePath, fill)
        stroke.strokeWidth = 3f
        feed.cam.occluders.forEachIndexed { i, o ->
            stroke.color = if (o.alwaysFront) 0xFF30A0FF.toInt() else 0xFFFF40E0.toInt()
            canvas.drawPath(feed.cutouts[i], stroke)
            if (o.base.size > 1) {
                stroke.color = 0xFFFFE030.toInt()
                for (k in 0 until o.base.size - 1) canvas.drawLine(o.base[k].x, o.base[k].y, o.base[k + 1].x, o.base[k + 1].y, stroke)
            }
        }
        stroke.color = 0xFFFF3030.toInt(); stroke.strokeWidth = 2f
        canvas.drawLine(0f, feed.cam.horizonY(0f), feed.cam.width.toFloat(), feed.cam.horizonY(feed.cam.width.toFloat()), stroke)
        fill.color = Color.WHITE
        for (p in feed.cam.exits.values) canvas.drawCircle(p.x, p.y, 7f, fill)
    }

    private fun drawMonitorEffects(canvas: Canvas, now: Long) {
        canvas.drawRect(feedRect, scanPaint)
        // Faint rolling grain, and a burst of static right after switching feeds.
        val burst = now < staticUntil
        noisePaint.alpha = if (burst) 235 else 14
        val m = Matrix().apply {
            setRectToRect(RectF(0f, 0f, noise.width.toFloat(), noise.height.toFloat()), feedRect, Matrix.ScaleToFit.FILL)
            preTranslate(-rnd.nextInt(40).toFloat(), -rnd.nextInt(30).toFloat()); preScale(1.3f, 1.3f)
        }
        canvas.save(); canvas.clipRect(feedRect); canvas.drawBitmap(noise, m, noisePaint); canvas.restore()
    }

    private fun drawHud(canvas: Canvas, cam: Camera, now: Long) {
        val u = feedRect.height() / 28f
        hud.textSize = u; hud.textAlign = Paint.Align.LEFT; hud.setShadowLayer(u * 0.12f, 0f, 0f, Color.BLACK)
        canvas.drawText("CAM %02d  %s".format(current + 1, cam.name), feedRect.left + u, feedRect.top + u * 1.6f, hud)
        canvas.drawText(clock.format(Date()), feedRect.left + u, feedRect.bottom - u * 0.8f, hud)
        hud.textAlign = Paint.Align.RIGHT
        canvas.drawText("REC", feedRect.right - u, feedRect.top + u * 1.6f, hud)
        if (now / 600 % 2 == 0L) { fill.color = 0xFFE03030.toInt(); canvas.drawCircle(feedRect.right - u * 3.4f, feedRect.top + u * 1.25f, u * 0.32f, fill) }
        if (sim.motionIn(cam.id)) canvas.drawText("MOTION", feedRect.right - u, feedRect.bottom - u * 0.8f, hud)
        hud.clearShadowLayer()
    }

    private fun drawButtons(canvas: Canvas, now: Long) {
        for ((rect, id) in buttons) {
            val on = if (id >= 0) id == current else showLayers
            val radius = min(rect.width(), rect.height()) * 0.12f
            fill.color = if (on) 0xFF3A3654.toInt() else 0xFF1B1926.toInt()
            canvas.drawRoundRect(rect, radius, radius, fill)
            stroke.color = if (on) 0xFFB8B2D8.toInt() else 0xFF3C3950.toInt(); stroke.strokeWidth = rect.height() * 0.02f
            canvas.drawRoundRect(rect, radius, radius, stroke)
            hud.textAlign = Paint.Align.CENTER
            if (id >= 0) {
                hud.textSize = min(rect.height() * 0.30f, rect.width() * 0.22f)
                canvas.drawText("CAM %02d".format(id + 1), rect.centerX(), rect.centerY(), hud)
                hud.textSize = min(rect.height() * 0.16f, rect.width() * 0.11f)
                canvas.drawText(feeds[id].cam.name, rect.centerX(), rect.centerY() + rect.height() * 0.26f, hud)
                // Motion lamp: lit while anything is moving in that feed.
                val lit = sim.motionIn(feeds[id].cam.id) && now / 350 % 2 == 0L
                fill.color = if (lit) 0xFFE03030.toInt() else 0xFF3A2228.toInt()
                canvas.drawCircle(rect.right - rect.height() * 0.16f, rect.top + rect.height() * 0.16f, rect.height() * 0.06f, fill)
            } else {
                hud.textSize = min(rect.height() * 0.22f, rect.width() * 0.16f)
                canvas.drawText("LAYERS", rect.centerX(), rect.centerY() + hud.textSize * 0.35f, hud)
            }
        }
    }

    private companion object {
        fun pathOf(poly: Polygon) = Path().apply {
            moveTo(poly[0].x, poly[0].y)
            for (k in 1 until poly.size) lineTo(poly[k].x, poly[k].y)
            close()
        }
    }
}
