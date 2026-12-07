package com.logie.brink.engine

import java.io.File
import java.util.Random
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class EngineTest {
    private val world = World.parse(File("../app/src/main/assets/feeds/world.json").readText())

    @Test fun loadsAllCameras() {
        assertEquals(6, world.cameras.size)
        for (c in world.cameras) { assertTrue(c.walk.isNotEmpty() && c.occluders.isNotEmpty(), c.id); world.area(c.area) }
        assertEquals(listOf("cam01", "cam03", "cam04", "cam05"), world.camerasOf("front").map { it.id })
    }

    @Test fun everyExitIsReachableFromEveryOtherExit() {
        for (ar in world.areas) for ((na, a) in ar.exits) for ((nb, b) in ar.exits) {
            val p = ar.nav.path(a, b)
            assertNotNull(p, "${ar.id}: $na -> $nb")
            var prev = ar.nav.snap(a)
            for (w in p) { assertTrue(ar.nav.clear(prev, w), "${ar.id}: $na -> $nb leaves walkable ground"); prev = w }
        }
    }

    @Test fun linksAndSpawnsNameRealExits() {
        for (l in world.links) { assertNotNull(world.area(l.areaA).exits[l.exitA]); assertNotNull(world.area(l.areaB).exits[l.exitB]) }
        for (s in world.spawns) assertNotNull(world.area(s.area).exits[s.exit])
    }

    @Test fun porchPillarHidesLawnButNotPorch() {
        val cam = world.camera("cam03"); val pillar = cam.occluders.first { it.id == "pillar" }
        assertTrue(pillar.hides(Vec2(830f, 800f)))    // on the lawn behind it
        assertFalse(pillar.hides(Vec2(830f, 1075f)))  // on the porch in front of it
    }

    @Test fun headingsFollowScreenMotion() {
        val cam = world.camera("cam04")
        assertEquals(0, cam.heading(Vec2(0f, 5f)))    // toward the lens
        assertEquals(2, cam.heading(Vec2(5f, 0f)))    // frame-right
        assertEquals(4, cam.heading(Vec2(0f, -5f)))   // away
        assertEquals(6, cam.heading(Vec2(-5f, 0f)))   // frame-left
        // Walking from the lawn toward the front door: away from the porch lens' point of
        // view is toward the street, so toward the door reads as approaching it.
        assertEquals(0, world.camera("cam03").heading(Vec2(1f, 8f), Vec2(0f, -1f)))
    }

    @Test fun groundMappingRoundTrips() {
        for (c in world.camerasOf("front")) {
            val p = Vec2(-1f, 6f)
            val px = c.toImage(p) ?: continue
            assertTrue(c.toArea(px).dist(p) < 0.02f, c.id)
        }
    }

    @Test fun oneActorOnTheLawnShowsInEveryFeedThatOverlooksIt() {
        val lawn = Vec2(2.5f, 6f)
        for (id in listOf("cam03", "cam04", "cam05")) assertNotNull(world.camera(id).view(lawn), id)
        assertNull(world.camera("cam01").view(lawn))
        val door = world.area("front").exits.getValue("door")
        assertNotNull(world.camera("cam01").view(door))
        assertNotNull(world.camera("cam03").view(world.area("front").exits.getValue("porch")))
    }

    @Test fun someoneSteppingOutUnderTheLensStaysInThePicture() {
        // Feet just below the bottom edge of a feed, straight under walkable ground: the body is still in frame.
        for (cam in world.cameras) {
            val poly = cam.walk.maxByOrNull { p -> p.maxOf { it.y } } ?: continue
            val low = poly.maxByOrNull { it.y }!!
            if (low.y < cam.height - 20f) continue                      // this plate's ground stops short of the edge
            val p = cam.toArea(Vec2(low.x, cam.height + 40f)) ?: continue
            assertNotNull(cam.view(p), cam.id)
        }
    }

    @Test fun leftOfDrivewayLeadsToBottomOfSideYard() {
        val west = world.camera("cam04").toImage(world.area("front").exits.getValue("west"))!!
        assertTrue(west.x < 60f, "west exit at the left edge of the driveway feed: $west")
        val link = world.linkFrom("front", "west")!!
        assertEquals("side", link.first)
        val near = world.area("side").exits.getValue(link.second)
        assertTrue(near.y > world.camera("cam02").height - 60, "arrives at the bottom of the side-yard feed")
    }

    @Test fun actorsShrinkWithDistance() {
        val cam = world.camera("cam04")
        fun h(x: Float, y: Float) = cam.view(Vec2(x, y))!!.let { it.head.dist(it.foot) }
        val near = h(-4.5f, 6f); val far = h(-2f, 14f)
        assertTrue(near in 200f..420f, "driveway actor height $near")
        assertTrue(near > 2 * far, "$near vs $far")
        val door = world.camera("cam01")
        val v = door.view(world.area("front").exits.getValue("door"))!!
        assertTrue(v.head.dist(v.foot) in 350f..650f, "door-cam actor height")
    }

    @Test fun prowlersStayOnWalkableGroundAndVisitEveryFeed() {
        val sim = Simulation(world, rnd = Random(7))
        repeat(6) { sim.spawnAnywhere() }
        val seen = HashSet<String>()
        repeat(180 * 60 * 30) { step ->           // 3 simulated hours at 30 fps
            sim.update(1f / 30f)
            for (a in sim.actors) if (a.visible) {
                // Paths may graze a cell corner; anything farther than one grid cell is a real escape.
                assertTrue(a.area.nav.snap(a.pos).dist(a.pos) <= a.area.nav.cell, "${a.area.id} actor off the walkable area at ${a.pos}")
            }
            if (step % 30 == 0) for (c in world.cameras) if (sim.motionIn(c)) seen.add(c.id)
        }
        assertEquals(world.cameras.map { it.id }.toSet(), seen)
    }
}
