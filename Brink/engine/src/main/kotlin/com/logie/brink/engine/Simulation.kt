package com.logie.brink.engine

import java.util.Random
import kotlin.math.abs

enum class ActorState { IDLE, WALKING, TRANSIT, GONE }

/** A baked character: atlas id and the length of one walk cycle. */
class ActorModel(val id: String, val walkSeconds: Float)

/** An actor as one feed shows it. */
class Sighting(val actor: Actor, val view: View, val heading: Int)

class Actor(val id: Int, val model: ActorModel, var area: Area, var pos: Vec2) {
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
    internal var nextArea: Area? = null
    internal var nextExit: String? = null

    /** Present on the ground (as opposed to between areas or off the property). */
    val visible get() = state == ActorState.IDLE || state == ActorState.WALKING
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

    private fun pickModel() = models[rnd.nextInt(models.size)]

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
        val area = world.area(world.cameras[rnd.nextInt(world.cameras.size)].area)
        return Actor(nextId++, pickModel(), area, area.nav.randomPoint(rnd)).also {
            val t = rnd.nextFloat() * 6.2832f
            it.facing = Vec2(kotlin.math.cos(t), kotlin.math.sin(t)); it.timer = rnd.nextFloat() * 3f; actors.add(it)
        }
    }

    fun spawnAt(areaId: String, p: Vec2, autonomous: Boolean): Actor {
        val area = world.area(areaId)
        return Actor(nextId++, pickModel(), area, area.nav.snap(p)).also { it.autonomous = autonomous; actors.add(it) }
    }

    /** Actors [cam] can see, farthest from the lens first (painter's order). */
    fun visibleIn(cam: Camera): List<Sighting> {
        val out = ArrayList<Sighting>()
        for (a in actors) {
            if (!a.visible || a.area.id != cam.area) continue
            val v = cam.view(a.pos) ?: continue
            out.add(Sighting(a, v, cam.heading(a.pos, a.facing)))
        }
        out.sortBy { it.view.foot.y }
        return out
    }

    fun motionIn(cam: Camera) = actors.any { it.visible && it.area.id == cam.area && cam.view(it.pos) != null }

    fun walkTo(a: Actor, target: Vec2, exit: String? = null): Boolean {
        val p = a.area.nav.path(a.pos, target) ?: return false
        a.path = ArrayDeque(p); a.targetExit = exit; a.state = ActorState.WALKING
        return true
    }

    fun update(dt: Float) {
        for (a in actors) when (a.state) {
            ActorState.IDLE -> { a.timer -= dt; if (a.timer <= 0f && a.autonomous) chooseGoal(a) }
            ActorState.WALKING -> walk(a, dt)
            ActorState.TRANSIT -> {
                a.timer -= dt
                if (a.timer <= 0f) {
                    val area = a.nextArea!!
                    a.area = area; a.pos = area.nav.snap(area.exits.getValue(a.nextExit!!))
                    a.state = ActorState.IDLE; a.timer = 0.3f
                }
            }
            ActorState.GONE -> {
                a.timer -= dt
                if (a.timer <= 0f) {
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
        val body = bodyUnits(a.area, a.pos)
        if (rnd.nextFloat() < 0.25f) {
            val exits = a.area.exits.entries.toList()
            val e = exits[rnd.nextInt(exits.size)]
            if (a.pos.dist(e.value) > body * 0.5f && walkTo(a, e.value, e.key)) return
        }
        // Prefer a spot a few body lengths away over a march across the whole area.
        var best: Vec2? = null
        val reach = body * (2f + rnd.nextFloat() * 4f)
        repeat(8) {
            val p = a.area.nav.randomPoint(rnd)
            if (best == null || abs(p.dist(a.pos) - reach) < abs(best!!.dist(a.pos) - reach)) best = p
        }
        if (!walkTo(a, best!!)) a.timer = 0.5f
    }

    private fun walk(a: Actor, dt: Float) {
        var budget = speed / Camera.BODY_M * bodyUnits(a.area, a.pos) * dt
        a.phase = (a.phase + dt / a.model.walkSeconds) % 1f
        while (budget > 0f && a.path.isNotEmpty()) {
            val t = a.path.first(); val d = t - a.pos; val len = d.length()
            if (len > a.area.cell * 0.1f) a.facing = d * (1f / len)
            if (len <= budget) { a.pos = t; a.path.removeFirst(); budget -= len }
            else { a.pos = a.pos + d * (budget / len); budget = 0f }
        }
        if (a.path.isNotEmpty()) return
        val exit = a.targetExit; a.targetExit = null
        val link = exit?.let { world.linkFrom(a.area.id, it) }
        when {
            !a.autonomous || exit == null -> { a.state = ActorState.IDLE; a.timer = 0.5f + rnd.nextFloat() * 3.5f }
            link != null -> { a.state = ActorState.TRANSIT; a.timer = link.third; a.nextArea = world.area(link.first); a.nextExit = link.second }
            world.isSpawn(a.area.id, exit) -> { a.state = ActorState.GONE; a.timer = 4f + rnd.nextFloat() * 10f }
            else -> { a.state = ActorState.IDLE; a.timer = 1f + rnd.nextFloat() * 5f }
        }
    }
}
