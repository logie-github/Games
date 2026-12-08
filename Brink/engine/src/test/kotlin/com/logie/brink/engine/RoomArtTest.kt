package com.logie.brink.engine

import java.io.File
import kotlin.random.Random
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class RoomArtTest {
    @Test fun everyLookHasItsFile() {
        for (a in RoomArtCatalog.all) assertTrue(File("../app/src/main/assets/${a.file}").length() > 10_000, a.id)
        assertEquals(RoomArtCatalog.all.size, RoomArtCatalog.all.map { it.id }.toSet().size)
    }

    @Test fun kidsRoomsGetDifferentLooksAndKeepThem() {
        val seen = mutableSetOf<String>()
        for (seed in 0L until 300L) {
            val p = HousePlanner.generate(Random(seed), 13f, 12f)
            val a = RoomArtCatalog.assign(p, seed)
            val kids = p.rooms.filter { it.kind == RoomKind.KIDS }
            assertEquals(kids.map { it.id }.toSet(), a.keys.filter { p.room(it).kind == RoomKind.KIDS }.toSet())
            assertEquals(kids.size, kids.map { a.getValue(it.id).id }.toSet().size, "seed $seed repeats a look")
            assertEquals(a.mapValues { it.value.id }, RoomArtCatalog.assign(p, seed).mapValues { it.value.id })
            a.values.forEach { seen += it.id }
        }
        assertEquals(RoomArtCatalog.all.filter { it.condition == RoomState.TIDY && it.kind != RoomKind.YARD }.map { it.id }.toSet(), seen)
    }

    @Test fun ransackedRoomsGetRansackedLooks() {
        val seen = mutableSetOf<String>()
        for (seed in 0L until 300L) {
            val p = HousePlanner.generate(Random(seed), 13f, 12f)
            val wrecked = p.rooms.filter { RoomArtCatalog.artKind(it.kind) in setOf(RoomKind.KIDS, RoomKind.BATH, RoomKind.LIVING, RoomKind.MASTER, RoomKind.KITCHEN, RoomKind.GARAGE) }.map { it.id }.toSet()
            val a = RoomArtCatalog.assign(p, seed, wrecked)
            for (id in wrecked) { assertTrue(a.getValue(id).ransacked); seen += a.getValue(id).id }
            
        }
        assertEquals(RoomArtCatalog.all.filter { it.ransacked && it.kind != RoomKind.YARD }.map { it.id }.toSet(), seen)
    }

    @Test fun bloodyRoomsGetBloodyLooks() {
        val seen = mutableSetOf<String>()
        for (seed in 0L until 300L) {
            val p = HousePlanner.generate(Random(seed), 13f, 12f)
            val b = p.rooms.filter { RoomArtCatalog.artKind(it.kind) in setOf(RoomKind.KIDS, RoomKind.BATH, RoomKind.LIVING, RoomKind.MASTER, RoomKind.KITCHEN, RoomKind.GARAGE) }.map { it.id }.toSet()
            val a = RoomArtCatalog.assign(p, seed, bloody = b)
            for (id in b) { assertTrue(a.getValue(id).bloody); seen += a.getValue(id).id }
            
        }
        assertEquals(RoomArtCatalog.all.filter { it.bloody && it.kind != RoomKind.YARD }.map { it.id }.toSet(), seen)
    }

    @Test fun everyLookCanBeWalkedAndSearched() {
        val world = World.parse(File("../app/src/main/assets/house_rooms/world.json").readText())
        val dots = HouseVisit.parseDots(File("../app/src/main/assets/house_rooms/dots.json").readText())
        var total = 0
        for (a in RoomArtCatalog.all) {
            val cam = world.cameras.first { it.id == a.id }
            val area = world.area(cam.area)
            val door = area.exits.getValue("door")
            assertTrue(area.nav.isOpen(door), "${a.id} door")
            assertTrue(cam.sees(cam.toImage(door)!!, 12f), "${a.id} door on the floor shown")
            // someone can cross the room from the door
            val far = area.nav.randomPoint(java.util.Random(a.id.hashCode().toLong()))
            assertTrue(area.nav.path(door, far) != null, "${a.id} path")
            for (f in dots.getValue(a.id)) { assertTrue(f.x in 0.02f..0.98f && f.y in 0.02f..0.98f, "${a.id} ${f.id}"); total++ }
            // each dot has a spot on the floor to use it from, which the door can reach
            for (f in dots.getValue(a.id)) { val st = f.stand!!; assertTrue(area.nav.isOpen(st), "${a.id} ${f.id} stand"); assertTrue(area.nav.path(door, st) != null, "${a.id} ${f.id} reach") }
            assertEquals(dots.getValue(a.id).size, dots.getValue(a.id).map { it.id }.toSet().size)
        }
        assertTrue(total >= 50)
    }

    @Test fun housesWithKidsRoomsCanBeVisited() {
        val dots = HouseVisit.parseDots(File("../app/src/main/assets/house_rooms/dots.json").readText())
        val n = Neighborhood.parse(File("../app/src/main/assets/map/houses.json").readText(), null, 42L)
        var visits = 0; var withKids = 0; val states = HashSet<RoomState>()
        for (h in n.houses) {
            val v = HouseVisit.of(n, h, dots) ?: continue
            visits++
            assertEquals(v.rooms.map { it.art.id }, HouseVisit.of(n, h, dots)!!.rooms.map { it.art.id })
            v.rooms.forEach { states += it.art.condition }
            val first = v.room; repeat(v.rooms.size) { v.step(1) }; assertTrue(first === v.room)
            // every house has a living room to walk into; kids' rooms are there exactly when kids lived there
            assertEquals(HouseVisit.YARD, v.rooms.last().roomId, "house ${h.id} backyard")
            val kinds = v.rooms.filter { it.roomId != HouseVisit.YARD }.map { v.plan.room(it.roomId).kind }
            assertTrue(RoomKind.LIVING in kinds, "house ${h.id} living room")
            assertEquals(v.plan.household.kids > 0, RoomKind.KIDS in kinds)
            assertTrue(if (v.plan.household.kids > 0) "kid" in v.summary && "no kids" !in v.summary else "no kids" in v.summary)
            withKids += if (v.plan.household.kids > 0) 1 else 0
        }
        assertTrue(visits > 3)
        assertTrue(withKids in 1 until visits, "some houses have kids, some do not")
        assertEquals(RoomState.values().toSet(), states)
    }
}
