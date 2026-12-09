package com.logie.brink.engine

import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.roundToInt
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sqrt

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

/** Distance from [p] to the outline of the polygon. */
fun Polygon.edgeDistance(p: Vec2): Float {
    var best = Float.MAX_VALUE
    var j = size - 1
    for (i in indices) {
        val a = this[j]; val d = this[i] - a
        val l2 = d.x * d.x + d.y * d.y
        val t = if (l2 <= 0f) 0f else (((p.x - a.x) * d.x + (p.y - a.y) * d.y) / l2).coerceIn(0f, 1f)
        best = min(best, p.dist(a + d * t))
        j = i
    }
    return best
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

    /** The same for someone sitting on [seat]: only the scenery the seat names covers them. */
    fun hides(foot: Vec2, seat: Seat?) = if (seat == null) hides(foot) else id in seat.cover
}

/**
 * A region of ground that actors walk on. Feeds that look at the same ground share one
 * area, so an actor standing in it shows up in each of those feeds at the matching spot.
 * Metric areas are measured in metres on the ground plane; the others use the pixels of
 * the single plate that shows them.
 */
class Area(
    val id: String, val metric: Boolean, val cell: Float, val x0: Float, val y0: Float,
    val cols: Int, val rows: Int, open: BooleanArray, val exits: Map<String, Vec2>,
    val seats: List<Seat> = emptyList(),
) {
    val nav = NavGrid(cell, x0, y0, cols, rows, open)
}

/**
 * A place to sit or lie. [foot] is the floor point under the pelvis (it is usually not walkable: the
 * furniture is in the way, so actors approach from the nearest floor); [pose] names a baked pose;
 * [excl] lists seats that cannot be used while this one is.
 */
/** [cover] names the occluders drawn over whoever sits here (a chair back between them and the lens). */
class Seat(val id: String, val foot: Vec2, val facing: Vec2, val pose: String, val excl: List<String>, val cover: List<String> = emptyList(),
           /** The size the posed figure is drawn at, against its standing size there: under 1 where the furniture in the
            *  picture is smaller than a person lying full length. */
           val scale: Float = 1f)

/** Where an actor appears in one feed. */
class View(val foot: Vec2, val head: Vec2, val sprites: String)

