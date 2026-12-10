package com.logie.brink.engine

import java.io.File
import java.util.Random
import kotlin.test.Test
import kotlin.test.assertTrue

class RoomsTest {
    private val dir = File("../app/src/main/assets/rooms")
    private val world = World.parse(File(dir, "world.json").readText())
    private val ids = setOf("kitchen", "living", "office", "game", "workshop", "bathroom", "laundry", "bedroom", "master_bath", "closet")

    @Test fun everyRoomHasAPlateInEveryTimeOfDay() {
        assertTrue(world.cameras.map { it.id }.toSet() == ids)
        for (c in world.cameras) for (suffix in listOf("", "_morning", "_day", "_night", "_nightlight")) {
            val name = if (suffix.isEmpty()) c.image else c.image.substringBeforeLast('.') + suffix + ".webp"
            assertTrue(File(dir, name).exists(), name)
        }
    }

    @Test fun roomsHaveWalkableGroundThatTheirCameraShows() {
        val rnd = Random(1)
        for (c in world.cameras) {
            val nav = world.area(c.area).nav
            repeat(20) { assertTrue(c.view(nav.randomPoint(rnd)) != null, "${c.id}: walkable cell is out of view") }
        }
    }

    @Test fun hopsCountDoorwaysFromTheFrontRoom() {
        val h = world.hops("living")
        assertTrue(h["living"] == 0 && h["kitchen"] == 1 && h["bedroom"] == 1 && h["closet"] == 2 && h["master_bath"] == 2, h.toString())
        assertTrue(h.keys == ids && h.values.maxOrNull() == 2)
        // the walk to the room furthest from the door goes through doorways named for the room beyond
        assertTrue(world.linkFrom("living", "bedroom")?.first == "bedroom" && world.linkFrom("bedroom", "master_bath")?.first == "master_bath")
    }

    @Test fun actorsCanWalkAcrossARoom() {
        val sim = Simulation(world)
        for (c in world.cameras) {
            val a = world.area(c.area)
            val actor = sim.spawnAt(c.area, a.nav.randomPoint(Random(2)), autonomous = false)
            sim.walkTo(actor, a.nav.randomPoint(Random(3)))   // false when the target is on another patch of floor
            repeat(50) { sim.update(0.2f) }
            assertTrue(a.nav.isOpen(actor.pos), "${c.id}: actor left the floor")
        }
    }

    @Test fun humanSpritesExistForEveryPitch() {
        val h = File("../app/src/main/assets/humans")
        val index = File(h, "humans.json").readText()
        for (id in listOf("leon", "brad", "jill", "briefcase_woman", "ben", "claire")) {
            assertTrue(index.contains("\"$id\""), id)
            for (p in listOf("low", "lowmid", "mid")) { assertTrue(File(h, "${id}_$p.png").exists(), "$id $p"); assertTrue(File(h, "${id}_pose_$p.png").exists(), "$id pose $p") }
        }
    }

    @Test fun doorwaysJoinTheRooms() {
        for (l in world.links) {
            assertTrue(l.exitA in world.area(l.areaA).exits && l.exitB in world.area(l.areaB).exits, "${l.areaA}.${l.exitA} - ${l.areaB}.${l.exitB}")
        }
        // every room can be reached from the living room through the links
        val seen = mutableSetOf("living"); var grew = true
        while (grew) { grew = false; for (l in world.links) { if (l.areaA in seen && seen.add(l.areaB)) grew = true; if (l.areaB in seen && seen.add(l.areaA)) grew = true } }
        assertTrue(seen == ids, "reachable: $seen")
        for (sp in world.spawns) assertTrue(sp.exit in world.area(sp.area).exits)
    }

