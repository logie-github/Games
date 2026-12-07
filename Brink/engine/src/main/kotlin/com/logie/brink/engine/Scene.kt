package com.logie.brink.engine

import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.roundToInt
import kotlin.math.hypot
import kotlin.math.max

data class Vec2(val x: Float, val y: Float) {
    operator fun plus(o: Vec2) = Vec2(x + o.x, y + o.y)
    operator fun minus(o: Vec2) = Vec2(x - o.x, y - o.y)
    operator fun times(k: Float) = Vec2(x * k, y * k)
    fun length() = hypot(x, y)
    fun dist(o: Vec2) = hypot(x - o.x, y - o.y)
}

typealias Polygon = List<Vec2>

fun Polygon.encloses(p: Vec2): Boolean {
    var inside = false
    var j = size - 1
    for (i in indices) {
        val a = this[i]; val b = this[j]
        if ((a.y > p.y) != (b.y > p.y) && p.x < (b.x - a.x) * (p.y - a.y) / (b.y - a.y) + a.x) inside = !inside
        j = i
    }
    return inside
}

/**
 * A foreground cut-out of the background plate. It is painted again over any actor that
 * stands on its far side, which is what makes a flat sprite appear to pass behind scenery.
 */
class Occluder(val id: String, val poly: Polygon, val alwaysFront: Boolean, val base: List<Vec2>) {
    val minX = poly.minOf { it.x }; val maxX = poly.maxOf { it.x }
    val minY = poly.minOf { it.y }; val maxY = poly.maxOf { it.y }

    /** Ground-contact line of the object, evaluated at image column [x]. Ends extend flat. */
    fun baseY(x: Float): Float {
        if (x <= base.first().x && base.first().x <= base.last().x) return base.first().y
        for (k in 0 until base.size - 1) {
            val a = base[k]; val b = base[k + 1]
            val lo = minOf(a.x, b.x); val hi = max(a.x, b.x)
            if (x in lo..hi && hi > lo) return a.y + (b.y - a.y) * (x - a.x) / (b.x - a.x)
        }
        return if (x < base.first().x) base.first().y else base.last().y
    }

    /** True when an actor whose feet are at [foot] is farther from the lens than this object. */
    fun hides(foot: Vec2) = alwaysFront || foot.y < baseY(foot.x)
}

class Camera(
    val id: String, val name: String, val image: String, val width: Int, val height: Int,
    private val horizonA: Vec2, private val horizonB: Vec2,
    /** Actor height divided by lens height above the ground. */
    val r: Float,
    /** Vertical vanishing point for steeply pitched lenses, or null when verticals stay vertical. */
    val nadir: Vec2?,
    /** Baked sprite set matching this lens pitch: "low", "mid" or "high". */
    val sprites: String,
    /** Vertical squash of depth in this view; converts screen motion to a ground heading. */
    val depthStretch: Float,
    val walk: List<Polygon>, val holes: List<Polygon>,
    val occluders: List<Occluder>, val exits: Map<String, Vec2>,
) {
    val nav: NavGrid by lazy { NavGrid(this) }

    fun walkable(p: Vec2) = walk.any { it.encloses(p) } && holes.none { it.encloses(p) }

    fun horizonY(x: Float) = horizonA.y + (horizonB.y - horizonA.y) * (x - horizonA.x) / (horizonB.x - horizonA.x)

    /** Image position of the top of an actor whose feet are at [foot]. */
    fun head(foot: Vec2): Vec2 {
        val n = nadir ?: return Vec2(foot.x, foot.y - r * max(0f, foot.y - horizonY(foot.x)))
        // Along the line nadir->foot, 1/distance-from-nadir is linear in world height.
        val d = foot - n; val sF = d.length(); val u = d * (1f / sF)
        val hx = horizonB.x - horizonA.x; val hy = horizonB.y - horizonA.y
        val den = u.x * hy - u.y * hx
        val invH = if (abs(den) < 1e-6f) 0f else den / ((horizonA.x - n.x) * hy - (horizonA.y - n.y) * hx)
        val s = 1f / (1f / sF + r * (invH - 1f / sF))
        return n + u * s
    }

    fun heightPx(foot: Vec2) = head(foot).dist(foot)

    /** Sprite heading 0..7 for screen motion [d]: 0 walks toward the lens, 2 frame-right, 4 away. */
    fun heading(d: Vec2): Int {
        val deg = Math.toDegrees(atan2(d.x.toDouble(), (d.y * depthStretch).toDouble()))
        return (((deg / 45.0).roundToInt() % 8) + 8) % 8
    }
}

class Link(val camA: String, val exitA: String, val camB: String, val exitB: String, val seconds: Float)
class ExitRef(val cam: String, val exit: String)

class World(val cameras: List<Camera>, val links: List<Link>, val spawns: List<ExitRef>) {
    private val byId = cameras.associateBy { it.id }
    fun camera(id: String) = byId.getValue(id)

    /** Where an exit leads: (camera, exit name, travel seconds), or null. */
    fun linkFrom(cam: String, exit: String): Triple<String, String, Float>? {
        for (l in links) {
            if (l.camA == cam && l.exitA == exit) return Triple(l.camB, l.exitB, l.seconds)
            if (l.camB == cam && l.exitB == exit) return Triple(l.camA, l.exitA, l.seconds)
        }
        return null
    }

    fun isSpawn(cam: String, exit: String) = spawns.any { it.cam == cam && it.exit == exit }

    companion object {
        @Suppress("UNCHECKED_CAST")
        fun parse(json: String): World {
            val root = Json.parse(json) as Map<String, Any?>
            fun pt(v: Any?): Vec2 { val l = v as List<Any?>; return Vec2((l[0] as Double).toFloat(), (l[1] as Double).toFloat()) }
            fun poly(v: Any?): Polygon = (v as List<Any?>).map(::pt)
            fun ref(s: String) = s.split('.').let { ExitRef(it[0], it[1]) }
            val cams = (root["cameras"] as List<Any?>).map { c ->
                c as Map<String, Any?>
                val hz = c["horizon"] as List<Any?>
                Camera(
                    id = c["id"] as String, name = c["name"] as String, image = c["image"] as String,
                    width = (c["width"] as Double).toInt(), height = (c["height"] as Double).toInt(),
                    horizonA = pt(hz[0]), horizonB = pt(hz[1]), r = (c["r"] as Double).toFloat(),
                    nadir = c["nadir"]?.let(::pt),
                    sprites = c["sprites"] as String, depthStretch = (c["depthStretch"] as Double).toFloat(),
                    walk = (c["walk"] as List<Any?>).map(::poly), holes = (c["holes"] as List<Any?>).map(::poly),
                    occluders = (c["occluders"] as List<Any?>).map { o ->
                        o as Map<String, Any?>
                        Occluder(o["id"] as String, poly(o["poly"]), o["front"] as Boolean, poly(o["base"]))
                    },
                    exits = (c["exits"] as Map<String, Any?>).mapValues { pt(it.value) },
                )
            }
            val links = (root["links"] as List<Any?>).map { l ->
                l as Map<String, Any?>
                val a = ref(l["a"] as String); val b = ref(l["b"] as String)
                Link(a.cam, a.exit, b.cam, b.exit, (l["seconds"] as Double).toFloat())
            }
            return World(cams, links, (root["spawns"] as List<Any?>).map { ref(it as String) })
        }
    }
}
