package com.logie.brink.engine

import java.util.Random
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min

enum class ActorState { IDLE, WALKING, SEATED, TRANSIT, GONE }

/** A baked character: atlas id and the length of one walk cycle. */
class ActorModel(val id: String, val walkSeconds: Float)

/** An actor as one feed shows it. */
class Sighting(val actor: Actor, val view: View, val heading: Int)

class Actor(val id: Int, var model: ActorModel, var area: Area, var pos: Vec2) {
    var state = ActorState.IDLE
    var timer = 1f
    var path: ArrayDeque<Vec2> = ArrayDeque()
    /** Exit the current walk ends at, if any. */
    var targetExit: String? = null
    /** Direction faced, in area coordinates. Each feed turns it into its own sprite heading. */
    var facing = Vec2(0f, 1f)
    /** Walk-cycle phase 0..1. */
    var phase = 0f
    /** Autonomous actors pick their own goals; others only move when told. */
    var autonomous = true
    /** Seconds left before the actor heads for the edge of the property for good (when the simulation churns). */
    var lifespan = Float.MAX_VALUE
    /** How fast this one walks, as a share of the simulation's speed. */
    var pace = 1f
    var leaving = false
    /** The seat being walked to or occupied, and the baked pose that goes with it while seated. */
    var seat: Seat? = null
    val pose get() = if (state == ActorState.SEATED) seat?.pose else null
    internal var nextArea: Area? = null
    internal var nextExit: String? = null

    /** Present on the ground (as opposed to between areas or off the property). */
    val visible get() = state == ActorState.IDLE || state == ActorState.WALKING || state == ActorState.SEATED
}

/**
 * Moves actors around the property. Actors live in areas; every feed that looks at an
 * area shows the actors in it from its own angle. Exits joined by links carry an actor
 * from one area to another after a short unseen transit.
 */
