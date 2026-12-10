package com.logie.brink

import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Rect
import android.graphics.RectF
import android.os.SystemClock
import android.view.View
import android.view.ViewGroup
import com.logie.brink.engine.Dead
import com.logie.brink.engine.Game
import com.logie.brink.engine.Cameras
import com.logie.brink.engine.Hour
import com.logie.brink.engine.Journey
import com.logie.brink.engine.MapHouse
import com.logie.brink.engine.MapScale
import com.logie.brink.engine.Meeting
import com.logie.brink.engine.RoomState
import com.logie.brink.engine.Stop
import kotlin.math.min

/**
 * The road at a meeting, in a picture: put up behind the choice when the walk to [house] stops for something
 * ([show]), a street view from `StreetViews` with whoever leads (and whoever goes along) standing small in the
 * foreground, their backs to us, under the same season's tint, rain, snow and fog as the cameras.
 *
 * The street is turned over or bloodied when the meeting looks dangerous from where the party stands (a checkpoint,
 * a call for help, or the dead thick on the street), and clean otherwise; which street it is follows from the house
 * and the stop, so the same meeting always shows the same place. It does not let on what the meeting really is.
 *
 * Figures stand on the plate's ground: the eye line is at [EYE] of its height, and a point on the ground [Z] metres
 * ahead and [X] metres to the side is at `x = W/2 + F·X/Z`, `y = eye + F·CAM_H/Z` in plate pixels (F = 0.85·W);
 * a body is [BODY] metres tall.
 *
 * When the stop is within [Cameras.RANGE] of a house the picture stands for that house (`StreetFacts`): its lit
 * windows at midnight, its door, its paths and the prints at its door are the engine's truth about it. The party's
 * own fresh prints lead up to where they stand when snow lies.
 *
 * It takes itself down once the meeting is settled and nothing is put up over it any more, or the trip is over.
 */
