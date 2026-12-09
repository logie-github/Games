package com.logie.brink

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Typeface
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import com.logie.brink.engine.Actor
import com.logie.brink.engine.Band
import com.logie.brink.engine.Game
import com.logie.brink.engine.Hour
import com.logie.brink.engine.Upgrade
import com.logie.brink.engine.Vec2
import com.logie.brink.engine.World
import kotlin.math.min

/**
 * A raid at the base's door, played out in pictures. It decides nothing: `Raids` has settled what happens (or the
 * fight will) and this only shows it, a few seconds a picture, with a line along the bottom. A tap anywhere skips to
 * the end, and [onDone] is called once either way.
 *
 * - [Act.ARRIVE]: before the choice, the raiders on a front camera, coming up the drive (one figure for each adult).
 * - [Act.FIGHT]: they come in at the front door into the living room, where the party stands; the fight follows.
 * - [Act.HIDE]: the party goes to the room furthest from the front door; the raiders come in and go through the rooms
 *   on the way to it. Not [found], they turn back and leave the way they came; found, they walk in on the party.
 * - [Act.SURRENDER], [Act.PAY]: they come in, go to the kitchen (the food stores) and leave with sacks.
 *
 * [carried] says whether they took anything (no sacks when they did not). The figures are the raiders' own people in
 * their own looks, and the party in theirs, walked over the base's room pictures by a [FeedView] of its own.
 */