    @Test fun peopleSitOnSeatsAndGetBackUp() {
        val poses = File("../app/src/main/assets/humans/humans.json").readText()
        val sim = Simulation(world)
        for (area in world.areas.filter { it.seats.isNotEmpty() }) {
            for (seat in area.seats) assertTrue("\"${seat.pose}\"" in poses, "${area.id}/${seat.id}: no ${seat.pose} pose")
            val seat = area.seats.first()
            // start on the same patch of floor as the seat (some rooms have two)
            val a = sim.spawnAt(area.id, area.nav.snap(seat.foot), autonomous = false)
            a.pos = area.nav.randomPoint(Random(5)).let { p -> if (area.nav.path(p, seat.foot) != null) p else a.pos }
            var sat = false; var stood = false
            if (sim.walkTo(a, seat.foot)) {
                a.seat = seat
                repeat(600) { sim.update(0.2f); if (a.state == ActorState.SEATED) sat = true; if (sat && a.state == ActorState.IDLE) stood = true }
            }
            assertTrue(sat && stood, "${area.id}: sat=$sat stood=$stood")
            assertTrue(area.nav.isOpen(a.pos), "${area.id}: stood up off the floor")
        }
    }

    @Test fun wanderersCrossBetweenRoomsAndSit() {
        val sim = Simulation(world, listOf(ActorModel("m", 1f)), Random(11))
        world.areas.forEach { sim.spawnAt(it.id, it.nav.randomPoint(Random(4)), autonomous = true) }
        val visited = mutableSetOf<String>(); var sat = 0
        repeat(20000) { sim.update(0.25f); sim.actors.forEach { visited.add(it.area.id); if (it.state == ActorState.SEATED) sat++ } }
        assertTrue(visited.size == ids.size, "visited $visited")
        assertTrue(sat > 0, "nobody ever sat")
    }

    @Test fun theHouseholdKeepApart() {
        val sim = Simulation(world, listOf(ActorModel("m", 1f)), Random(3)).apply { spacing = 0.7f }
        val living = world.area("living")
        val hero = sim.spawnAt(living.id, living.nav.randomPoint(Random(9)), autonomous = false)
        val need = sim.spacing * Camera.BODY_M
        // newcomers are put down clear of whoever is in the room
        repeat(3) { val p = sim.freePoint(living); assertTrue(sim.actors.all { it.pos.dist(p) >= need }, "put down on somebody at $p")
            sim.spawnAt(living.id, p, autonomous = true) }
        // and where they stop walking to stand about is clear of the hero, who stays put
        var closest = Float.MAX_VALUE; var stops = 0
        val was = HashMap<Actor, ActorState>()
        repeat(4000) { sim.update(0.25f)
            for (a in sim.actors) {
                if (a !== hero && a.area === living && a.state == ActorState.IDLE && was[a] == ActorState.WALKING) { stops++; closest = minOf(closest, a.pos.dist(hero.pos)) }
                was[a] = a.state
            } }
        assertTrue(stops > 5, "only $stops stops")
        assertTrue(closest >= need * 0.9f, "stopped ${"%.2f".format(closest)} m from the hero")
    }

    @Test fun peopleAreSeenAtTrueSize() {
        // A calibrated lens: a standing person spans the plate from the floor to 1.75 m, bigger when nearer.
        for (c in world.cameras) {
            val nav = world.area(c.area).nav; val rnd = Random(9)
            val v = (1..40).mapNotNull { c.view(nav.randomPoint(rnd)) }
            assertTrue(v.isNotEmpty(), c.id)
            for (x in v) { val h = x.foot.dist(x.head); assertTrue(h > 60f && h < 1600f, "${c.id}: body $h px") }
            assertTrue(v.all { it.sprites in setOf("low", "lowmid", "mid") }, c.id)
        }
    }

    @Test fun everyThingInABaseRoomHasAFloorSpotToWalkTo() {
        // a tap on a thing walks whoever leads to the floor that looks nearest it in the picture, then opens it
        val house = House(); var things = 0
        for (c in world.cameras) for (f in house.room(c.id).fixtures) {
            val at = Vec2(f.x * c.width, f.y * c.height); val nav = world.area(c.area).nav
            val spot = nav.nearest { c.toImage(it)?.dist(at) ?: Float.MAX_VALUE }
            assertTrue(spot != null && nav.isOpen(spot), "${c.id}/${f.id}"); things++
            assertTrue(c.toImage(spot!!)!!.dist(at) < c.width * 0.45f, "${c.id}/${f.id} is far from any floor")
        }
        assertTrue(things > 10)
    }
}