class RoadScene(context: Context, private val game: Game, private val house: MapHouse) : View(context) {
    private var stop: Stop? = null
    private var where = 0
    private var look = RoomState.TIDY
    private var facts: StreetFacts? = null
    private var shownAt = 0L
    private val people by lazy { ZombieSprites(context.assets, "humans", "humans.json") }
    private val fill = Paint(Paint.ANTI_ALIAS_FLAG)
    private val figure = Paint().apply { isFilterBitmap = false }
    private val shadow = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0x66000000 }
    private val rect = RectF()
    private val src = Rect()
    private val dst = RectF()

    init { visibility = GONE }

    /** Puts the road up behind the choice about [s]. */
    fun show(s: Stop) {
        if (s !== stop || visibility != VISIBLE) shownAt = SystemClock.uptimeMillis()
        stop = s
        where = place(s); look = state(s)
        val own = listOf(LEAD_X to LEAD_Z) + if (game.companion?.let { it.health > 0 } == true) listOf(ALONG_X to ALONG_Z) else emptyList()
        facts = StreetFacts.of(game, near(s), game.outlook.raiders, own)
        visibility = VISIBLE
        invalidate()
    }

    /** Dangerous-looking meetings get a turned-over street, the worst a bloodied one. */
    private fun state(s: Stop): RoomState {
        val o = game.outlook
        val swarm = o.herd || o.dead == Dead.SWARM
        val many = o.dead.ordinal >= Dead.MANY.ordinal
        return when (s.meeting) {
            Meeting.CHECKPOINT -> if (s.faction?.let { game.factions.hostile(it) } == true || swarm) RoomState.BLOODY else RoomState.RANSACKED
            Meeting.CALL -> if (swarm) RoomState.BLOODY else RoomState.RANSACKED
            Meeting.FIGURE -> if (swarm) RoomState.BLOODY else if (many) RoomState.RANSACKED else RoomState.TIDY
            Meeting.CAR -> if (many) RoomState.RANSACKED else RoomState.TIDY
        }
    }

    /** The house the stop is by: the one whose door is nearest the point of the route the stop is at, if it is
     *  within [Cameras.RANGE]; null out in the open. The stretches are counted as `Roads.begin` counts them. */
    private fun near(s: Stop): MapHouse? {
        val trip = game.trip ?: return null; val r = trip.route
        if (r.size < 2) return null
        val legs = Math.max(1, Math.round(trip.metres / Journey.LEG_METRES)) + 1
        var left = s.at.toFloat() / legs * trip.metres / MapScale.METRES_PER_PIXEL
        var p = r.last()
        for (i in 0 until r.size - 1) {
            val d = r[i].dist(r[i + 1])
            if (left <= d) { p = r[i] + (r[i + 1] - r[i]) * (if (d > 0f) left / d else 0f); break }
            left -= d
        }
        val hood = game.neighborhood
        val h = hood.houses.filter { !it.base }.minByOrNull { kotlin.math.hypot(it.cx - p.x, it.cy - p.y) } ?: return null
        return h.takeIf { hood.doorStep(it).dist(p) * MapScale.METRES_PER_PIXEL <= Cameras.RANGE }
    }

    /** Which street: from the house and the stop alone. */
    private fun place(s: Stop) = house.id * 31 + s.at * 7 + s.meeting.ordinal * 3

    private fun tod() = when (game.camp.hour) {
        Hour.MORNING -> TimeOfDay.MORNING; Hour.AFTERNOON -> TimeOfDay.DAY; Hour.NIGHT -> TimeOfDay.EVENING; else -> TimeOfDay.NIGHT }

    /** Settled, with nothing over it any more (or the trip over): down it comes. */
    private fun spent(): Boolean {
        val s = stop ?: return true
        if (!s.done) return false
        val p = parent as? ViewGroup ?: return true
        return p.indexOfChild(this) == p.childCount - 1 || game.trip == null
    }

    override fun onDraw(canvas: Canvas) {
        if (spent()) { stop = null; post { if (stop == null) visibility = GONE }; return }
        val now = SystemClock.uptimeMillis()
        val w = width.toFloat(); val h = height.toFloat()
        val fade = ((now - shownAt) / FADE_MS).coerceIn(0f, 1f)
        val layer = canvas.saveLayerAlpha(0f, 0f, w, h, (fade * 255).toInt())
        canvas.drawColor(0xFF07060D.toInt())
        // the plate, whole, as large as fits
        val s = min(w / PLATE_W, h / PLATE_H)
        rect.set((w - PLATE_W * s) / 2f, (h - PLATE_H * s) / 2f, (w + PLATE_W * s) / 2f, (h + PLATE_H * s) / 2f)
        val o = game.outlook
        StreetPicture.draw(canvas, rect, context.assets, where, look, tod(), o, facts)
        canvas.save(); canvas.clipRect(rect)
        // whoever goes along a step behind and to the right, then whoever leads: the farther first
        figure.colorFilter = tod().filter
        game.companion?.takeIf { it.health > 0 }?.let { stand(canvas, it.growth.id, ALONG_X, ALONG_Z, s) }
        stand(canvas, game.player.growth.id, LEAD_X, LEAD_Z, s)
        RainFx.draw(canvas, rect, o.rain, now)
        if (o.cold) { fill.color = 0x30C8E0FF; canvas.drawRect(rect, fill) }
        if (o.fog) { fill.color = 0xA0B8BCC4.toInt(); canvas.drawRect(rect, fill) }
        StreetPicture.halos(canvas, tod(), o, { x, y -> floatArrayOf(rect.left + x * s, rect.top + y * s) }, s)
        canvas.restore()
        canvas.restoreToCount(layer)
        postInvalidateOnAnimation()
    }

    /**
     * Where the party stands on screen, as this view is laid out: into [out], false when nobody is shown. A sheet put
     * up over the road ([PromptView]) keeps clear of it, so the choice does not hide who is making it.
     */
    fun figures(out: RectF): Boolean {
        if (visibility != VISIBLE || width == 0 || stop == null) return false
        val w = width.toFloat(); val h = height.toFloat(); val s = min(w / PLATE_W, h / PLATE_H)
        val left = (w - PLATE_W * s) / 2f; val top = (h - PLATE_H * s) / 2f
        out.setEmpty()
        val at = listOf(LEAD_X to LEAD_Z) + if (game.companion?.let { it.health > 0 } == true) listOf(ALONG_X to ALONG_Z) else emptyList()
        for ((x, z) in at) {
            val f = FOCAL * PLATE_W; val tall = f * BODY / z * s
            val fx = left + (PLATE_W / 2f + f * x / z) * s; val fy = top + (PLATE_H * EYE + f * CAM_H / z) * s
            out.union(fx - tall * 0.2f, fy - tall * 1.05f, fx + tall * 0.2f, fy + tall * 0.04f)
        }
        return !out.isEmpty
    }

    /** Somebody of the humans set ([model]) standing [x] metres to the side and [z] ahead of the lens, facing away. */
    private fun stand(c: Canvas, model: String, x: Float, z: Float, s: Float) {
        if (people.models.none { it.id == model }) return
        val f = FOCAL * PLATE_W
        val fx = rect.left + (PLATE_W / 2f + f * x / z) * s
        val fy = rect.top + (PLATE_H * EYE + f * CAM_H / z) * s
        val tall = f * BODY / z * s                          // the body's height on screen
        val k = tall / people.bodyPx(PITCH)
        c.drawOval(fx - tall * 0.16f, fy - tall * 0.035f, fx + tall * 0.16f, fy + tall * 0.035f, shadow)
        people.frame(AWAY, false, 0f, src)
        dst.set(fx - people.anchorX * k, fy - people.anchorY * k, fx + (people.frameW - people.anchorX) * k, fy + (people.frameH - people.anchorY) * k)
        c.drawBitmap(people.atlas(model, PITCH), src, dst, figure)
    }

    private companion object {
        /** The street plates' size, the eye line as a share of their height, the focal length as a share of their
         *  width, and the lens height in metres: the ground rule the street views were drawn to. */
        const val PLATE_W = 1448f
        const val PLATE_H = 1086f
        const val EYE = 0.457f
        const val FOCAL = 0.85f
        const val CAM_H = 2.0f
        const val BODY = 1.75f
        /** Where whoever leads stands, and whoever goes along: metres to the side and ahead. */
        const val LEAD_X = -2.4f
        const val LEAD_Z = 7f
        const val ALONG_X = -1.4f
        const val ALONG_Z = 7.8f
        /** The baked pitch nearest to looking at somebody 7 m off from 2 m up, and the heading row that walks away. */
        const val PITCH = "low"
        const val AWAY = 4
        const val FADE_MS = 300f
    }
}
