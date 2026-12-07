package com.logie.brink.engine

import java.io.File
import java.util.Random
import kotlin.test.Test
import kotlin.test.assertTrue

class RoomsTest {
    private val dir = File("../app/src/main/assets/rooms")
    private val world = World.parse(File(dir, "world.json").readText())
    private val ids = setOf("kitchen", "living", "office", "game", "workshop")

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
        for (id in listOf("leon", "brad", "jill", "ad_woman", "briefcase_woman", "ben", "claire")) {
            assertTrue(index.contains("\"$id\""), id)
            for (p in listOf("low", "mid", "high")) { assertTrue(File(h, "${id}_$p.png").exists(), "$id $p"); assertTrue(File(h, "${id}_pose_$p.png").exists(), "$id pose $p") }
        }
    }
}
