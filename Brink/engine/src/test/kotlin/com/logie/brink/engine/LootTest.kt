package com.logie.brink.engine

import java.io.File
import kotlin.random.Random
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class LootTest {
    private val dots = HouseVisit.parseDots(File("../app/src/main/assets/house_rooms/dots.json").readText())
    private fun hood(seed: Long = 42L) = Neighborhood.parse(File("../app/src/main/assets/map/houses.json").readText(), null, seed)

    @Test fun `the houses hold ammo, medicine and batteries`() {
        val n = hood(); val found = ArrayList<ItemType>(); var things = 0; var empty = 0
        for (h in n.houses) {
            val v = HouseVisit.of(n, h, dots) ?: continue
            repeat(v.rooms.size) { for (f in v.room.fixtures) { val c = v.contents(f); things++; if (c.isEmpty()) empty++; found += c }; v.step(1) }
        }
        assertTrue(things > 50)
        assertTrue(empty in things / 5..things * 3 / 5, "$empty of $things empty")
        assertTrue(found.any { it.kind == ItemKind.AMMO }); assertTrue(found.any { it.kind == ItemKind.HEAL }); assertTrue(Items.batteries in found)
    }

    @Test fun `what is taken goes into the bag and stays gone until a new game`() {
        val n = hood()
        fun firstFull(): Pair<HouseVisit, Fixture> {
            for (h in n.houses) {
                val v = HouseVisit.of(n, h, dots) ?: continue
                repeat(v.rooms.size) { v.room.fixtures.firstOrNull { v.contents(it).isNotEmpty() }?.let { return v to it }; v.step(1) }
            }
            error("nothing to find")
        }
        val (v, f) = firstFull(); val before = v.contents(f).toList(); val bag = Inventory()
        assertTrue(v.take(f, 0, bag)); assertEquals(before[0], bag.slots[0]); assertEquals(before.size - 1, v.contents(f).size)
        // a second visit to the same house finds it as it was left
        val again = HouseVisit.of(n, v.house, dots)!!; while (again.room.roomId != v.room.roomId) again.step(1)
        assertEquals(before.size - 1, again.contents(f).size)
        val full = Inventory(1).apply { add(Items.knife) }
        if (v.contents(f).isNotEmpty()) { assertFalse(v.take(f, 0, full)); assertEquals(before.size - 1, v.contents(f).size) }
        n.reroll(42L)
        val fresh = HouseVisit.of(n, v.house, dots)!!; while (fresh.room.roomId != v.room.roomId) fresh.step(1)
        assertEquals(before, fresh.contents(f))
    }

    @Test fun `medicine cabinets hold medicine and a turned over room holds less`() {
        val rnd = Random(3)
        assertTrue(List(300) { Loot.roll(rnd, "Medicine Cabinet") }.flatten().all { it.kind == ItemKind.HEAL || it == Items.antiseptic })
        val tidy = List(2000) { Loot.roll(rnd, "Dresser").size }.sum(); val picked = List(2000) { Loot.roll(rnd, "Dresser", ransacked = true).size }.sum()
        assertTrue(picked * 2 < tidy)
    }
}
