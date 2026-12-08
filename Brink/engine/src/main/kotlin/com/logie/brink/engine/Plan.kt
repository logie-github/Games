package com.logie.brink.engine

import kotlin.math.abs
import kotlin.math.floor
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.random.Random

enum class RoomKind(val label: String, val bedroom: Boolean = false) {
    LIVING("Living Room"), KITCHEN("Kitchen"), FOYER("Foyer"), HALL("Hall"), GARAGE("Garage"),
    MASTER("Master Bedroom", true), ADULT("Adult Bedroom", true), KIDS("Kids' Bedroom", true), GUEST("Guest Room", true),
    BATH("Bathroom"), ENSUITE("Ensuite"), LAUNDRY("Laundry"), STUDY("Study"), FAMILY("Family Room"), YARD("Backyard"),
}

/** A word or two for a room's label on the map; blank for rooms too small to label. */
val RoomKind.short get() = when (this) {
    RoomKind.LIVING -> "Living"; RoomKind.KITCHEN -> "Kitchen"; RoomKind.FOYER, RoomKind.HALL, RoomKind.YARD -> ""; RoomKind.GARAGE -> "Garage"
    RoomKind.MASTER -> "Master"; RoomKind.ADULT -> "Adult"; RoomKind.KIDS -> "Kids"; RoomKind.GUEST -> "Guest"
    RoomKind.BATH -> "Bath"; RoomKind.ENSUITE -> "En-suite"; RoomKind.LAUNDRY -> "Laundry"; RoomKind.STUDY -> "Study"; RoomKind.FAMILY -> "Family"
}

/** One room of a plan: a rectangle in house coordinates (metres; x across the front left to right as seen from the
 *  street, y from the back wall at 0 to the front wall at the depth). */
class PlanRoom(val id: Int, val kind: RoomKind, val x0: Float, val y0: Float, val x1: Float, val y1: Float) {
    val cx get() = (x0 + x1) / 2
    val cy get() = (y0 + y1) / 2
    val area get() = (x1 - x0) * (y1 - y0)
}

enum class OpeningKind { DOOR, ARCH, ENTRY, GARAGE, WINDOW }

/** A gap or window on a wall, a straight run from ([x0],[y0]) to ([x1],[y1]). Between rooms [a] and [b] (-1 is
 *  the outside); a [DOOR] or [ENTRY] swings into [a]. */
class Opening(val kind: OpeningKind, val a: Int, val b: Int, val x0: Float, val y0: Float, val x1: Float, val y1: Float) {
    val horizontal get() = abs(y1 - y0) < 1e-4f
    val length get() = abs(x1 - x0) + abs(y1 - y0)
}

/** A solid run of wall, with the openings already cut out of it. */
class Wall(val x0: Float, val y0: Float, val x1: Float, val y1: Float, val exterior: Boolean)

/** Who lives in a house, worked out from its bedrooms. */
class Household(val adults: Int, val kids: Int) {
    val people get() = adults + kids
}

class Plan(val width: Float, val depth: Float, val rooms: List<PlanRoom>, val openings: List<Opening>, val walls: List<Wall>,
           val household: Household) {
    val bedrooms get() = rooms.count { it.kind.bedroom }
    val bathrooms get() = rooms.count { it.kind == RoomKind.BATH || it.kind == RoomKind.ENSUITE }
    val garage get() = rooms.any { it.kind == RoomKind.GARAGE }
    val front get() = openings.first { it.kind == OpeningKind.ENTRY && abs(it.y0 - depth) < 1e-3f }
    fun room(id: Int) = rooms[id]
    /** The leaf of a swinging door or entry, opened 90 degrees into the room it swings into: x0, y0, x1, y1 (null for
     *  openings with no leaf). */
    fun leaf(o: Opening): FloatArray? {
        if (o.kind != OpeningKind.DOOR && o.kind != OpeningKind.ENTRY) return null
        val r = rooms[o.a]; val len = o.length
        return if (o.horizontal) {
            val dir = if (r.cy > o.y0) 1f else -1f
            floatArrayOf(o.x0, o.y0, o.x0, o.y0 + dir * len)
        } else {
            val dir = if (r.cx > o.x0) 1f else -1f
            floatArrayOf(o.x0, o.y0, o.x0 + dir * len, o.y0)
        }
    }
    /** "3 bed, 2 bath, garage". */
    val summary get() = "$bedrooms bed, $bathrooms bath" + if (garage) ", garage" else ""
}

/**
 * Lays out a believable suburban house inside a footprint. Three bands run across the width:
 * the front band (living room, foyer, kitchen, and a garage on one side), a hallway, and the back band of
 * bedrooms and bathrooms, each opening onto the hall. The front door is in the foyer, which opens to the living
 * room, the kitchen and the hall; the garage opens into the kitchen. The same seed always gives the same house.
 */
