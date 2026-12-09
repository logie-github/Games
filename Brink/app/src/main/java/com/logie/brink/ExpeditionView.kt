package com.logie.brink

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.DashPathEffect
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.graphics.Typeface
import android.media.MediaPlayer
import android.os.SystemClock
import android.view.MotionEvent
import android.view.View
import com.logie.brink.engine.AreaMap
import com.logie.brink.engine.Battle
import com.logie.brink.engine.BattleState
import com.logie.brink.engine.Enemy
import com.logie.brink.engine.Game
import com.logie.brink.engine.Journey
import com.logie.brink.engine.MapScale
import kotlin.math.min

/**
 * The walk to a house, drawn over the map: a marker moves along the planned route, leg by leg, and where the
 * journey says there are zombies the walk stops and [onFight] hands over to a battle. When the last leg is done the
 * player has reached the door. A fall in a fight ends the trip.
 */
class ExpeditionView(context: Context, private val game: Game, private val journey: Journey,
                     private val onFight: (List<Enemy>, (BattleState) -> Unit) -> Unit,
                     private val onArrive: () -> Unit, private val onFinish: () -> Unit) : View(context) {
    private enum class Phase { WALKING, MEETING, ARRIVED, FELL }
    private var phase = Phase.WALKING
    private var legStart = SystemClock.uptimeMillis()
    private var legFrom = 0f                       // metres walked when the current leg began
    private var walked = 0f
    private var steps: MediaPlayer? = null
    private var stopRect = RectF()

    private val map: Bitmap? = try { context.assets.open(AreaMap.IMAGE).use { BitmapFactory.decodeStream(it) } } catch (e: java.io.IOException) { null }
    private val fill = Paint(Paint.ANTI_ALIAS_FLAG)
    private val line = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; strokeCap = Paint.Cap.ROUND; strokeJoin = Paint.Join.ROUND }
    private val text = Paint(Paint.ANTI_ALIAS_FLAG).apply { typeface = Ui.type }
    private val path = Path()
    private val route = journey.trip.route
    // cumulative length along the route in metres, so a distance walked becomes a point
    private val cum = FloatArray(route.size).also { for (i in 1 until route.size) it[i] = it[i - 1] + route[i].dist(route[i - 1]) * MapScale.METRES_PER_PIXEL }
    private val routeMetres = cum.last().coerceAtLeast(1f)

    init { startSteps() }

    private fun startSteps() {
        steps?.release()
        steps = try {
            MediaPlayer().apply {
                context.assets.openFd("sfx/walk.mp3").use { setDataSource(it.fileDescriptor, it.startOffset, it.length) }
                isLooping = true; setVolume(0.6f, 0.6f)
                setOnPreparedListener { if (phase == Phase.WALKING) it.start() }
                prepareAsync()
            }
        } catch (e: Exception) { null }
    }

    private fun stopSteps() { try { steps?.pause() } catch (e: IllegalStateException) { } }
    override fun onAttachedToWindow() { super.onAttachedToWindow(); if (phase == Phase.WALKING) try { steps?.start() } catch (e: IllegalStateException) { } }
    override fun onDetachedFromWindow() { stopSteps(); super.onDetachedFromWindow() }
    private fun finish(then: () -> Unit) { steps?.release(); steps = null; then() }

    private fun pointAt(metres: Float): Pair<Float, Float> {
        val m = metres.coerceIn(0f, routeMetres)
        for (i in 1 until route.size) if (m <= cum[i]) {
            val t = if (cum[i] > cum[i - 1]) (m - cum[i - 1]) / (cum[i] - cum[i - 1]) else 0f
            return (route[i - 1].x + (route[i].x - route[i - 1].x) * t) to (route[i - 1].y + (route[i].y - route[i - 1].y) * t)
        }
        return route.last().x to route.last().y
    }

    override fun onTouchEvent(e: MotionEvent): Boolean {
        if (e.actionMasked != MotionEvent.ACTION_UP) return true
        when (phase) {
            Phase.ARRIVED -> finish { game.finishTrip(); onArrive() }
            Phase.FELL -> finish { game.collapse(); onFinish() }
            else -> {}
        }
        return true
    }

    override fun onDraw(canvas: Canvas) {
        val now = SystemClock.uptimeMillis()
        if (phase == Phase.WALKING) advance(now)
        canvas.drawColor(0xFF07060D.toInt())
        val u = min(width, height) / 22f
        drawMap(canvas, u)
        RainFx.draw(canvas, android.graphics.RectF(0f, 0f, width.toFloat(), height.toFloat()), game.outlook.rain, now)
        // the status line
        text.textAlign = Paint.Align.LEFT; text.textSize = u * 1.3f; text.color = Color.WHITE
        canvas.drawText(when (phase) { Phase.ARRIVED -> "AT THE DOOR"; Phase.FELL -> "YOU WENT DOWN"; else -> "ON THE ROAD" }, u, u * 2f, text)
        text.textSize = u * 0.8f; text.color = 0xFF93A1AD.toInt()
        canvas.drawText("House ${journey.trip.house.number}", u, u * 3.3f, text)
        val left = (journey.metresLeft - (if (phase == Phase.WALKING) walked - legFrom else 0f)).coerceAtLeast(0f)
        if (phase == Phase.WALKING || phase == Phase.MEETING) canvas.drawText("${left.toInt()} m to go", u, u * 4.4f, text)
        // a progress bar
        val bar = RectF(u, height - u * 2.2f, width - u, height - u * 1.4f)
        fill.color = 0xFF1C1A2C.toInt(); canvas.drawRect(bar, fill)
        fill.color = 0xFFFF9A3C.toInt(); canvas.drawRect(bar.left, bar.top, bar.left + bar.width() * (walked / journey.totalMetres.coerceAtLeast(1f)).coerceIn(0f, 1f), bar.bottom, fill)
        if (phase == Phase.ARRIVED || phase == Phase.FELL) {
            fill.color = 0xCC000000.toInt(); canvas.drawRect(0f, height * 0.38f, width.toFloat(), height * 0.62f, fill)
            text.textAlign = Paint.Align.CENTER; text.textSize = u * 1.2f; text.color = Color.WHITE
            canvas.drawText(if (phase == Phase.ARRIVED) "You made it to House ${journey.trip.house.number}." else "You collapse. Someone drags you back to the base.",
                width / 2f, height * 0.5f, text)
            text.textSize = u * 0.8f; text.color = 0xFF93A1AD.toInt()
            canvas.drawText(if (phase == Phase.ARRIVED) "Tap to go inside." else "Tap to continue.", width / 2f, height * 0.5f + u * 1.6f, text)
        }
        postInvalidateOnAnimation()
    }

    /** Walks the marker along the current leg; at its end stop for a fight or go on to the next one. */
    private fun advance(now: Long) {
        val leg = journey.current
        if (leg == null) { phase = Phase.ARRIVED; stopSteps(); return }
        val seconds = (leg.metres / WALK_MPS).coerceAtLeast(0.4f)
        val t = ((now - legStart) / 1000f / seconds).coerceIn(0f, 1f)
        walked = legFrom + leg.metres * t
        if (t < 1f) return
        if (leg.enemies.isEmpty()) { nextLeg(now); return }
        phase = Phase.MEETING; stopSteps()
        // swapping the screen from inside onDraw is asked for politely
        post {
            onFight(leg.enemies) { result ->
                when (result) {
                    BattleState.LOST -> phase = Phase.FELL
                    else -> { phase = Phase.WALKING; nextLeg(SystemClock.uptimeMillis()); if (phase == Phase.WALKING) try { steps?.start() } catch (e: IllegalStateException) { } }
                }
            }
        }
    }

    private fun nextLeg(now: Long) {
        legFrom += journey.current?.metres ?: 0f
        journey.next(); legStart = now
        if (journey.done) { walked = journey.totalMetres; phase = Phase.ARRIVED; stopSteps() }
        else halt()
    }

    /** Asked before each stretch after the first (by its index): whether something on the road has to be settled before it is walked. */
    var stops: (Int) -> Boolean = { false }
    /** Something does: the walk waits until [goOn], [turnBack] or [fall] is called. */
    var onStop: (Int) -> Unit = {}
    /** The trip was called off on the road. */
    var onTurnBack: () -> Unit = {}
    private fun halt() {
        val at = journey.index; if (!stops(at)) return
        phase = Phase.MEETING; stopSteps()
        post { onStop(at) }
    }
    /** What was in the way is settled: on with the walk, unless something else waits at the same place. */
    fun goOn() {
        legStart = SystemClock.uptimeMillis(); phase = Phase.WALKING
        halt(); invalidate()
        if (phase == Phase.WALKING) try { steps?.start() } catch (e: IllegalStateException) { }
    }
    /** Back the way they came: the trip is over, without the house. */
    fun turnBack() { finish { game.cancelTrip(); onTurnBack() } }
    /** Whoever leads went down in something met on the road. */
    fun fall() { phase = Phase.FELL; stopSteps(); invalidate() }

    private fun drawMap(c: Canvas, u: Float) {
        val bmp = map ?: return
        val s = min(width / AreaMap.WIDTH.toFloat(), height / AreaMap.HEIGHT.toFloat()) * 1.0f
        // keep the walker in view: zoom in on the route's neighbourhood, following the marker
        val zoom = 2.2f
        val (mx, my) = pointAt(walked * routeMetres / journey.totalMetres.coerceAtLeast(1f))
        val k = s * zoom
        val ox = width / 2f - mx * k; val oy = height / 2f - my * k
        c.save(); c.translate(ox, oy); c.scale(k, k)
        c.drawBitmap(bmp, 0f, 0f, null)
        fill.color = 0x99000000.toInt(); c.drawRect(0f, 0f, AreaMap.WIDTH.toFloat(), AreaMap.HEIGHT.toFloat(), fill)
        path.reset(); route.forEachIndexed { i, p -> if (i == 0) path.moveTo(p.x, p.y) else path.lineTo(p.x, p.y) }
        line.color = 0xFFFF9A3C.toInt(); line.strokeWidth = 6f / k; line.pathEffect = DashPathEffect(floatArrayOf(10f, 7f), 0f); c.drawPath(path, line); line.pathEffect = null
        fill.color = 0xFFFF9A3C.toInt(); val end = route.last(); c.drawCircle(end.x, end.y, 5f, fill)
        fill.color = Color.WHITE; c.drawCircle(mx, my, 6f, fill); fill.color = 0xFFFF9A3C.toInt(); c.drawCircle(mx, my, 3.5f, fill)
        c.restore()
    }

    private companion object { const val WALK_MPS = 45f }       // the walk is shown much faster than it is lived
}