class Camera(
    val id: String, val name: String, val image: String, val width: Int, val height: Int,
    val area: String,
    /** Row-major 3x3 homography from area ground coordinates to plate pixels; null = identity. */
    private val ground: FloatArray?,
    /** Row-major 3x4 projection of (x, y, height, 1) to plate pixels, for calibrated lenses. */
    private val proj: FloatArray?,
    /** Lens position (x, y, height) in area coordinates; present with [proj]. */
    private val eye: FloatArray?,
    /** How far actors tilt toward true perspective: 0 keeps them upright in frame, 1 is the full lens tilt. */
    private val lean: Float,
    private val horizonA: Vec2, private val horizonB: Vec2,
    /** Actor height divided by lens height above the ground (uncalibrated lenses). */
    val r: Float,
    /** Vertical vanishing point for steeply pitched lenses, or null when verticals stay vertical. */
    val nadir: Vec2?,
    /** Baked sprite set matching this lens pitch: "low", "mid" or "high". */
    val sprites: String,
    /** Vertical squash of depth in this view; converts screen motion to a ground heading. */
    val depthStretch: Float,
    val walk: List<Polygon>, val holes: List<Polygon>,
    val occluders: List<Occluder>,
    /** Work headings out on the ground from the lens position instead of from screen motion (needs [eye]). */
    private val trueHeading: Boolean = false,
    /** Baked sprite pitches (set name to degrees) a calibrated lens chooses from. */
    private val pitches: List<Pair<String, Double>> = PITCHES,
) {
    private val groundInv: FloatArray? = ground?.let { invert3(it) }

    fun horizonY(x: Float) = horizonA.y + (horizonB.y - horizonA.y) * (x - horizonA.x) / (horizonB.x - horizonA.x)

    /** Area position -> plate pixel, or null when the point is behind the lens. */
    fun toImage(p: Vec2): Vec2? {
        val g = ground ?: return p
        val w = g[6] * p.x + g[7] * p.y + g[8]
        if (w <= 1e-6f) return null
        return Vec2((g[0] * p.x + g[1] * p.y + g[2]) / w, (g[3] * p.x + g[4] * p.y + g[5]) / w)
    }

    /** Plate pixel -> area position on the ground. */
    fun toArea(px: Vec2): Vec2 {
        val g = groundInv ?: return px
        val w = g[6] * px.x + g[7] * px.y + g[8]
        return Vec2((g[0] * px.x + g[1] * px.y + g[2]) / w, (g[3] * px.x + g[4] * px.y + g[5]) / w)
    }

    /** The pixel is on, or within [tol] of, ground this plate shows as walkable. */
    fun sees(foot: Vec2, tol: Float = 30f): Boolean {
        // Feet may be below the frame while the body is still in view (ground close under a pitched lens).
        if (foot.x < -tol || foot.y < -tol || foot.x > width + tol || foot.y > height * 1.6f) return false
        if (holes.any { it.encloses(foot) }) return false
        return walk.any { it.encloses(foot) || it.edgeDistance(foot) <= tol }
    }

    /** Image position of the top of an actor whose feet are at pixel [foot] (uncalibrated lenses). */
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

    /** How an actor standing at area position [p] appears in this feed, or null when out of view. */
    fun view(p: Vec2, anywhere: Boolean = false): View? {
        val foot = toImage(p) ?: return null
        val pr = proj ?: return View(foot, head(foot), sprites).takeIf { anywhere || shows(foot, it.head) }
        val e = eye!!
        val w = pr[8] * p.x + pr[9] * p.y + pr[10] * BODY_M + pr[11]
        if (w <= 1e-6f) return null
        val dx = (pr[0] * p.x + pr[1] * p.y + pr[2] * BODY_M + pr[3]) / w - foot.x
        val dy = (pr[4] * p.x + pr[5] * p.y + pr[6] * BODY_M + pr[7]) / w - foot.y
        val len = hypot(dx, dy)
        if (len < 1e-3f) return null
        val ux = dx / len * lean; val uy = dy / len * lean - (1f - lean)
        val n = sqrt(ux * ux + uy * uy)
        val head = Vec2(foot.x + ux / n * len, foot.y + uy / n * len)
        // Pick the baked lens pitch closest to the angle this actor is really seen from.
        val elev = Math.toDegrees(atan2((e[2] - BODY_M / 2).toDouble(), hypot(p.x - e[0], p.y - e[1]).toDouble()))
        val set = pitches.minByOrNull { abs(it.second - elev) }!!.first
        return View(foot, head, set).takeIf { anywhere || shows(foot, head) }
    }

    /**
     * True when someone with feet at [foot] and head at [head] belongs in this picture: their feet are on ground
     * the plate shows, or their feet have left the frame (close under the lens, or past a side) while the body
     * is still in it and the ground at the frame edge where they went out is walkable.
     */
    private fun shows(foot: Vec2, head: Vec2): Boolean {
        if (sees(foot)) return true
        val w = width.toFloat(); val h = height.toFloat()
        if (foot.x in 0f..w && foot.y in 0f..h) return false                    // on the plate, but not on its ground
        if (head.y > h || maxOf(foot.x, head.x) < 0f || minOf(foot.x, head.x) > w) return false   // nothing left in frame
        val edge = Vec2(foot.x.coerceIn(0f, w), foot.y.coerceIn(0f, h))
        // more than a body length out (or, right under the lens where bodies project huge, most of a frame): gone
        if (foot.dist(edge) > minOf(head.dist(foot), h * 0.75f)) return false
        if (holes.any { it.encloses(edge) }) return false
        return walk.any { it.encloses(edge) || it.edgeDistance(edge) <= EDGE_TOL }
    }

    /** Sprite heading 0..7 for screen motion [d]: 0 walks toward the lens, 2 frame-right, 4 away. */
    fun heading(d: Vec2): Int {
        val deg = Math.toDegrees(atan2(d.x.toDouble(), (d.y * depthStretch).toDouble()))
        return (((deg / 45.0).roundToInt() % 8) + 8) % 8
    }

    /** Sprite heading for an actor at area position [p] facing along [dir] (area units). */
    fun heading(p: Vec2, dir: Vec2): Int {
        val len = dir.length()
        if (len < 1e-6f) return 0
        val e = eye
        if (trueHeading && e != null) {
            // Angle on the ground between the facing and the line to the lens; the sign comes from which
            // sideways step moves right on the plate.
            val to = Vec2(e[0] - p.x, e[1] - p.y); val tl = to.length()
            if (tl < 1e-6f) return 0
            val t = to * (1f / tl); var side = Vec2(-t.y, t.x)
            val a0 = toImage(p) ?: return 0; val a1 = toImage(p + side * 0.05f) ?: return 0
            if (a1.x < a0.x) side = side * -1f
            val deg = Math.toDegrees(atan2((dir.x * side.x + dir.y * side.y).toDouble(), (dir.x * t.x + dir.y * t.y).toDouble()))
            return (((deg / 45.0).roundToInt() % 8) + 8) % 8
        }
        val step = if (ground == null) 1f else 0.05f
        val a = toImage(p) ?: return 0
        val b = toImage(p + dir * (step / len)) ?: return 0
        return heading(b - a)
    }

    companion object {
        /** Actor height in metres, for calibrated lenses. */
        /** How near the frame edge walkable ground must come for someone who has stepped out of frame there to stay drawn. */
        const val EDGE_TOL = 60f
        const val BODY_M = 1.75f
        val PITCHES = listOf("low" to 6.0, "mid" to 28.0, "high" to 55.0)

        private fun invert3(m: FloatArray): FloatArray {
            val a = m.map { it.toDouble() }
            val c = doubleArrayOf(
                a[4] * a[8] - a[5] * a[7], a[2] * a[7] - a[1] * a[8], a[1] * a[5] - a[2] * a[4],
                a[5] * a[6] - a[3] * a[8], a[0] * a[8] - a[2] * a[6], a[2] * a[3] - a[0] * a[5],
                a[3] * a[7] - a[4] * a[6], a[1] * a[6] - a[0] * a[7], a[0] * a[4] - a[1] * a[3])
            val det = a[0] * c[0] + a[1] * c[3] + a[2] * c[6]
            // Scale is irrelevant for a homography; normalise for float range.
            val k = c.maxOf { abs(it / det) }
            return FloatArray(9) { (c[it] / det / k).toFloat() }
        }
    }
}