object HousePlanner {
    const val HALL = 1.2f
    private const val FOYER = 1.9f

    private class Spec(val kind: RoomKind, val pref: Float)

    fun generate(rnd: Random, rawW: Float, rawD: Float): Plan {
        val w = rawW.coerceIn(9.5f, 17f); val d = rawD.coerceIn(9.5f, 13f)
        val area = w * d
        val n = pickBedrooms(rnd, area)
        val garage = d >= 11.2f && w >= 12.2f && rnd.nextFloat() < 0.65f
        val gw = if (!garage) 0f else if (w >= 15.5f && rnd.nextFloat() < 0.5f) 5.4f else 3.4f
        val dp = if (garage) 5.6f else (d * 0.42f).coerceIn(4.4f, 5.6f)
        val db = d - dp - HALL
        val hallY = db                                     // the hall runs from here to the front band

        // ---- the back band: bedrooms, baths and whatever fills the width ----
        val ensuite = n >= 2 && area >= 125f && rnd.nextFloat() < 0.65f
        val fillers = ArrayDeque(listOf(RoomKind.STUDY, RoomKind.LAUNDRY, RoomKind.FAMILY).shuffled(rnd))
        val others = (2..n).map { if (rnd.nextFloat() < 0.55f) RoomKind.KIDS else if (rnd.nextFloat() < 0.5f) RoomKind.ADULT else RoomKind.GUEST }
        var spec = layoutOrder(rnd, ensuite, others, emptyList())
        var added = emptyList<RoomKind>()
        var scale = w / spec.sumOf { it.pref.toDouble() }.toFloat()
        while (scale > 1.35f && fillers.isNotEmpty()) {
            added = added + fillers.removeFirst()
            spec = layoutOrder(rnd.fork(), ensuite, others, added); scale = w / spec.sumOf { it.pref.toDouble() }.toFloat()
        }
        var dropEnsuite = false; var keep = others.toMutableList()
        while (scale < 0.82f) {
            when {
                added.isNotEmpty() -> added = added.dropLast(1)
                ensuite && !dropEnsuite -> dropEnsuite = true
                keep.isNotEmpty() -> keep.removeLast()
                else -> break
            }
            spec = layoutOrder(rnd.fork(), ensuite && !dropEnsuite, keep, added); scale = w / spec.sumOf { it.pref.toDouble() }.toFloat()
        }

        val rooms = ArrayList<PlanRoom>(); val ops = ArrayList<Opening>()
        fun room(kind: RoomKind, x0: Float, y0: Float, x1: Float, y1: Float): Int { rooms.add(PlanRoom(rooms.size, kind, x0, y0, x1, y1)); return rooms.size - 1 }

        // the back band, left to right
        var x = 0f
        val back = ArrayList<Pair<Int, Spec>>()
        for ((i, s) in spec.withIndex()) {
            val x1 = if (i == spec.lastIndex) w else x + s.pref * scale
            back.add(room(s.kind, x, 0f, x1, db) to s); x = x1
        }
        // the hall
        val hall = room(RoomKind.HALL, 0f, hallY, w, hallY + HALL)
        // the front band, left to right: living room, foyer, kitchen, garage
        val avail = w - gw - FOYER
        var kw = (avail * 0.45f).coerceIn(3.1f, 5.5f); var lw = avail - kw
        if (lw < 3.6f) { lw = 3.6f; kw = avail - lw }
        val fy = d - dp
        val living = room(RoomKind.LIVING, 0f, fy, lw, d)
        val foyer = room(RoomKind.FOYER, lw, fy, lw + FOYER, d)
        val kitchen = room(RoomKind.KITCHEN, lw + FOYER, fy, lw + FOYER + kw, d)
        val garageId = if (garage) room(RoomKind.GARAGE, lw + FOYER + kw, fy, w, d) else -1

        // ---- doors ----
        fun door(kind: OpeningKind, a: Int, b: Int, x0: Float, y0: Float, x1: Float, y1: Float) = ops.add(Opening(kind, a, b, x0, y0, x1, y1))
        val fx = rooms[foyer].cx
        door(OpeningKind.ENTRY, foyer, -1, fx - 0.45f, d, fx + 0.45f, d)
        door(OpeningKind.ARCH, hall, foyer, fx - 0.6f, fy, fx + 0.6f, fy)
        val bandMid = d - dp / 2
        door(OpeningKind.ARCH, living, foyer, lw, bandMid - 0.8f, lw, bandMid + 0.8f)
        door(OpeningKind.ARCH, kitchen, foyer, lw + FOYER, bandMid - 0.7f, lw + FOYER, bandMid + 0.7f)
        if (garage) {
            val gx = rooms[garageId]
            door(OpeningKind.DOOR, kitchen, garageId, gx.x0, fy + 0.8f, gx.x0, fy + 1.7f)
            door(OpeningKind.GARAGE, garageId, -1, gx.x0 + 0.4f, d, gx.x1 - 0.4f, d)
        }
        // every back room opens onto the hall; an ensuite opens into the master instead
        val master = back.first { it.second.kind == RoomKind.MASTER }.first
        for ((id, s) in back) {
            val r = rooms[id]
            if (s.kind == RoomKind.ENSUITE) {
                val m = rooms[master]
                val yy = db / 2
                if (abs(m.x1 - r.x0) < 1e-3f) door(OpeningKind.DOOR, master, id, r.x0, yy - 0.45f, r.x0, yy + 0.45f)
                else door(OpeningKind.DOOR, master, id, r.x1, yy - 0.45f, r.x1, yy + 0.45f)
            } else {
                val cx = r.cx.coerceIn(r.x0 + 0.6f, r.x1 - 0.6f)
                door(OpeningKind.DOOR, id, hall, cx - 0.45f, db, cx + 0.45f, db)
            }
        }
        // a side door at the end of the hall, away from the garage
        val sideDoor = rnd.nextFloat() < 0.75f
        if (sideDoor) door(OpeningKind.ENTRY, hall, -1, 0f, hallY + HALL / 2 - 0.45f, 0f, hallY + HALL / 2 + 0.45f)

        // ---- mirror half of them, so the garage is on either side ----
        val flip = rnd.nextBoolean()
        val finalRooms = if (!flip) rooms else rooms.map { PlanRoom(it.id, it.kind, w - it.x1, it.y0, w - it.x0, it.y1) }
        val finalOps = if (!flip) ops else ops.map { Opening(it.kind, it.a, it.b, w - it.x0, it.y0, w - it.x1, it.y1) }

        val all = ArrayList(finalOps)
        windows(finalRooms, finalOps, w, d, rnd).forEach { all.add(it) }
        val walls = walls(finalRooms, all, w, d)
        return Plan(w, d, finalRooms, all, walls, household(finalRooms, rnd))
    }

