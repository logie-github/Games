package com.logie.brink.engine

import java.util.PriorityQueue
import kotlin.math.abs
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min
import kotlin.random.Random

/** Real-world scale of the neighbourhood map and how fast the player covers it. */
object MapScale {
    const val METRES_PER_PIXEL = 0.2f
    const val WALK_METRES_PER_SECOND = 1.4f
}

/** A house on the neighbourhood map: where its roof is, how big, and which way its front door faces. */
class MapHouse(val id: Int, val cx: Float, val cy: Float, val roofW: Float, val roofD: Float, val front: Vec2, val base: Boolean) {
    /** Street number, as shown on the map. */
    val number get() = 100 + id * 2
    /** Unit vector to the right of the front door as seen from the street. */
    val right get() = Vec2(front.y, -front.x)
    /** Footprint in metres, a little inside the roof. */
    val footW get() = roofW * MapScale.METRES_PER_PIXEL - 1.0f
    val footD get() = roofD * MapScale.METRES_PER_PIXEL - 1.0f

    /** House coordinates (metres, as in [Plan]) of a plan of size [w] by [d] -> map pixels. */
    fun toMap(lx: Float, ly: Float, w: Float, d: Float): Vec2 {
        val ox = (lx - w / 2) / MapScale.METRES_PER_PIXEL; val oy = (ly - d / 2) / MapScale.METRES_PER_PIXEL
        return Vec2(cx + right.x * ox + front.x * oy, cy + right.y * ox + front.y * oy)
    }
    fun contains(p: Vec2, margin: Float = 0f): Boolean {
        val dx = p.x - cx; val dy = p.y - cy
        val a = dx * right.x + dy * right.y; val b = dx * front.x + dy * front.y
        return abs(a) <= roofW / 2 + margin && abs(b) <= roofD / 2 + margin
    }
}

/** A walkable-ground cost grid over the map: 0 is blocked, 1 is road or path, 2 is lawn. */
class MapNav(val cell: Int, val w: Int, val h: Int, private val cost: ByteArray) {
    fun cost(cx: Int, cy: Int): Int = if (cx in 0 until w && cy in 0 until h) cost[cy * w + cx].toInt() else 0
    private fun cellOf(p: Vec2) = (p.x / cell).toInt().coerceIn(0, w - 1) to (p.y / cell).toInt().coerceIn(0, h - 1)
    private fun centre(c: Pair<Int, Int>) = Vec2((c.first + 0.5f) * cell, (c.second + 0.5f) * cell)

    /** Nearest open cell to [p], searching outwards. */
    private fun snap(p: Vec2): Pair<Int, Int>? {
        val (x0, y0) = cellOf(p)
        for (r in 0..40) for (dy in -r..r) for (dx in -r..r) {
            if (max(abs(dx), abs(dy)) != r) continue
            if (cost(x0 + dx, y0 + dy) > 0) return (x0 + dx) to (y0 + dy)
        }
        return null
    }

    /** The cheapest walk from [a] to [b] over open ground (A*, eight directions), simplified to a few corners. */
    fun route(a: Vec2, b: Vec2): List<Vec2>? {
        val s = snap(a) ?: return null; val g = snap(b) ?: return null
        val n = w * h
        val best = FloatArray(n) { Float.MAX_VALUE }; val from = IntArray(n) { -1 }
        fun idx(c: Pair<Int, Int>) = c.second * w + c.first
        val open = PriorityQueue<Pair<Float, Int>>(compareBy { it.first })
        fun heur(i: Int) = hypot((i % w - g.first).toFloat(), (i / w - g.second).toFloat())
        best[idx(s)] = 0f; open.add(heur(idx(s)) to idx(s))
        val goal = idx(g)
        while (open.isNotEmpty()) {
            val (_, i) = open.poll()
            if (i == goal) break
            val x = i % w; val y = i / w
            for (dy in -1..1) for (dx in -1..1) {
                if (dx == 0 && dy == 0) continue
                val c = cost(x + dx, y + dy); if (c == 0) continue
                // no cutting a corner of a blocked cell
                if (dx != 0 && dy != 0 && (cost(x + dx, y) == 0 || cost(x, y + dy) == 0)) continue
                val step = (if (dx != 0 && dy != 0) 1.4142f else 1f) * (c + cost(x, y)) / 2f
                val j = (y + dy) * w + x + dx; val nb = best[i] + step
                if (nb < best[j]) { best[j] = nb; from[j] = i; open.add(nb + heur(j) to j) }
            }
        }
        if (best[goal] == Float.MAX_VALUE) return null
        val cells = ArrayList<Vec2>(); var i = goal
        while (i != -1) { cells.add(centre(i % w to i / w)); i = from[i] }
        cells.reverse()
        val out = ArrayList<Vec2>(); out.add(a); out.addAll(simplify(cells, cell * 0.6f)); out.add(b)
        return out
    }