class Link(val areaA: String, val exitA: String, val areaB: String, val exitB: String, val seconds: Float)
class ExitRef(val area: String, val exit: String)

class World(val cameras: List<Camera>, val areas: List<Area>, val links: List<Link>, val spawns: List<ExitRef>) {
    private val camById = cameras.associateBy { it.id }
    private val areaById = areas.associateBy { it.id }
    fun camera(id: String) = camById.getValue(id)
    fun area(id: String) = areaById.getValue(id)
    fun camerasOf(area: String) = cameras.filter { it.area == area }

    /** Where an exit leads: (area, exit name, travel seconds), or null. */
    fun linkFrom(area: String, exit: String): Triple<String, String, Float>? {
        for (l in links) {
            if (l.areaA == area && l.exitA == exit) return Triple(l.areaB, l.exitB, l.seconds)
            if (l.areaB == area && l.exitB == exit) return Triple(l.areaA, l.exitA, l.seconds)
        }
        return null
    }

    fun isSpawn(area: String, exit: String) = spawns.any { it.area == area && it.exit == exit }

    /** How many doorways each area is from [from], counting only linked exits; areas that cannot be reached are left out. */
    fun hops(from: String): Map<String, Int> {
        val out = linkedMapOf(from to 0); val queue = ArrayDeque(listOf(from))
        while (queue.isNotEmpty()) { val a = queue.removeFirst()
            for (l in links) { val b = if (l.areaA == a) l.areaB else if (l.areaB == a) l.areaA else continue
                if (b !in out) { out[b] = out.getValue(a) + 1; queue.addLast(b) } } }
        return out
    }