    private fun Random.fork() = Random(nextLong())

    private fun pickBedrooms(rnd: Random, area: Float): Int {
        val weights = when {
            area < 110f -> listOf(0.45f, 0.55f, 0f)
            area < 150f -> listOf(0.1f, 0.55f, 0.35f)
            else -> listOf(0f, 0.35f, 0.65f)
        }
        var r = rnd.nextFloat() * weights.sum()
        for ((i, wt) in weights.withIndex()) { r -= wt; if (r <= 0f) return i + 1 }
        return weights.size
    }

    /** The back band left to right: the master (with its ensuite beside it), the hall bath, the other bedrooms and
     *  fillers, or the same mirrored. */
    private fun layoutOrder(rnd: Random, ensuite: Boolean, others: List<RoomKind>, extra: List<RoomKind>): List<Spec> {
        fun pref(k: RoomKind) = when (k) {
            RoomKind.MASTER -> 4.3f; RoomKind.ADULT, RoomKind.GUEST -> 3.4f; RoomKind.KIDS -> 3.1f
            RoomKind.BATH -> 2.0f; RoomKind.ENSUITE -> 2.0f; RoomKind.LAUNDRY -> 1.9f; RoomKind.STUDY -> 3.0f
            RoomKind.FAMILY -> 4.6f; else -> 3f
        }
        val out = ArrayList<RoomKind>()
        out.add(RoomKind.MASTER); if (ensuite) out.add(RoomKind.ENSUITE)
        out.add(RoomKind.BATH)
        out.addAll(others)
        // fillers go on the end, beside the hall bath's neighbours
        out.addAll(extra)
        val list = if (rnd.nextBoolean()) out else out.reversed()
        // an ensuite must stay beside the master after reversing; reversed() keeps adjacency
        return list.map { Spec(it, pref(it)) }
    }

    private fun household(rooms: List<PlanRoom>, rnd: Random): Household {
        var adults = 0; var kids = 0
        for (r in rooms) when (r.kind) {
            RoomKind.MASTER -> adults += if (rnd.nextFloat() < 0.75f) 2 else 1
            RoomKind.ADULT -> adults += 1
            RoomKind.KIDS -> kids += 1 + rnd.nextInt(2)
            else -> {}
        }
        return Household(adults, kids)
    }

