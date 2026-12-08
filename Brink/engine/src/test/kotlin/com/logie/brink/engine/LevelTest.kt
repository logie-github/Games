package com.logie.brink.engine

import kotlin.random.Random
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertSame
import kotlin.test.assertTrue

class LevelTest {
    private val never = object : Random() { override fun nextBits(bitCount: Int) = -1 ushr (32 - bitCount) }
    private val always = object : Random() { override fun nextBits(bitCount: Int) = 0 }

    @Test fun theCurveRisesWithTheSquareAndStopsAtTwenty() {
        for (g in Growth.all) {
            assertEquals(20, g.base.sum(), g.id)
            val steps = (1 until Growth.MAX_LEVEL).map { g.total(it + 1) - g.total(it) }
            assertTrue(steps.zipWithNext().all { (a, b) -> b > a }, g.id)
            val p = Player("t", g); p.gain(1_000_000)
            assertEquals(20, p.level); assertEquals(0, p.toNext); assertEquals(0, p.gain(50)); assertEquals(95, p.points)
        }
        val leon = Growth.of("leon")
        assertEquals(16, leon.total(2)); assertEquals(2356, leon.total(20))
        assertTrue(Growth.of("claire").total(20) < leon.total(20) && leon.total(20) < Growth.of("ben").total(20))
    }

    @Test fun everyLevelBringsFivePointsAndNoStatPassesSeventyFive() {
        val p = Player("t"); p.health = 50
        assertEquals(100, p.maxHealth); assertEquals(0, p.damageBonus); assertEquals(0, p.armour); assertEquals(0, p.speedBonus)
        assertTrue(!p.raise(Stat.STRENGTH))
        assertEquals(1, p.gain(16)); assertEquals(2, p.level); assertEquals(5, p.points)
        assertTrue(p.raise(Stat.STAMINA)); assertEquals(102, p.maxHealth); assertEquals(52, p.health); assertEquals(4, p.points)
        p.gain(1_000_000)
        while (p.raise(Stat.STRENGTH)) {}
        assertEquals(75, p.stat(Stat.STRENGTH)); assertEquals(14, p.damageBonus); assertEquals(24, p.points)
        while (p.raise(Stat.INTELLECT)) {}
        assertEquals(29, p.stat(Stat.INTELLECT)); assertEquals(0, p.points)
        assertTrue(p.critChance > 0.19f && p.healing > 1.2f && p.learning > 1.1f)
        assertEquals(49, p.heals(Items.herb))
        val q = Player("q"); q.gain(1_000_000); while (q.raise(Stat.AGILITY)) {}; while (q.raise(Stat.STAMINA)) {}
        assertEquals(75, q.stat(Stat.AGILITY)); assertEquals(14, q.speedBonus); assertTrue(q.dodge > 0.3f); assertEquals(30, q.stat(Stat.STAMINA)); assertEquals(150, q.maxHealth)
    }

    @Test fun harderZombiesAndBiggerFightsPayMore() {
        assertTrue(ZombieKind.BRUTE.xp > ZombieKind.RUNNER.xp && ZombieKind.RUNNER.xp > ZombieKind.WALKER.xp)
        val feral = Zombies.enemy(ZombieKind.WALKER, "m", 2); val plain = Zombies.enemy(ZombieKind.WALKER, "m")
        assertTrue(feral.xp > plain.xp && feral.maxHp > plain.maxHp && feral.atk > plain.atk)
        fun win(vararg e: Enemy): Battle {
            for (s in 0 until 50) {
                val p = Player("t"); val inv = Inventory().apply { add(Items.knife); toggleEquip(0) }
                val b = Battle(p, inv, e.map { Enemy(it.modelId, it.name, it.maxHp, it.atk, it.speed, it.defense, xp = it.xp) }, Random(s)); b.start()
                var i = 0; while (b.state == BattleState.COMMAND && i++ < 80) b.attack(b.living.first())
                if (b.state == BattleState.WON) { assertEquals(b.xp, p.xp); return b }
            }
            error("never won")
        }
        assertEquals(10, win(plain).xp); assertEquals(23, win(plain, plain).xp); assertEquals(20, win(feral).xp)
        // survivors pay less than the dead
        val s = Band(1, listOf(Survivor("a", true, Arms.BAT, 1)), ArrayList()).enemies()[0]
        assertTrue(s.xp < ZombieKind.WALKER.xp)
    }

