package com.logie.brink.engine

import java.util.Random

enum class ActorState { IDLE, WALKING, TRANSIT, GONE }

/** A baked character: atlas id and the length of one walk cycle. */
class ActorModel(val id: String, val walkSeconds: Float)

class Actor(val id: Int, val model: ActorModel, var cam: Camera, var pos: Vec2) {
    var state = ActorState.IDLE
    var timer = 1f
    var path: ArrayDeque<Vec2> = ArrayDeque()
    /** Exit the current walk ends at, if any. */
    var targetExit: String? = null
    /** Sprite heading 0..7, see [Camera.heading]. */
    var heading = 0
    /** Walk-cycle phase 0..1. */
    var phase = 0f
    /** Autonomous actors pick their own goals; others only move when told. */
    var autonomous = true
    internal var nextCam: Camera? = null
    internal var nextExit: String? = null

    /** Drawn only while actually standing in a camera's space. */
    val visible get() = state == ActorState.IDLE || state == ActorState.WALKING
}

/**
 * Moves actors around the property. Each camera is its own 2D space; exits joined by
 * links carry an actor from one feed to the next after a short unseen transit.
 */
class Simulation(
    val world: World,
    private val models: List<ActorModel> = listOf(ActorModel("default", 1f)),
    private val rnd: Random = Random(),
) {
    val actors = ArrayList<Actor>()
    private var nextId = 1

    /** Shambling speed in body heights per second (about 0.6 m/s). */
    var speed = 0.34f

    private fun pickModel() = models[rnd.nextInt(models.size)]

    fun spawnProwler(): Actor {
        val s = world.spawns[rnd.nextInt(world.spawns.size)]
        val cam = world.camera(s.cam)
        return Actor(nextId++, pickModel(), cam, cam.nav.snap(cam.exits.getValue(s.exit))).also { it.timer = 0.2f; actors.add(it) }
    }

    /** Drops a wanderer on a random patch of ground in a random feed. */
    fun spawnAnywhere(): Actor {
        val cam = world.cameras[rnd.nextInt(world.cameras.size)]
        return Actor(nextId++, pickModel(), cam, cam.nav.randomPoint(rnd)).also {
            it.heading = rnd.nextInt(8); it.timer = rnd.nextFloat() * 3f; actors.add(it)
        }
    }

    fun spawnAt(camId: String, p: Vec2, autonomous: Boolean): Actor {
        val cam = world.camera(camId)
        return Actor(nextId++, pickModel(), cam, cam.nav.snap(p)).also { it.autonomous = autonomous; actors.add(it) }
    }

    /** Actors standing in [camId], farthest from the lens first (painter's order). */
    fun visibleIn(camId: String) = actors.filter { it.visible && it.cam.id == camId }.sortedBy { it.pos.y }

    fun motionIn(camId: String) = actors.any { it.visible && it.cam.id == camId }

    fun walkTo(a: Actor, target: Vec2, exit: String? = null): Boolean {
        val p = a.cam.nav.path(a.pos, target) ?: return false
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
                    val cam = a.nextCam!!
                    a.cam = cam; a.pos = cam.nav.snap(cam.exits.getValue(a.nextExit!!))
                    a.state = ActorState.IDLE; a.timer = 0.3f
                }
            }
            ActorState.GONE -> {
                a.timer -= dt
                if (a.timer <= 0f) {
                    val s = world.spawns[rnd.nextInt(world.spawns.size)]
                    a.cam = world.camera(s.cam); a.pos = a.cam.nav.snap(a.cam.exits.getValue(s.exit))
                    a.state = ActorState.IDLE; a.timer = 0.3f
                }
            }
        }
    }

    /**
     * Exploring: mostly drift to somewhere else in view, in short legs so the route meanders;
     * now and then commit to an exit and move on to the next feed.
     */
    private fun chooseGoal(a: Actor) {
        if (rnd.nextFloat() < 0.25f) {
            val exits = a.cam.exits.entries.toList()
            val e = exits[rnd.nextInt(exits.size)]
            if (a.pos.dist(e.value) > 30f && walkTo(a, e.value, e.key)) return
        }
        // Prefer a nearby spot (a few body lengths away) over a march across the whole frame.
        var best: Vec2? = null
        val reach = a.cam.heightPx(a.pos).coerceAtLeast(20f) * (2f + rnd.nextFloat() * 4f)
        repeat(8) {
            val p = a.cam.nav.randomPoint(rnd)
            if (best == null || kotlin.math.abs(p.dist(a.pos) - reach) < kotlin.math.abs(best!!.dist(a.pos) - reach)) best = p
        }
        if (!walkTo(a, best!!)) a.timer = 0.5f
    }

    private fun walk(a: Actor, dt: Float) {
        var budget = speed * a.cam.heightPx(a.pos).coerceAtLeast(6f) * dt
        a.phase = (a.phase + dt / a.model.walkSeconds) % 1f
        while (budget > 0f && a.path.isNotEmpty()) {
            val t = a.path.first(); val d = t - a.pos; val len = d.length()
            if (len > 0.5f) a.heading = a.cam.heading(d)
            if (len <= budget) { a.pos = t; a.path.removeFirst(); budget -= len }
            else { a.pos = a.pos + d * (budget / len); budget = 0f }
        }
        if (a.path.isNotEmpty()) return
        val exit = a.targetExit; a.targetExit = null
        val link = exit?.let { world.linkFrom(a.cam.id, it) }
        when {
            !a.autonomous || exit == null -> { a.state = ActorState.IDLE; a.timer = 0.5f + rnd.nextFloat() * 3.5f }
            link != null -> { a.state = ActorState.TRANSIT; a.timer = link.third; a.nextCam = world.camera(link.first); a.nextExit = link.second }
            world.isSpawn(a.cam.id, exit) -> { a.state = ActorState.GONE; a.timer = 4f + rnd.nextFloat() * 10f }
            else -> { a.state = ActorState.IDLE; a.timer = 1f + rnd.nextFloat() * 5f }
        }
    }
}