    private fun simplify(pts: List<Vec2>, eps: Float): List<Vec2> {
        if (pts.size < 3) return pts
        var worst = 0f; var at = 0
        val a = pts.first(); val b = pts.last()
        for (i in 1 until pts.size - 1) {
            val d = distToSegment(pts[i], a, b); if (d > worst) { worst = d; at = i }
        }
        if (worst <= eps) return listOf(a, b)
        return simplify(pts.subList(0, at + 1), eps).dropLast(1) + simplify(pts.subList(at, pts.size), eps)
    }

    private fun distToSegment(p: Vec2, a: Vec2, b: Vec2): Float {
        val dx = b.x - a.x; val dy = b.y - a.y; val l2 = dx * dx + dy * dy
        if (l2 < 1e-6f) return p.dist(a)
        val t = (((p.x - a.x) * dx + (p.y - a.y) * dy) / l2).coerceIn(0f, 1f)
        return p.dist(Vec2(a.x + t * dx, a.y + t * dy))
    }

    companion object {
        fun parse(text: String): MapNav {
            val m = Json.parse(text) as Map<*, *>
            val rows = (m["rows"] as List<*>).map { it as String }
            val w = (m["w"] as Double).toInt(); val h = (m["h"] as Double).toInt()
            val cost = ByteArray(w * h)
            for (y in 0 until h) for (x in 0 until w) cost[y * w + x] = (rows[y][x] - '0').toByte()
            return MapNav((m["cell"] as Double).toInt(), w, h, cost)
        }
    }
}

/** A walk planned from the base to a house. */
class Trip(val house: MapHouse, val route: List<Vec2>) {
    val metres: Float = route.zipWithNext { a, b -> a.dist(b) }.sum() * MapScale.METRES_PER_PIXEL
    val seconds get() = (metres / MapScale.WALK_METRES_PER_SECOND).toInt()
    /** "3 min" or "45 s". */
    val duration get() = if (seconds < 90) "$seconds s" else "${(seconds + 30) / 60} min"
}

/** The houses on the map, each with a floor plan generated from the game's seed the first time it is needed. A new
 *  seed gives new houses. */
/** The share of houses with something to do in them. */
const val QUESTS = 0.6f

class Neighborhood(val houses: List<MapHouse>, val nav: MapNav?, seed: Long) {
    var seed: Long = seed
        private set
    private val plans = HashMap<Int, Plan>()
    val base get() = houses.firstOrNull { it.base }
    /** Rain keeps people in: added to the chance of each of a household being at home when a house is first come to. */
    var shelter = 0f

    /** The floor plan of [house]; the base is hand-made, so it has none. */
    fun plan(house: MapHouse): Plan? {
        if (house.base) return null
        return plans.getOrPut(house.id) { HousePlanner.generate(Random(seed * 1_000_003L + house.id), house.footW, house.footD) }
    }

    /** How many zombies are in [house] during rotation period [epoch]: most are empty, some hold a few, and who is
     *  where changes every period. */
    fun zombiesIn(house: MapHouse, epoch: Long): Int {
        if (house.base) return 0
        val r = Random(seed * 31 + house.id * 1_000_003L + epoch * 7919L).nextFloat()
        return when { r < 0.45f -> 0; r < 0.75f -> 1; r < 0.93f -> 2; else -> 3 }
    }

    /** What is left in the searched things of other houses, by "house/room/dot"; rolled the first time one is opened. */
    private val stashes = HashMap<String, MutableList<ItemType>>()
    fun stash(house: MapHouse, roomId: Int, dotId: String, name: String, state: RoomState, kind: RoomKind? = null): MutableList<ItemType> =
        stashes.getOrPut("${house.id}/$roomId/$dotId") {
            Loot.roll(Random(seed * 7_919L + house.id * 1_000_003L + roomId * 131L + dotId.hashCode()), name, state, kind).toMutableList()
        }

    /** The zombies still in a room of another house (their model ids), by "house/room"; rolled the first time the room
     *  is entered, and one fewer for each put down, until a new game. */
    private val lurkers = HashMap<String, MutableList<String>>()
    fun zombies(house: MapHouse, roomId: Int, state: RoomState, ids: List<String>): MutableList<String> =
        lurkers.getOrPut("${house.id}/$roomId") {
            HouseZombies.roll(Random(seed * 104_729L + house.id * 1_000_003L + roomId * 977L + (rerolls["${house.id}/$roomId"] ?: 0) * 31_337L), state, ids).toMutableList()
        }