    @Test fun clearedRoomsAndEmptiedHousesCanFillAgain() {
        val n = Neighborhood.parse(java.io.File("../app/src/main/assets/map/houses.json").readText(), null, 4242L)
        val dots = HouseVisit.parseDots(java.io.File("../app/src/main/assets/house_rooms/dots.json").readText())
        val z = (1..36).map { "z$it" }; val ids = (1..23).map { "n$it" }
        var refilled = 0; var settled = 0
        for (h in n.houses) {
            val v = HouseVisit.of(n, h, dots, z, ids, never) ?: continue
            repeat(v.rooms.size) {
                if (v.zombies.isNotEmpty() && refilled == 0) {
                    val room = v.room.roomId
                    v.zombies.toList().forEach { v.killed(it) }
                    fun at(r: Random) = HouseVisit.of(n, h, dots, z, emptyList(), r)!!.also { while (it.room.roomId != room) it.step(1) }
                    assertTrue(at(never).zombies.isEmpty()); assertEquals(0, at(never).wave)
                    val back = at(always)
                    assertTrue(back.zombies.isNotEmpty()); assertEquals(1, back.wave); refilled++
                }
                v.step(1)
            }
            val b = v.bands.firstOrNull() ?: continue
            if (settled > 0) continue
            n.bands.beaten(b)
            assertTrue(HouseVisit.of(n, h, dots, z, ids, never)!!.bands.isEmpty())
            val moved = HouseVisit.of(n, h, dots, z, ids, Random(5).let { always })!!.bands
            if (moved.isNotEmpty()) { settled++; assertTrue(moved.first() !== b && moved.first().loot.isNotEmpty()) }
        }
        assertEquals(1, refilled); assertEquals(1, settled)
    }

    @Test fun thePartyTheStashAndTheSteadyHand() {
        val g = Game(); assertEquals(6, g.party.size); assertSame(g.party[0], g.player); assertEquals("LEON", g.player.name)
        g.lead(g.party[4]); assertEquals("ben", g.player.growth.id); g.lead(Player("x")); assertEquals("BEN", g.player.name)
        g.party[0].health = 10; assertEquals(g.player.maxHealth, g.player.health)                 // each their own health
        val n = g.stash.size; val k = g.inventory.slots.indexOf(Items.knife)
        g.inventory.toggleEquip(k); g.unpack(k); assertNull(g.inventory.equipped); assertSame(Items.knife, g.stash.last())
        assertTrue(g.pack(g.stash.size - 1)); assertEquals(n, g.stash.size)
        while (g.pack(0)) {}; assertTrue(g.inventory.slots.all { it != null }); assertTrue(g.stash.isNotEmpty())
        assertTrue((g.stash + g.inventory.slots.filterNotNull()).all { it.sprite != null })
        // the zone: wider for the quick, narrower against guns, narrowest for Enslave; children put up nothing
        val p = Player("t"); val bat = listOf(Survivor("a", true, Arms.BAT, 1)); val gun = listOf(Survivor("a", true, Arms.SHOTGUN, 1)); val kid = listOf(Survivor("k", false, Arms.FISTS, 1))
        val z = Nerve.zone(Nerve.Act.EXPLOIT, p, bat)
        assertTrue(z > Nerve.zone(Nerve.Act.EXPLOIT, p, gun) && z > Nerve.zone(Nerve.Act.DEGRADE, p, bat) && Nerve.zone(Nerve.Act.DEGRADE, p, bat) > Nerve.zone(Nerve.Act.ENSLAVE, p, bat))
        assertTrue(Nerve.zone(Nerve.Act.EXPLOIT, p, kid) > z)
        val q = Player("q"); q.gain(1_000_000); while (q.raise(Stat.AGILITY)) {}
        assertTrue(Nerve.zone(Nerve.Act.EXPLOIT, q, bat) > z); assertTrue(Nerve.zone(Nerve.Act.ENSLAVE, q, kid) <= Nerve.MAX); assertTrue(Nerve.zone(Nerve.Act.ENSLAVE, p, gun) >= Nerve.MIN)
        assertEquals(0f, Nerve.marker(0f)); assertEquals(1f, Nerve.marker(Nerve.SWEEP), 0.001f); assertEquals(0.5f, Nerve.marker(Nerve.SWEEP * 1.5f), 0.001f)
        assertTrue(Nerve.hit(0.5f, 0.4f, 0.2f) && !Nerve.hit(0.7f, 0.4f, 0.2f)); assertTrue(Nerve.over(Nerve.SWEEP * Nerve.SWEEPS) && !Nerve.over(1f))
        // the outcome can be decided from outside
        val bands = Bands(); val b = bands.family(3) { Triple(listOf(Survivor("a", true, Arms.BAT, 4)), listOf(Items.herb), 0) }!!
        assertNull(bands.degrade(b, kotlin.random.Random(1), Inventory(), resist = true))
        assertTrue(bands.exploit(b, kotlin.random.Random(1), Inventory(), p, resist = false) != null)
    }
}