class RaidScene(context: Context, private val game: Game, private val band: Band, private val act: Act,
                private val found: Boolean = false, private val carried: Boolean = true, private val onDone: () -> Unit) : FrameLayout(context) {
    enum class Act { ARRIVE, FIGHT, HIDE, SURRENDER, PAY }

    /** One picture of the scene: the camera or room shown, the line under it, how long it is held, and what happens in it. */
    private class Beat(val room: String, val caption: String, val ms: Long, val play: () -> Unit)

    private val outside = act == Act.ARRIVE
    private val feed = FeedView(context, if (outside) "feeds" else "rooms", background = true) { }
    private val world: World = feed.layout
    private val rnd = java.util.Random(band.id * 7919L + game.camp.day)
    private val beats = ArrayList<Beat>()
    private var at = -1
    private var caption = ""
    private var label = ""
    private var over = false
    private val step = Runnable { next() }
    private val wait = Runnable { begin() }
    private val pending = ArrayList<Runnable>()
    private val words = object : View(context) { override fun onDraw(canvas: Canvas) { drawWords(canvas) } }
    private val text = Paint(Paint.ANTI_ALIAS_FLAG).apply { typeface = Ui.type }
    private val shade = Paint()

    // ---- who is in it
    private val raiders: List<com.logie.brink.engine.Survivor> = band.adults.ifEmpty { band.members }.take(MOST)
    private val party: List<String> get() = game.party.filter { it.health > 0 }.map { it.growth.id }.take(4)

    init {
        addView(feed, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
        addView(words, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
        feed.maimed = { m -> game.party.firstOrNull { it.growth.id == m }?.lost ?: emptySet() }
        if (outside) { feed.outlook = game.outlook; feed.optics = game.camp.level(Upgrade.OPTICS) > 0; feed.yardShut = !game.camp.breached }
        feed.setTime(when (game.camp.hour) {
            Hour.MORNING -> TimeOfDay.MORNING; Hour.AFTERNOON -> TimeOfDay.DAY; Hour.NIGHT -> TimeOfDay.EVENING
            else -> if (outside) TimeOfDay.NIGHT else TimeOfDay.NIGHTLIGHT })
        plan()
        // the first picture is up under the fade-in, with nobody in it yet
        beats.firstOrNull()?.let { feed.select(it.room); feed.clearCast() }
    }

    // ---- the rooms
    private fun has(room: String) = world.areas.any { it.id == room }
    private fun exit(room: String, name: String?): Vec2 = name?.let { world.area(room).exits[it] } ?: world.area(room).nav.randomPoint(rnd)
    /** The exit of [from] that leads into [to]. */
    private fun door(from: String, to: String): String? = world.links.firstNotNullOfOrNull { l ->
        if (l.areaA == from && l.areaB == to) l.exitA else if (l.areaB == from && l.areaA == to) l.exitB else null }
    /** The rooms walked through from the front room to [to], both ends included. */
    private fun route(to: String): List<String> {
        val h = world.hops(FRONT); val out = arrayListOf(to); var x = to
        while (x != FRONT) { val d = h[x] ?: break; val y = h.keys.firstOrNull { h[it] == d - 1 && door(x, it) != null } ?: break; out.add(0, y); x = y }
        return if (out.first() == FRONT) out else listOf(FRONT)
    }
    /** The room furthest from the front door; of rooms as far, the one with the most floor. */
    private fun furthest(): String {
        val h = world.hops(FRONT).filterKeys { has(it) && world.cameras.any { c -> c.id == it } }
        val most = h.values.maxOrNull() ?: 0
        return h.filterValues { it == most }.keys.maxByOrNull { world.area(it).cols * world.area(it).rows } ?: FRONT
    }
    private fun named(room: String) = world.cameras.firstOrNull { it.id == room }?.name ?: room
    /** [n] spots on the floor of [room], apart from one another: the furthest from [from], or the nearest to [d] metres from it. */
    private fun spots(room: String, n: Int, from: Vec2, d: Float? = null): List<Vec2> {
        val nav = world.area(room).nav
        val pool = List(48) { nav.randomPoint(rnd) }.sortedBy { if (d == null) -it.dist(from) else kotlin.math.abs(it.dist(from) - d) }
        val out = ArrayList<Vec2>()
        for (p in pool) if (out.size < n && out.all { it.dist(p) > 0.5f }) out.add(p)
        while (out.size < n) out.add(pool[out.size % pool.size])
        return out
    }
    /** Somewhere along the way from [a] to [b], [t] of it. */
    private fun along(a: Vec2, b: Vec2, t: Float) = a + (b - a) * t
    private fun middle(ps: List<Vec2>) = if (ps.isEmpty()) Vec2(0f, 0f) else Vec2(ps.map { it.x }.average().toFloat(), ps.map { it.y }.average().toFloat())

    /** The raiders come in at exit [entry] of [room], a little apart, facing [toward]. */
    private fun enter(room: String, entry: String?, toward: Vec2, sacks: Boolean = false): List<Actor> {
        val at = exit(room, entry)
        return raiders.mapIndexedNotNull { i, s ->
            val off = Vec2(((i % 3) - 1) * 0.35f, (i / 3) * 0.35f)
            feed.cast(room, at + off, s.modelId, party = false, lookSeed = s.lookSeed, toward = toward)?.also { if (sacks) feed.castSack(it) }
        }
    }
    /** The party standing at [where] in [room], facing [toward]. */
    private fun stand(room: String, where: List<Vec2>, toward: Vec2): List<Actor> =
        party.mapIndexedNotNull { i, id -> feed.cast(room, where[i % where.size], id, party = true, toward = toward) }
    /** Each of [who] walks to its own spot near [to] (or to [to] itself); [pace] times the usual speed. */
    private fun go(who: List<Actor>, to: List<Vec2>, pace: Float) = who.forEachIndexed { i, a -> feed.castWalk(a, to[i % to.size], pace) }
    private fun later(ms: Long, f: () -> Unit) { val r = Runnable { f() }; pending.add(r); postDelayed(r, ms) }

    // ---- the scenes
    private fun plan() {
        when (act) {
            Act.ARRIVE -> arrive()
            Act.FIGHT -> fight()
            Act.HIDE -> hide()
            Act.SURRENDER, Act.PAY -> take()
        }
    }

    /** On the first front camera that works: up the drive from the street toward the walk to the door. */
    private fun arrive() {
        val cam = listOf(4, 5, 3).firstOrNull { it !in game.cams.broken } ?: 4
        val id = "cam%02d".format(cam)
        val front = world.area("front")
        val from = front.exits["apron"] ?: return; val to = front.exits["walk"] ?: front.exits["door"] ?: return
        val d = (to - from).let { it * (1f / it.length().coerceAtLeast(1e-3f)) }; val side = Vec2(-d.y, d.x)
        val n = raiders.size
        val line = if (n == 1) "Somebody is coming up the drive." else "${count(n)} of them, coming up the drive."
        label = "CAM %02d  %s".format(cam, world.cameras.firstOrNull { it.id == id }?.name ?: "")
        beats += Beat(id, line, 4600) {
            raiders.forEachIndexed { i, s ->
                val lane = (if (i % 2 == 0) 1f else -1f) * 0.45f * ((i + 1) / 2)
                val start = from + d * (1.5f - 1.1f * i) + side * lane
                feed.cast("front", start, s.modelId, party = false, lookSeed = s.lookSeed, toward = to)?.let { a ->
                    feed.castWalk(a, to - d * (0.8f * i) + side * lane, 2.4f) }
            }
        }
    }

    /** Through the front door into the living room, where the party stands ready. */
    private fun fight() {
        val hall = exit(FRONT, DOOR); val ready = spots(FRONT, party.size.coerceAtLeast(1), hall, 3.2f)
        beats += Beat(FRONT, "They are through the door.", 3200) {
            val us = stand(FRONT, ready, hall)
            val them = enter(FRONT, DOOR, middle(ready))
            go(them, spots(FRONT, them.size.coerceAtLeast(1), along(hall, middle(ready), 0.45f), 0.6f), 1.5f)
            later(1100) { us.forEachIndexed { i, a -> feed.castWalk(a, along(ready[i % ready.size], hall, 0.2f), 1.2f) } }
        }
    }

    /** To the room furthest from the door; they go through the rooms on the way, and turn back or walk in. */
    private fun hide() {
        val far = furthest(); val way = route(far)
        if (way.size < 2) { take(); return }
        val entry = door(far, way[way.size - 2]); val inside = exit(far, entry)
        val hidden = spots(far, party.size.coerceAtLeast(1), inside)
        beats += Beat(far, "Everybody into the ${named(far).lowercase()}. Not a sound.", 2600) {
            val us = party.mapIndexedNotNull { i, id -> feed.cast(far, inside + Vec2(((i % 3) - 1) * 0.3f, 0f), id, party = true) }
            go(us, hidden, 1.6f)
        }
        val hall = exit(FRONT, DOOR)
        beats += Beat(FRONT, "They come in through the front door, slowly, listening.", 2800) {
            val next = exit(FRONT, door(FRONT, way[1]))
            val them = enter(FRONT, DOOR, next)
            go(them, spots(FRONT, them.size.coerceAtLeast(1), hall, 2.2f), 1.3f)
            later(1300) { go(them, listOf(next), 1.4f) }
        }
        for (k in 1 until way.size - 1) {
            val room = way[k]; val back = door(room, way[k - 1]); val on = door(room, way[k + 1])
            beats += Beat(room, "They go through the house a room at a time.", 2600) {
                val them = enter(room, back, exit(room, on))
                go(them, spots(room, them.size.coerceAtLeast(1), exit(room, back), 1.6f), 1.3f)
                later(1300) { go(them, listOf(exit(room, if (found) on else back)), 1.4f) }
            }
        }
        if (found) {
            beats += Beat(far, "They found you.", 3000) {
                val us = stand(far, hidden, inside)
                val them = enter(far, entry, middle(hidden))
                go(them, hidden.map { along(it, inside, 0.35f) }, 1.5f)
                later(700) { us.forEach { a -> them.firstOrNull()?.let { feed.castFace(a, it.pos) } } }
            }
        } else {
            beats += Beat(far, "Footsteps on the other side of the door. Then nothing.", 2200) { stand(far, hidden, inside) }
            beats += Beat(FRONT, if (carried) "They leave the way they came, with what they found." else "They leave the way they came, with nothing.", 2800) {
                go(enter(FRONT, door(FRONT, way[1]), hall, sacks = carried), listOf(hall), 1.4f)
            }
        }
    }

    /** The door opened to them: in, to the stores, and out with sacks, past the party standing aside. */
    private fun take() {
        val store = STORES.firstOrNull { has(it) && door(FRONT, it) != null } ?: return
        val hall = exit(FRONT, DOOR); val toStore = exit(FRONT, door(FRONT, store))
        val aside = spots(FRONT, party.size.coerceAtLeast(1), along(hall, toStore, 0.5f))
        beats += Beat(FRONT, if (act == Act.PAY) "The door opens far enough to let them in." else "You open the door to them.", 3000) {
            stand(FRONT, aside, hall)
            val them = enter(FRONT, DOOR, toStore)
            go(them, spots(FRONT, them.size.coerceAtLeast(1), hall, 1.8f), 1.3f)
            later(1300) { go(them, listOf(toStore), 1.4f) }
        }
        beats += Beat(store, "They go straight to the stores.", 2600) {
            val entry = door(store, FRONT); val back = exit(store, entry)
            val them = enter(store, entry, middle(spots(store, 1, back)))
            go(them, spots(store, them.size.coerceAtLeast(1), back), 1.3f)
            later(1500) { if (carried) them.forEach { feed.castSack(it) }; go(them, listOf(back), 1.3f) }
        }
        beats += Beat(FRONT, if (carried) "They go, carrying it off in sacks." else "They go with nothing.", 3000) {
            stand(FRONT, aside, toStore)
            go(enter(FRONT, door(FRONT, store), hall, sacks = carried), listOf(hall), 1.4f)
        }
    }

    // ---- running it
    override fun onAttachedToWindow() {
        super.onAttachedToWindow()
        if (over) return
        removeCallbacks(step); removeCallbacks(wait)
        if (at < 0) begin() else postDelayed(step, 800L)
    }
    override fun onDetachedFromWindow() { removeCallbacks(step); removeCallbacks(wait); super.onDetachedFromWindow() }

    /** Starts once no card is up over it. */
    private fun begin() { if (over) return; if (Tutorial.up) postDelayed(wait, 300L) else if (at < 0) next() }

    private fun next() {
        if (over) return
        pending.forEach { removeCallbacks(it) }; pending.clear()
        at++
        val b = beats.getOrNull(at) ?: run { finish(); return }
        feed.select(b.room); feed.clearCast(); b.play()
        caption = b.caption; words.invalidate()
        postDelayed(step, b.ms)
    }

    private fun finish() {
        if (over) return
        over = true; removeCallbacks(step); removeCallbacks(wait); pending.forEach { removeCallbacks(it) }; pending.clear()
        onDone()
    }

    override fun onInterceptTouchEvent(e: MotionEvent): Boolean = true
    override fun onTouchEvent(e: MotionEvent): Boolean { if (e.actionMasked == MotionEvent.ACTION_UP) finish(); return true }

    private fun drawWords(c: Canvas) {
        val w = c.width.toFloat(); val h = c.height.toFloat(); val u = min(w, h) / 22f
        if (label.isNotEmpty()) {
            text.typeface = Typeface.MONOSPACE; text.textAlign = Paint.Align.LEFT; text.textSize = u * 0.9f; text.color = 0xFFE8E6F0.toInt()
            text.setShadowLayer(u * 0.12f, 0f, 0f, Color.BLACK); c.drawText(label, u, u * 1.6f, text); text.clearShadowLayer()
        }
        if (caption.isEmpty()) return
        shade.color = 0xB0000000.toInt(); c.drawRect(0f, h - u * 3.6f, w, h, shade)
        text.typeface = Ui.type; text.textAlign = Paint.Align.CENTER; text.textSize = u * 1.15f; text.color = Color.WHITE
        c.drawText(caption, w / 2f, h - u * 1.9f, text)
        text.textSize = u * 0.65f; text.color = 0xFF93A1AD.toInt(); c.drawText("TAP TO SKIP", w / 2f, h - u * 0.8f, text)
    }

    private companion object {
        /** The living room, which the front door opens into, and its way out to the door. */
        const val FRONT = "living"
        const val DOOR = "hall"
        /** Where the stash is kept, in the order looked for. */
        val STORES = listOf("kitchen", "laundry")
        /** Most raiders drawn. */
        const val MOST = 6
        fun count(n: Int) = listOf("Two", "Three", "Four", "Five", "Six").getOrNull(n - 2) ?: n.toString()
    }
}