    /** How many times a room's zombies have been cleared and replaced, by "house/room". */
    private val waves = HashMap<String, Int>()
    fun wave(house: MapHouse, roomId: Int) = waves["${house.id}/$roomId"] ?: 0

    /** A later visit: when the room's zombies have all been put down, others may have found their way in. They are
     *  a wave tougher than the last lot. True when they have. */
    fun refill(house: MapHouse, roomId: Int, state: RoomState, ids: List<String>, rnd: Random): Boolean {
        val key = "${house.id}/$roomId"
        val list = lurkers[key] ?: return false
        if (list.isNotEmpty() || key !in cleared || !bodies[key].isNullOrEmpty() || rnd.nextFloat() >= HouseZombies.RETURN) return false
        list.addAll(HouseZombies.newcomers(rnd, state, ids)); waves[key] = wave(house, roomId) + 1; cleared.remove(key)
        return true
    }
    private val cleared = HashSet<String>()
    /** One zombie of a room has been put down. */
    fun killed(house: MapHouse, roomId: Int, id: String) {
        val key = "${house.id}/$roomId"; val list = lurkers[key] ?: return
        if (list.remove(id) && list.isEmpty()) cleared.add(key)
    }

    /** The dead on the floor of a room, by "house/room": they lie where they fell for [Body.DAYS] days. While they are
     *  there nothing else moves in; when they go, an emptied room is rolled afresh the next time it is entered. */
    private val bodies = HashMap<String, MutableList<Body>>()
    private val rerolls = HashMap<String, Int>()
    fun bodies(house: MapHouse, roomId: Int): List<Body> = bodies["${house.id}/$roomId"] ?: emptyList()
    fun fell(house: MapHouse, roomId: Int, body: Body) { bodies.getOrPut("${house.id}/$roomId") { ArrayList() }.add(body) }
    /** The people lying dead in a room are dragged out of sight (the dead that walked are left); returns how many. */
    fun hide(house: MapHouse, roomId: Int): Int { val list = bodies["${house.id}/$roomId"] ?: return 0
        val n = list.count { it.human }; list.removeAll { it.human }; if (list.isEmpty()) bodies.remove("${house.id}/$roomId"); return n }
    /** A new [day]: the dead that have lain their days are gone, and their rooms, if empty, are open to be found again. */
    fun dawn(day: Int) {
        val it = bodies.entries.iterator()
        while (it.hasNext()) { val e = it.next()
            if (!e.value.removeAll { b -> day - b.day >= Body.DAYS } || e.value.isNotEmpty()) continue
            it.remove()
            if (lurkers[e.key]?.isEmpty() == true) { lurkers.remove(e.key); cleared.remove(e.key); rerolls[e.key] = (rerolls[e.key] ?: 0) + 1 }
        }
    }

    /** The living: families at home and bands on the move. */
    val bands = Bands()

    /** What there is to do in each house, by house id; about six houses in ten have something. */
    private val quests = HashMap<Int, Quest?>()
    private val finished = HashSet<Int>()
    fun quest(house: MapHouse): Quest? {
        if (house.base) return null
        if (house.id !in quests) { val r = Random(seed * 613L + house.id * 7_907L)
            quests[house.id] = if (r.nextFloat() >= QUESTS) null else r.nextFloat().let { if (it < 0.5f) Quest.HEIRLOOM else if (it < 0.8f) Quest.CLEAR else Quest.RESCUE } }
        return quests[house.id]
    }
    /** Once inside, the job may turn out to be another one (nobody to bring in, nothing to put down). */
    fun request(house: MapHouse, q: Quest?) { quests[house.id] = q }
    fun questDone(house: MapHouse) = house.id in finished
    fun finish(house: MapHouse) { finished += house.id }
    /** Things opened and locks undone, by "house/room/dot". */
    val opened = HashSet<String>()
    val unlocked = HashSet<String>()
    /** The dead still in the rooms of [house] that have been looked into. */
    fun zombiesLeft(house: MapHouse) = lurkers.filterKeys { it.startsWith("${house.id}/") }.values.sumOf { it.size }
    /** Whether any room of [house] has been looked into yet. */
    fun looked(house: MapHouse) = lurkers.keys.any { it.startsWith("${house.id}/") }