    /** Windows on the exterior walls of the rooms that want them, clear of the doors. */
    private fun windows(rooms: List<PlanRoom>, ops: List<Opening>, w: Float, d: Float, rnd: Random): List<Opening> {
        val out = ArrayList<Opening>()
        val none = setOf(RoomKind.FOYER, RoomKind.HALL, RoomKind.GARAGE)
        fun clear(h: Boolean, line: Float, a: Float, b: Float) = ops.none { o ->
            if (o.kind == OpeningKind.WINDOW || o.horizontal != h || abs((if (h) o.y0 else o.x0) - line) > 1e-3f) return@none false
            val lo = if (h) min(o.x0, o.x1) else min(o.y0, o.y1); val hi = if (h) max(o.x0, o.x1) else max(o.y0, o.y1)
            lo < b + 0.3f && hi > a - 0.3f
        }
        for (r in rooms) {
            if (r.kind in none) continue
            val small = r.kind == RoomKind.BATH || r.kind == RoomKind.ENSUITE || r.kind == RoomKind.LAUNDRY
            val ww = when { small -> 0.8f; r.kind == RoomKind.LIVING -> 1.9f; r.kind.bedroom -> 1.5f else -> 1.3f }
            // four sides: (horizontal?, line, from, to, on the boundary?)
            val sides = listOf(
                Triple(true, r.y0, r.x0 to r.x1), Triple(true, r.y1, r.x0 to r.x1),
                Triple(false, r.x0, r.y0 to r.y1), Triple(false, r.x1, r.y0 to r.y1),
            )
            for ((h, line, span) in sides) {
                val boundary = if (h) (line < 1e-3f || abs(line - d) < 1e-3f) else (line < 1e-3f || abs(line - w) < 1e-3f)
                if (!boundary) continue
                val (a, b) = span; val len = b - a
                val count = max(if (len >= ww + 1.2f) 1 else 0, floor((len - 0.8f) / 2.6f).toInt())
                for (i in 0 until count) {
                    val c = a + len * (i + 0.5f) / count
                    val lo = c - ww / 2; val hi = c + ww / 2
                    if (lo < a + 0.3f || hi > b - 0.3f) continue
                    if (!clear(h, line, lo, hi)) continue
                    out.add(if (h) Opening(OpeningKind.WINDOW, r.id, -1, lo, line, hi, line) else Opening(OpeningKind.WINDOW, r.id, -1, line, lo, line, hi))
                }
            }
        }
        return out
    }

    /** The room edges as wall runs, with every door, arch and garage door cut out. */
    private fun walls(rooms: List<PlanRoom>, ops: List<Opening>, w: Float, d: Float): List<Wall> {
        class Edge(val h: Boolean, val line: Float, val a: Float, val b: Float)
        val edges = ArrayList<Edge>()
        for (r in rooms) {
            edges.add(Edge(true, r.y0, r.x0, r.x1)); edges.add(Edge(true, r.y1, r.x0, r.x1))
            edges.add(Edge(false, r.x0, r.y0, r.y1)); edges.add(Edge(false, r.x1, r.y0, r.y1))
        }
        fun key(v: Float) = (v * 1000).roundToInt()
        val out = ArrayList<Wall>()
        val cuts = ops.filter { it.kind != OpeningKind.WINDOW }
        for (h in listOf(true, false)) {
            val lines = edges.filter { it.h == h }.groupBy { key(it.line) }
            for ((_, group) in lines) {
                val line = group.first().line
                val cutHere = cuts.filter { it.horizontal == h && key(if (h) it.y0 else it.x0) == key(line) }
                    .map { (if (h) min(it.x0, it.x1) else min(it.y0, it.y1)) to (if (h) max(it.x0, it.x1) else max(it.y0, it.y1)) }
                val pts = (group.flatMap { listOf(it.a, it.b) } + cutHere.flatMap { listOf(it.first, it.second) }).map(::key).distinct().sorted()
                val exterior = if (h) (line < 1e-3f || abs(line - d) < 1e-3f) else (line < 1e-3f || abs(line - w) < 1e-3f)
                var runStart = -1
                for (i in 0 until pts.size - 1) {
                    val p = pts[i]; val q = pts[i + 1]
                    val solid = group.any { key(it.a) <= p && key(it.b) >= q } && cutHere.none { key(it.first) <= p && key(it.second) >= q }
                    if (solid && runStart < 0) runStart = p
                    if ((!solid || i == pts.size - 2) && runStart >= 0) {
                        val end = if (solid) q else p
                        val s = runStart / 1000f; val e = end / 1000f
                        out.add(if (h) Wall(s, line, e, line, exterior) else Wall(line, s, line, e, exterior))
                        runStart = -1
                    }
                }
            }
        }
        return out
    }
}
