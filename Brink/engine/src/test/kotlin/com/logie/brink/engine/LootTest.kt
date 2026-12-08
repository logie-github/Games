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

    @Test fun `the houses hold ammo and medicine, all with a picture`() {
        val n = hood(); val found = ArrayList<ItemType>(); var things = 0; var empty = 0
        for (h in n.houses) {
            val v = HouseVisit.of(n, h, dots) ?: continue
            repeat(v.rooms.size) { for (f in v.room.fixtures) { val c = v.contents(f); things++; if (c.isEmpty()) empty++; found += c }; v.step(1) }
        }
        assertTrue(things > 50)
        assertTrue(empty in things / 8..things * 3 / 5, "$empty of $things empty")
        assertTrue(found.any { it.kind == ItemKind.AMMO }); assertTrue(found.any { it.kind == ItemKind.HEAL }); assertTrue(Items.herb in found); assertTrue(found.all { it.sprite != null })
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

    @Test fun `medicine cabinets hold medicine and the worse the room the better the haul`() {
        val rnd = Random(3)
        assertTrue(List(300) { Loot.roll(rnd, "Medicine Cabinet") }.flatten().all { it.kind == ItemKind.HEAL || it == Items.antiseptic })
        fun haul(state: RoomState) = List(2000) { Loot.roll(rnd, "Dresser", state) }
        val tidy = haul(RoomState.TIDY); val wrecked = haul(RoomState.RANSACKED); val bloody = haul(RoomState.BLOODY)
        assertTrue(tidy.sumOf { it.size } < wrecked.sumOf { it.size } && wrecked.sumOf { it.size } < bloody.sumOf { it.size })
        assertTrue(bloody.all { it.size in 2..4 })
        fun sprays(l: List<List<ItemType>>) = l.flatten().count { it.heal >= 100 }
        assertTrue(sprays(tidy) < sprays(wrecked) && sprays(wrecked) < sprays(bloody))
    }

    @Test fun `rooms hold zombies by their state and each is a different one`() {
        val ids = (1..36).map { "z$it" }; val rnd = Random(9)
        fun groups(state: RoomState) = List(4000) { HouseZombies.roll(rnd, state, ids) }
        val tidy = groups(RoomState.TIDY); val wrecked = groups(RoomState.RANSACKED); val bloody = groups(RoomState.BLOODY)
        assertTrue(tidy.all { it.size in 0..2 } && wrecked.all { it.size in 0..4 } && bloody.all { it.size in 3..5 })
        assertEquals(0.2, tidy.sumOf { it.size } / 4000.0, 0.03); assertEquals(1.0, wrecked.sumOf { it.size } / 4000.0, 0.06); assertEquals(4.0, bloody.sumOf { it.size } / 4000.0, 0.06)
        for (g in tidy + wrecked + bloody) assertTrue(g.size - g.toSet().size <= 1, "$g")
        assertTrue(bloody.any { it.size != it.toSet().size })
    }

    @Test fun `a zombie put down stays down until a new game`() {
        val n = hood(); val ids = (1..36).map { "z$it" }
        for (h in n.houses) {
            val v = HouseVisit.of(n, h, dots, ids) ?: continue
            repeat(v.rooms.size) {
                if (v.zombies.isNotEmpty()) {
                    val before = v.zombies.toList(); v.killed(before[0])
                    assertEquals(before.drop(1), v.zombies)
                    val never = object : Random() { override fun nextBits(bitCount: Int) = -1 ushr (32 - bitCount) }
                    val again = HouseVisit.of(n, h, dots, ids, rnd = never)!!; while (again.room.roomId != v.room.roomId) again.step(1)
                    assertEquals(before.drop(1), again.zombies)
                    n.reroll(42L)
                    val fresh = HouseVisit.of(n, h, dots, ids)!!; while (fresh.room.roomId != v.room.roomId) fresh.step(1)
                    assertEquals(before, fresh.zombies); return
                }
                v.step(1)
            }
        }
        error("no zombies anywhere")
    }

    @Test fun `a fight with one zombie takes about three or four blows`() {
        for (kind in ZombieKind.values()) {
            var turns = 0
            for (seed in 0 until 400) {
                val p = Player("T"); val inv = Inventory().apply { add(Items.knife); toggleEquip(0) }
                val b = Battle(p, inv, listOf(Enemy(kind, "m", kind.label)), Random(seed)); b.start()
                while (b.state == BattleState.COMMAND) { p.health = 100; b.attack(0); turns++ }
            }
            assertTrue(turns / 400f in 3f..4.3f, "$kind ${turns / 400f}")
        }
    }
}