class Simulation(
    val world: World,
    private val models: List<ActorModel> = listOf(ActorModel("default", 1f)),
    private val rnd: Random = Random(),
) {
    val actors = ArrayList<Actor>()
    private var nextId = 1

    /** Shambling speed in metres per second. */
    var speed = 0.6f

    /** People are individuals: when set, a new actor takes a model nobody present is using (while any is left). */
    var uniqueModels = false

    /** When set, only models it accepts are picked (while any does): the roster of the moment. */
    var modelFilter: ((ActorModel) -> Boolean)? = null

    /** When above zero, about this many actors are present: they arrive from the spawn exits, stay a while and
     *  leave for good, and newcomers are different people. Zero leaves the actors alone. */
    var target = 0
    /** Areas nothing wanders into or turns up in by itself (a fenced yard, while the fence holds). */
    var closed: Set<String> = emptySet()
        /** Shutting an area puts out whatever had wandered into it or was on its way in; anybody placed there by hand stays. */
        set(v) { field = v; actors.removeAll { it.autonomous && (it.area.id in v || (it.state == ActorState.TRANSIT && it.nextArea?.id in v)) } }
    private var arrival = 0f

    /** When above zero, actors keep about this many body heights apart where they stop: wanderers pick somewhere
     *  to go that nobody else is standing on or heading for, and [freePoint] finds room for newcomers. */
    var spacing = 0f

    private fun pickModel(): ActorModel {
        val pool = modelFilter?.let { f -> models.filter(f).ifEmpty { models } } ?: models
        val free = if (uniqueModels) pool.filter { m -> actors.none { it.model === m } } else emptyList()
        val from = free.ifEmpty { pool }
        return from[rnd.nextInt(from.size)]
    }

    /** Body height in area units at [p]: metres, or plate pixels for single-feed areas. */
    private fun bodyUnits(area: Area, p: Vec2): Float {
        if (area.metric) return Camera.BODY_M
        val cam = world.camerasOf(area.id).first()
        return cam.head(p).dist(p).coerceAtLeast(6f)
    }

    fun spawnProwler(): Actor {
        val s = world.spawns[rnd.nextInt(world.spawns.size)]
        val area = world.area(s.area)
        return Actor(nextId++, pickModel(), area, area.nav.snap(area.exits.getValue(s.exit))).also { it.timer = 0.2f; actors.add(it) }
    }

    /** Drops a wanderer on a random patch of ground in a random feed. */
    fun spawnAnywhere(): Actor {
        val open = world.cameras.filter { it.area !in closed }.ifEmpty { world.cameras }
        val area = world.area(open[rnd.nextInt(open.size)].area)
        return Actor(nextId++, pickModel(), area, area.nav.randomPoint(rnd)).also {
            val t = rnd.nextFloat() * 6.2832f
            it.facing = Vec2(kotlin.math.cos(t), kotlin.math.sin(t)); it.timer = rnd.nextFloat() * 3f; actors.add(it)
        }
    }

    /**
     * How near [p] the nearest actor in [area] other than [except] stands, or is heading; none at all when one of
     * them would stand in line with [p] from a camera on the area, so that one figure covers the other in its picture.
     */
    private fun room(area: Area, p: Vec2, except: Actor?): Float {
        var d = Float.MAX_VALUE
        val cams = world.camerasOf(area.id)
        for (o in actors) if (o !== except && o.visible && o.area === area) for (q in listOfNotNull(o.pos, o.path.lastOrNull())) {
            d = min(d, q.dist(p))
            if (cams.any { inLine(it, p, q) }) return 0f
        }
        return d
    }

    /** Whether people standing at [a] and [b] are drawn over each other by [cam]: their feet closer across the picture than [IN_LINE] of the nearer one's height. */
    private fun inLine(cam: Camera, a: Vec2, b: Vec2): Boolean {
        val va = cam.view(a, anywhere = true) ?: return false; val vb = cam.view(b, anywhere = true) ?: return false
        val tall = max(va.foot.dist(va.head), vb.foot.dist(vb.head))
        return abs(va.foot.x - vb.foot.x) < tall * IN_LINE
    }

    /** True when [p] in [area] is nearer somebody other than [except] than [spacing] allows (never while it is zero). */
    fun crowded(area: Area, p: Vec2, except: Actor? = null) = spacing > 0f && room(area, p, except) < spacing * bodyUnits(area, p)

    /** A walkable point of [area] [spacing] body heights clear of everybody there; the roomiest of a few tries when there is none. */
    fun freePoint(area: Area, except: Actor? = null): Vec2 {
        var best = area.nav.randomPoint(rnd); var most = room(area, best, except)
        val need = spacing * bodyUnits(area, best)
        repeat(FREE_TRIES) {
            if (most >= need) return best
            val p = area.nav.randomPoint(rnd); val r = room(area, p, except)
            if (r > most) { best = p; most = r }
        }
        return best
    }

    fun spawnAt(areaId: String, p: Vec2, autonomous: Boolean, model: ActorModel? = null): Actor {
        val area = world.area(areaId)
        return Actor(nextId++, model ?: pickModel(), area, area.nav.snap(p)).also { it.autonomous = autonomous; actors.add(it) }
    }

    /** True when [a] and [b] stand in the same area close enough to bump into each other. */
    fun touching(a: Actor, b: Actor): Boolean =
        a.visible && b.visible && a.area === b.area && a.pos.dist(b.pos) < bodyUnits(a.area, a.pos) * TOUCH

    /** Stops [a] where it stands. */
    fun halt(a: Actor) { if (a.state == ActorState.WALKING) { a.path.clear(); a.targetExit = null; a.state = ActorState.IDLE; a.timer = 1f } }

    /** Actors [cam] can see, farthest from the lens first (painter's order). */
    fun visibleIn(cam: Camera): List<Sighting> {
        val out = ArrayList<Sighting>()
        for (a in actors) {
            if (!a.visible || a.area.id != cam.area) continue
            val v = cam.view(a.pos, anywhere = a.state == ActorState.SEATED) ?: continue
            out.add(Sighting(a, v, cam.heading(a.pos, a.facing)))
        }
        out.sortBy { it.view.foot.y }
        return out
    }

    fun motionIn(cam: Camera) = actors.any { it.state != ActorState.SEATED && it.visible && it.area.id == cam.area && cam.view(it.pos) != null }

    fun walkTo(a: Actor, target: Vec2, exit: String? = null): Boolean {
        val p = a.area.nav.path(a.pos, target) ?: return false
        a.path = ArrayDeque(p); a.targetExit = exit; a.state = ActorState.WALKING
        return true
    }

    fun update(dt: Float) {
        if (target > 0) churn(dt)
        for (a in actors) when (a.state) {
            ActorState.IDLE -> { a.timer -= dt; if (a.timer <= 0f && a.autonomous) chooseGoal(a) }
            ActorState.WALKING -> walk(a, dt)
            ActorState.SEATED -> { a.timer -= dt; if (a.timer <= 0f) standUp(a) }
            ActorState.TRANSIT -> {
                a.timer -= dt
                if (a.timer <= 0f) {
                    val area = a.nextArea!!
                    a.area = area; a.pos = area.nav.snap(area.exits.getValue(a.nextExit!!))
                    a.state = ActorState.IDLE; a.timer = if (crowded(area, a.pos, a)) 0f else 0.3f   // somebody in the doorway: straight on in
                }
            }
            ActorState.GONE -> {
                a.timer -= dt
                if (a.timer <= 0f && !a.leaving) {
                    if (target > 0) a.model = pickModel()          // somebody else walks in
                    val s = world.spawns[rnd.nextInt(world.spawns.size)]
                    a.area = world.area(s.area); a.pos = a.area.nav.snap(a.area.exits.getValue(s.exit))
                    a.state = ActorState.IDLE; a.timer = 0.3f
                }
            }
        }
    }

    /**
     * Exploring: mostly drift to somewhere else nearby, in short legs so the route meanders;
     * now and then commit to an exit and move on.
     */
    private fun chooseGoal(a: Actor) {
        if (a.leaving && leave(a)) return
        val body = bodyUnits(a.area, a.pos)
        if (rnd.nextFloat() < 0.3f && goSit(a)) return
        if (rnd.nextFloat() < 0.25f) {
            val exits = a.area.exits.entries.filter { world.linkFrom(a.area.id, it.key)?.first !in closed }.ifEmpty { a.area.exits.entries.toList() }
            val e = exits[rnd.nextInt(exits.size)]
            if (a.pos.dist(e.value) > body * 0.5f && walkTo(a, e.value, e.key)) return
        }
        // Prefer a spot a few body lengths away over a march across the whole area.
        var best: Vec2? = null
        val reach = body * (2f + rnd.nextFloat() * 4f)
        repeat(8) {
            val p = a.area.nav.randomPoint(rnd)
            if (crowded(a.area, p, a)) return@repeat
            if (best == null || abs(p.dist(a.pos) - reach) < abs(best!!.dist(a.pos) - reach)) best = p
        }
        val to = best
        if (to == null || !walkTo(a, to)) a.timer = 0.5f
    }

    /** Arrivals and departures: keeps about [target] actors present, each for its lifespan. */
    private fun churn(dt: Float) {
        for (a in actors) if (!a.leaving) {
            a.lifespan -= dt
            if (a.lifespan <= 0f) { a.leaving = true; if (a.state == ActorState.IDLE) a.timer = 0f }
        }
        actors.removeAll { it.leaving && it.state == ActorState.GONE }
        val present = actors.count { !it.leaving }
        arrival -= dt
        if (arrival <= 0f) {
            arrival = 2f + rnd.nextFloat() * 5f
            if (present < target) spawnProwler().lifespan = 45f + rnd.nextFloat() * 120f
            else if (present > target + 1) actors.filter { !it.leaving }.minByOrNull { it.lifespan }?.lifespan = 0f
        }
    }

    /** Heads for a way off the property (or at least out of this area). False when there is nowhere to go. */
    private fun leave(a: Actor): Boolean {
        val off = world.spawns.filter { it.area == a.area.id }
        if (off.isNotEmpty()) { val s = off[rnd.nextInt(off.size)]; if (walkTo(a, a.area.exits.getValue(s.exit), s.exit)) return true }
        val linked = a.area.exits.entries.filter { world.linkFrom(a.area.id, it.key).let { l -> l != null && l.first !in closed } }
        if (linked.isNotEmpty()) { val e = linked[rnd.nextInt(linked.size)]; if (walkTo(a, e.value, e.key)) return true }
        return false
    }

    private fun taken(area: Area, seat: Seat) =
        actors.any { o -> o.seat != null && o.area === area && (o.seat!!.id == seat.id || o.seat!!.id in seat.excl || seat.id in o.seat!!.excl) }

    /** Heads for a free seat in this room, if there is one the actor can reach. */
    private fun goSit(a: Actor): Boolean {
        val free = a.area.seats.filter { !taken(a.area, it) }
        if (free.isEmpty()) return false
        val s = free[rnd.nextInt(free.size)]
        a.seat = s                       // claim it now so nobody else heads for it
        if (!walkTo(a, s.foot)) { a.seat = null; return false }
        return true
    }

    private fun standUp(a: Actor) {
        a.pos = a.area.nav.snap(a.seat!!.foot); a.seat = null
        a.state = ActorState.IDLE; a.timer = 0.5f + rnd.nextFloat() * 2f
    }

    private fun walk(a: Actor, dt: Float) {
        var budget = speed * a.pace / Camera.BODY_M * bodyUnits(a.area, a.pos) * dt
        a.phase = (a.phase + dt / a.model.walkSeconds) % 1f
        while (budget > 0f && a.path.isNotEmpty()) {
            val t = a.path.first(); val d = t - a.pos; val len = d.length()
            if (len > a.area.cell * 0.1f) a.facing = d * (1f / len)
            if (len <= budget) { a.pos = t; a.path.removeFirst(); budget -= len }
            else { a.pos = a.pos + d * (budget / len); budget = 0f }
        }
        if (a.path.isNotEmpty()) return
        val seat = a.seat
        if (seat != null) {              // arrived beside the furniture: sit down on it
            a.pos = seat.foot; a.facing = seat.facing
            a.state = ActorState.SEATED; a.timer = if (seat.pose == "lie") 25f + rnd.nextFloat() * 50f else 15f + rnd.nextFloat() * 45f
            return
        }
        val exit = a.targetExit; a.targetExit = null
        val link = exit?.let { world.linkFrom(a.area.id, it) }
        when {
            !a.autonomous || exit == null -> { a.state = ActorState.IDLE; a.timer = 0.5f + rnd.nextFloat() * 3.5f }
            link != null -> { a.state = ActorState.TRANSIT; a.timer = link.third; a.nextArea = world.area(link.first); a.nextExit = link.second }
            world.isSpawn(a.area.id, exit) -> { a.state = ActorState.GONE; a.timer = 4f + rnd.nextFloat() * 10f }
            else -> { a.state = ActorState.IDLE; a.timer = 1f + rnd.nextFloat() * 5f }
        }
    }
    companion object {
        /** Bumping distance, in body heights. */
        const val TOUCH = 0.4f
        /** Tries [freePoint] makes before it settles for the roomiest point it found. */
        const val FREE_TRIES = 24
        /** Two figures whose feet are closer than this share of a body height across a picture cover each other there. */
        const val IN_LINE = 0.3f
    }
}
