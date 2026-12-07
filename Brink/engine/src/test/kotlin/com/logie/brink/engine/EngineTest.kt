package com.logie.brink.engine

import java.io.File
import java.util.Random
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertTrue

class EngineTest {
    private val world = World.parse(File("../app/src/main/assets/feeds/world.json").readText())

    @Test fun loadsAllCameras() {
        assertEquals(6, world.cameras.size)
        for (c in world.cameras) assertTrue(c.walk.isNotEmpty() && c.occluders.isNotEmpty(), c.id)
    }

    @Test fun everyExitIsReachableFromEveryOtherExit() {
        for (c in world.cameras) for ((na, a) in c.exits) for ((nb, b) in c.exits) {
            val p = c.nav.path(a, b)
            assertNotNull(p, "${c.id}: $na -> $nb")
            var prev = c.nav.snap(a)
            for (w in p) { assertTrue(c.nav.clear(prev, w), "${c.id}: $na -> $nb leaves walkable ground"); prev = w }
        }
    }

    @Test fun linksAndSpawnsNameRealExits() {
        for (l in world.links) { assertNotNull(world.camera(l.camA).exits[l.exitA]); assertNotNull(world.camera(l.camB).exits[l.exitB]) }
        for (s in world.spawns) assertNotNull(world.camera(s.cam).exits[s.exit])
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
    }

    @Test fun actorsShrinkTowardTheHorizon() {
        val cam = world.camera("cam04")
        assertTrue(cam.heightPx(Vec2(600f, 900f)) > 3 * cam.heightPx(Vec2(600f, 300f)))
        val door = world.camera("cam01")
        val h = door.heightPx(Vec2(540f, 830f))
        assertTrue(h in 350f..650f, "door-cam actor height $h")
    }

    @Test fun prowlersStayOnWalkableGroundAndVisitEveryFeed() {
        val sim = Simulation(world, rnd = Random(7))
        repeat(6) { sim.spawnAnywhere() }
        val seen = HashSet<String>()
        repeat(180 * 60 * 30) {           // 3 simulated hours at 30 fps
            sim.update(1f / 30f)
            for (a in sim.actors) if (a.visible) {
                seen.add(a.cam.id)
                // Paths may graze a cell corner; anything farther than one grid cell is a real escape.
                assertTrue(a.cam.nav.snap(a.pos).dist(a.pos) <= a.cam.nav.cell, "${a.cam.id} actor off the walkable area at ${a.pos}")
            }
        }
        assertEquals(world.cameras.map { it.id }.toSet(), seen)
    }
}
