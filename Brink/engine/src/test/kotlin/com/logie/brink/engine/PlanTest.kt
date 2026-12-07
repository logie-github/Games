package com.logie.brink.engine

import java.io.File
import kotlin.math.abs
import kotlin.random.Random
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertTrue

class PlanTest {
    private val dir = File("../app/src/main/assets/map")
    private fun hood(seed: Long = 7) = Neighborhood.parse(File(dir, "houses.json").readText(), File(dir, "nav.json").readText(), seed)

    private fun sizes() = listOf(9.5f to 9.5f, 11f to 10f, 12f to 11.5f, 13f to 12f, 14f to 13f, 17f to 13f, 10f to 13f)

    @Test fun planPartitionsTheFootprintIntoRooms() {
        for (seed in 0L until 300L) for ((w, d) in sizes()) {
            val p = HousePlanner.generate(Random(seed), w, d)
            assertEquals(p.width * p.depth, p.rooms.sumOf { it.area.toDouble() }.toFloat(), 0.05f, "seed $seed ${w}x$d")
            for (a in p.rooms) for (b in p.rooms) if (a.id < b.id) {
                val ox = minOf(a.x1, b.x1) - maxOf(a.x0, b.x0); val oy = minOf(a.y1, b.y1) - maxOf(a.y0, b.y0)
                assertTrue(ox < 0.01f || oy < 0.01f, "rooms ${a.kind} and ${b.kind} overlap, seed $seed")
            }
        }
    }

    @Test fun everyHouseHasTheRoomsAHouseNeeds() {
        val beds = mutableSetOf<Int>(); var garages = 0; var kids = 0; var ensuites = 0
        for (seed in 0L until 400L) for ((w, d) in sizes()) {
            val p = HousePlanner.generate(Random(seed), w, d)
            assertTrue(p.bedrooms in 1..3, "bedrooms ${p.bedrooms}"); beds.add(p.bedrooms)
            for (k in listOf(RoomKind.LIVING, RoomKind.KITCHEN, RoomKind.FOYER, RoomKind.HALL, RoomKind.MASTER)) assertEquals(1, p.rooms.count { it.kind == k }, "$k seed $seed")
            assertTrue(p.bathrooms >= 1)
            for (r in p.rooms) assertTrue(minOf(r.x1 - r.x0, r.y1 - r.y0) >= 1.1f, "${r.kind} is ${r.x1 - r.x0} x ${r.y1 - r.y0}")
            for (r in p.rooms.filter { it.kind.bedroom }) assertTrue(r.area >= 8f, "${r.kind} is only ${r.area} m2 (seed $seed, ${w}x$d)")
            if (p.garage) garages++
            if (p.rooms.any { it.kind == RoomKind.KIDS }) kids++
            if (p.rooms.any { it.kind == RoomKind.ENSUITE }) ensuites++
            assertEquals(p.household.kids > 0, p.rooms.any { it.kind == RoomKind.KIDS })
        }
        assertEquals(setOf(1, 2, 3), beds); assertTrue(garages > 0 && kids > 0 && ensuites > 0)
    }

    @Test fun everyRoomCanBeReachedFromTheFrontDoor() {
        for (seed in 0L until 400L) for ((w, d) in sizes()) {
            val p = HousePlanner.generate(Random(seed), w, d)
            val seen = mutableSetOf<Int>()
            p.openings.filter { it.kind == OpeningKind.ENTRY && abs(it.y0 - p.depth) < 1e-3f }.forEach { seen.add(it.a) }
            assertEquals(1, seen.size, "one front door")
            var grew = true
            while (grew) {
                grew = false
                for (o in p.openings) if (o.kind == OpeningKind.DOOR || o.kind == OpeningKind.ARCH) {
                    if (o.a in seen && seen.add(o.b)) grew = true
                    if (o.b in seen && seen.add(o.a)) grew = true
                }
            }
            assertEquals(p.rooms.map { it.id }.toSet(), seen, "unreachable rooms, seed $seed ${w}x$d")
        }
    }

    @Test fun doorsSitOnTheWallsBetweenTheirRooms() {
        for (seed in 0L until 200L) {
            val p = HousePlanner.generate(Random(seed), 13f, 12f)
            for (o in p.openings) {
                assertTrue(o.length >= 0.7f, "${o.kind} is ${o.length} wide")
                val a = p.room(o.a)
                val onA = if (o.horizontal) (abs(o.y0 - a.y0) < 1e-3f || abs(o.y0 - a.y1) < 1e-3f) else (abs(o.x0 - a.x0) < 1e-3f || abs(o.x0 - a.x1) < 1e-3f)
                assertTrue(onA, "${o.kind} of ${a.kind} is not on its wall (seed $seed)")
                if (o.b >= 0) {
                    val b = p.room(o.b)
                    val onB = if (o.horizontal) (abs(o.y0 - b.y0) < 1e-3f || abs(o.y0 - b.y1) < 1e-3f) else (abs(o.x0 - b.x0) < 1e-3f || abs(o.x0 - b.x1) < 1e-3f)
                    assertTrue(onB, "${o.kind} between ${a.kind} and ${b.kind} is not on a shared wall (seed $seed)")
                }
            }
            for (w in p.walls) assertTrue(abs(w.x1 - w.x0) + abs(w.y1 - w.y0) > 0.01f)
            assertTrue(p.walls.any { it.exterior } && p.walls.any { !it.exterior })
        }
    }

    @Test fun theSameSeedBuildsTheSameHouse() {
        val a = HousePlanner.generate(Random(99), 13f, 12f); val b = HousePlanner.generate(Random(99), 13f, 12f)
        assertEquals(a.rooms.map { it.kind to it.x0 }, b.rooms.map { it.kind to it.x0 })
        assertEquals(a.walls.size, b.walls.size)
        val n = hood(5); val m = hood(5); val h = n.houses.first { !it.base }
        assertEquals(n.plan(h)!!.summary, m.plan(h)!!.summary)
        assertTrue(n.plan(h) === n.plan(h), "a house keeps its plan")
    }

    @Test fun aNewSeedGivesNewHouses() {
        val n = hood(1); val before = n.houses.filter { !it.base }.map { n.plan(it)!!.rooms.map { r -> r.kind } }
        n.reroll(2)
        val after = n.houses.filter { !it.base }.map { n.plan(it)!!.rooms.map { r -> r.kind } }
        assertTrue(before != after)
    }

    @Test fun theMapHasEveryHouseAndAWayToEach() {
        val n = hood()
        assertEquals(39, n.houses.size); assertEquals(1, n.houses.count { it.base })
        assertNotNull(n.base)
        for (h in n.houses.filter { !it.base }) {
            val plan = assertNotNull(n.plan(h))
            val t = assertNotNull(n.tripTo(h), "no route to house ${h.id}")
            assertTrue(t.metres > 5f && t.metres < 700f, "house ${h.id}: ${t.metres} m")
            assertTrue(t.route.size >= 2)
            val step = n.doorStep(h)
            assertTrue(!h.contains(step), "the door step of house ${h.id} is under its roof")
            assertTrue(plan.bedrooms in 1..3)
        }
        assertTrue(n.tripTo(n.base!!) == null)
    }

    @Test fun roofsHitTestAtTheirCentres() {
        val n = hood()
        for (h in n.houses) assertEquals(h.id, n.houseAt(Vec2(h.cx, h.cy))?.id)
        assertTrue(n.houseAt(Vec2(732f, 300f)) == null)
    }
}