    /** What the houses hold that is state and not the seed's doing, for [Save]: every private map and set here under its own name. */
    internal fun save(): Map<String, Any?> = linkedMapOf(
        "stashes" to stashes.toSortedMap().mapValues { e -> e.value.map { it.id } }, "lurkers" to lurkers.toSortedMap().mapValues { it.value.toList() }, "waves" to waves.toSortedMap(),
        "cleared" to cleared.sorted(), "bodies" to bodies.toSortedMap().mapValues { e -> e.value.map { b -> listOf(b.model, b.human, b.look, b.x, b.y, b.day) } },
        "rerolls" to rerolls.toSortedMap(), "quests" to quests.toSortedMap().entries.associate { "${it.key}" to it.value?.name }, "finished" to finished.sorted())
    /** Puts back what [save] gave, over a neighbourhood just rolled from its seed. Whatever [m] lacks is left to be rolled when it is first needed. */
    internal fun load(m: Map<*, *>) {
        for ((k, v) in m.obj("stashes")) if (k is String && v is List<*>) stashes[k] = v.mapNotNull { Save.item(it as? String) }.toMutableList()
        for ((k, v) in m.obj("lurkers")) if (k is String && v is List<*>) lurkers[k] = v.filterIsInstance<String>().toMutableList()
        for ((k, v) in m.obj("waves")) if (k is String && v is Number) waves[k] = v.toInt()
        for ((k, v) in m.obj("rerolls")) if (k is String && v is Number) rerolls[k] = v.toInt()
        cleared += m.list("cleared").filterIsInstance<String>(); finished += m.list("finished").mapNotNull { it.num()?.toInt() }
        for ((k, v) in m.obj("bodies")) if (k is String && v is List<*>) bodies[k] = v.mapNotNull { x -> val b = x as? List<*>; val model = b?.getOrNull(0) as? String
            if (b == null || model == null || b.size < 6) null else Body(model, b[1] == true, b[2].num()?.toInt() ?: 0, b[3].num()?.toFloat() ?: 0f, b[4].num()?.toFloat() ?: 0f, b[5].num()?.toInt() ?: 0) }.toMutableList()
        for ((k, v) in m.obj("quests")) { val id = (k as? String)?.toIntOrNull() ?: continue
            if (v == null) quests[id] = null else Quest.values().firstOrNull { it.name == v }?.let { quests[id] = it } }
    }

    fun reroll(newSeed: Long) { seed = newSeed; plans.clear(); stashes.clear(); lurkers.clear(); bodies.clear(); rerolls.clear(); bands.clear(); waves.clear(); cleared.clear(); quests.clear(); finished.clear(); opened.clear(); unlocked.clear() }

    /** The house whose roof is under [p] (map pixels), if any. */
    fun houseAt(p: Vec2, margin: Float = 4f): MapHouse? = houses.filter { it.contains(p, margin) }.minByOrNull { hypot(it.cx - p.x, it.cy - p.y) }

    /** The point on the street side of a house's front door, outside its roof. */
    fun doorStep(house: MapHouse): Vec2 {
        val plan = plan(house)
        val lateral = if (plan != null) (plan.front.let { (it.x0 + it.x1) / 2 } - plan.width / 2) / MapScale.METRES_PER_PIXEL else 0f
        val out = house.roofD / 2 + 8f
        return Vec2(house.cx + house.right.x * lateral + house.front.x * out, house.cy + house.right.y * lateral + house.front.y * out)
    }

    /** A walk from the base's front door to [house], or null if the map has no way there. */
    fun tripTo(house: MapHouse): Trip? {
        val from = base ?: return null
        if (house === from) return null
        val route = nav?.route(doorStep(from), doorStep(house)) ?: return null
        return Trip(house, route)
    }

    companion object {
        fun parse(housesJson: String, navJson: String?, seed: Long): Neighborhood {
            val list = (Json.parse(housesJson) as List<*>).map { it as Map<*, *> }.map {
                fun f(k: String) = (it[k] as Double).toFloat()
                MapHouse((it["id"] as Double).toInt(), f("cx"), f("cy"), f("w"), f("d"), Vec2(f("fx"), f("fy")), it["base"] as Boolean)
            }
            return Neighborhood(list, navJson?.let { MapNav.parse(it) }, seed)
        }
        fun empty() = Neighborhood(emptyList(), null, 0L)
    }
}

/** Somebody dead on a floor: which figure ([model], and for people their [look] seed), where in the room (metres on its
 *  floor) and the [day] they fell. */
class Body(val model: String, val human: Boolean, val look: Int, val x: Float, val y: Float, val day: Int) {
    companion object { const val DAYS = 3 }
}