    companion object {
        @Suppress("UNCHECKED_CAST")
        fun parse(json: String): World {
            val root = Json.parse(json) as Map<String, Any?>
            fun f(v: Any?) = (v as Double).toFloat()
            fun pt(v: Any?): Vec2 { val l = v as List<Any?>; return Vec2(f(l[0]), f(l[1])) }
            fun poly(v: Any?): Polygon = (v as List<Any?>).map(::pt)
            fun floats(v: Any?): FloatArray? = (v as List<Any?>?)?.let { l -> FloatArray(l.size) { f(l[it]) } }
            fun ref(s: String) = s.split('.').let { ExitRef(it[0], it[1]) }
            val cams = (root["cameras"] as List<Any?>).map { c ->
                c as Map<String, Any?>
                val hz = c["horizon"] as List<Any?>
                Camera(
                    id = c["id"] as String, name = c["name"] as String, image = c["image"] as String,
                    width = (c["width"] as Double).toInt(), height = (c["height"] as Double).toInt(),
                    area = c["area"] as String, ground = floats(c["ground"]), proj = floats(c["proj"]), eye = floats(c["eye"]),
                    lean = f(c["lean"]),
                    horizonA = pt(hz[0]), horizonB = pt(hz[1]), r = f(c["r"]),
                    nadir = c["nadir"]?.let(::pt),
                    sprites = c["sprites"] as String, depthStretch = f(c["depthStretch"]),
                    walk = (c["walk"] as List<Any?>).map(::poly), holes = (c["holes"] as List<Any?>).map(::poly),
                    occluders = (c["occluders"] as List<Any?>).map { o ->
                        o as Map<String, Any?>
                        Occluder(o["id"] as String, poly(o["poly"]), o["front"] as Boolean, poly(o["base"]))
                    },
                    trueHeading = c["trueHeading"] as Boolean? ?: false,
                    pitches = (root["pitches"] as Map<String, Any?>?)?.map { it.key to (it.value as Double) } ?: Camera.PITCHES,
                )
            }
            val areas = (root["areas"] as List<Any?>).map { a ->
                a as Map<String, Any?>
                val cols = (a["cols"] as Double).toInt(); val rows = (a["rows"] as Double).toInt()
                // Row-major run lengths, starting with a closed run.
                val open = BooleanArray(cols * rows); var i = 0; var v = false
                for (n in a["runs"] as List<Any?>) { val k = (n as Double).toInt(); if (v) open.fill(true, i, i + k); i += k; v = !v }
                Area(a["id"] as String, a["metric"] as Boolean, f(a["cell"]), f(a["x0"]), f(a["y0"]), cols, rows, open,
                    (a["exits"] as Map<String, Any?>).mapValues { pt(it.value) },
                    (a["seats"] as List<Any?>? ?: emptyList()).map { t ->
                        t as Map<String, Any?>
                        Seat(t["id"] as String, pt(t["foot"]), pt(t["facing"]), t["pose"] as String, (t["excl"] as List<Any?>).map { it as String },
                             (t["cover"] as List<Any?>?)?.map { it as String } ?: emptyList(), (t["scale"] as Double?)?.toFloat() ?: 1f)
                    })
            }
            val links = (root["links"] as List<Any?>).map { l ->
                l as Map<String, Any?>
                val a = ref(l["a"] as String); val b = ref(l["b"] as String)
                Link(a.area, a.exit, b.area, b.exit, f(l["seconds"]))
            }
            return World(cams, areas, links, (root["spawns"] as List<Any?>).map { ref(it as String) })
        }
    }
}
