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
            assertEquals(20, g.base.take(4).sum(), g.id)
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
        assertTrue(p.raise(Stat.STAMINA)); assertEquals(104, p.maxHealth); assertEquals(54, p.health); assertEquals(4, p.points)
        p.gain(1_000_000)
        while (p.raise(Stat.STRENGTH)) {}
        assertEquals(75, p.stat(Stat.STRENGTH)); assertEquals(14, p.damageBonus); assertEquals(24, p.points)
        while (p.raise(Stat.INTELLECT)) {}
        assertEquals(29, p.stat(Stat.INTELLECT)); assertEquals(0, p.points)
        assertTrue(p.critChance > 0.19f && p.healing > 1.2f && p.learning > 1.1f)
        assertEquals(49, p.heals(Items.herb))
        val q = Player("q"); q.gain(1_000_000); while (q.raise(Stat.AGILITY)) {}; while (q.raise(Stat.STAMINA)) {}
        assertEquals(75, q.stat(Stat.AGILITY)); assertEquals(14, q.speedBonus); assertTrue(q.dodge > 0.3f); assertEquals(30, q.stat(Stat.STAMINA)); assertEquals(200, q.maxHealth)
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
        val g = Game(true); assertEquals(6, g.party.size); assertSame(g.party[0], g.player); assertEquals("LEON", g.player.name)
        g.lead(g.party[4]); assertEquals("ben", g.player.growth.id); g.lead(Player("x")); assertEquals("BEN", g.player.name)
        g.party[0].health = 10; assertEquals(g.player.maxHealth, g.player.health)                 // each their own health
        val n = g.stash.size; val k = g.inventory.slots.indexOf(Items.knife)
        g.inventory.toggleEquip(k); g.unpack(k); assertNull(g.inventory.equipped); assertSame(Items.knife, g.stash.last())
        assertTrue(g.pack(g.stash.size - 1)); assertEquals(n, g.stash.size)
        assertEquals(21, g.carry)                                                                 // Ben: strength 7
        while (g.pack(0)) {}; assertTrue(g.inventory.count <= 21)
        g.lead(g.party[5], g.party[1]); assertEquals(18, g.carry); assertTrue(g.inventory.count <= 18)   // Vera carries 15, and three for Jill along
        assertSame(g.party[1], g.companion); g.lead(g.party[5]); assertNull(g.companion); assertEquals(15, g.carry); assertTrue(g.inventory.count <= 15)
        // stamina is health, intellect widens the meters, agility slows them, spirit softens people
        assertEquals(Player.MAX_HEALTH + 8, Player("b", Growth.of("ben")).maxHealth)
        val vera = Player("v", Growth.of("briefcase_woman")); assertTrue(Nerve.wits(vera) > 1f && Nerve.poise(Player("j", Growth.of("jill"))) > 1f)
        assertTrue(Nerve.swingZone(1.5f, 0).second > Nerve.swingZone(1f, 0).second)
        val bs = Bands(); bs.spirit = 30; assertTrue(bs.warmth() > 1f && bs.grudge() < 1f)
        g.party[0].health = 10; g.party[5].health = 10; g.rest(); assertEquals(30, g.party[0].health); assertEquals(10, g.party[5].health)
        assertTrue((g.stash + g.inventory.slots.filterNotNull()).all { it.sprite != null })
        // the zone: wider for the sharp, narrower against guns, narrowest for Enslave; children put up nothing
        val p = Player("t"); val bat = listOf(Survivor("a", true, Arms.BAT, 1)); val gun = listOf(Survivor("a", true, Arms.SHOTGUN, 1)); val kid = listOf(Survivor("k", false, Arms.FISTS, 1))
        val z = Nerve.zone(Nerve.Act.EXPLOIT, p, bat)
        assertTrue(z > Nerve.zone(Nerve.Act.EXPLOIT, p, gun) && z > Nerve.zone(Nerve.Act.DEGRADE, p, bat) && Nerve.zone(Nerve.Act.DEGRADE, p, bat) > Nerve.zone(Nerve.Act.ENSLAVE, p, bat))
        assertTrue(Nerve.zone(Nerve.Act.EXPLOIT, p, kid) > z)
        val q = Player("q"); q.gain(1_000_000); while (q.raise(Stat.INTELLECT)) {}
        assertTrue(Nerve.zone(Nerve.Act.EXPLOIT, q, bat) > z); assertTrue(Nerve.zone(Nerve.Act.ENSLAVE, q, kid) <= Nerve.MAX); assertTrue(Nerve.zone(Nerve.Act.ENSLAVE, p, gun) >= Nerve.MIN)
        assertEquals(0f, Nerve.marker(0f)); assertEquals(1f, Nerve.marker(Nerve.SWEEP), 0.001f); assertEquals(0.5f, Nerve.marker(Nerve.SWEEP * 1.5f), 0.001f)
        assertTrue(Nerve.hit(0.5f, 0.4f, 0.2f) && !Nerve.hit(0.7f, 0.4f, 0.2f)); assertTrue(Nerve.perfect(0.5f, 0.4f, 0.2f) && !Nerve.perfect(0.42f, 0.4f, 0.2f)); assertTrue(Nerve.over(Nerve.SWEEP * Nerve.SWEEPS) && !Nerve.over(1f))
        // the outcome can be decided from outside
        val bands = Bands(); val b = bands.family(3) { Triple(listOf(Survivor("a", true, Arms.BAT, 4)), listOf(Items.herb), 0) }!!
        assertNull(bands.degrade(b, kotlin.random.Random(1), Inventory(), resist = true))
        assertEquals(2, bands.exploit(b, kotlin.random.Random(1), Inventory(), p, resist = false, bonus = true)!!.given.size)
        // what was taken is eaten and rested on: stamina three quarters higher until the next morning
        val gx = Game(true); val me = gx.player; val st = me.stat(Stat.STAMINA); val hp = me.maxHealth
        val e = gx.neighborhood.bands.family(5) { Triple(listOf(Survivor("e", true, Arms.BAT, 4)), listOf(Items.herb), 0) }!!
        gx.neighborhood.bands.exploit(e, kotlin.random.Random(1), gx.inventory, me, resist = false)
        assertEquals(st + (st * Survivors.EXPLOIT_STAMINA).toInt(), me.stat(Stat.STAMINA)); assertTrue(me.maxHealth > hp)
        gx.newDay(kotlin.random.Random(2)); assertEquals(st, me.stat(Stat.STAMINA)); assertTrue(me.health <= me.maxHealth)
        val c = bands.family(4) { Triple(listOf(Survivor("a", true, Arms.BAT, 4)), listOf(Items.herb), 0) }!!
        assertTrue(bands.capture(c, cowed = true)); assertNull(bands.revolt(always))
    }

    @Test fun somebodyAlongFightsToo() {
        var won = 0; var hurt = 0; var helped = 0
        for (seed in 0 until 200) {
            val p = Player("t"); val a = Player("JILL", Growth.of("jill")); val inv = Inventory().apply { add(Items.knife); toggleEquip(0) }
            val b = Battle(p, inv, listOf(Enemy(ZombieKind.WALKER, "m", "Walker"), Enemy(ZombieKind.WALKER, "n", "Walker")), Random(seed), ally = a)
            val all = ArrayList(b.start()); var n = 0
            while (b.state == BattleState.COMMAND && n++ < 60) all += b.attack(b.living[0])
            if (b.state == BattleState.WON) won++
            if (a.health < a.maxHealth) hurt++
            if (all.any { it.actor == Battle.ALLY && it.type == BattleEvent.Type.HIT }) helped++
            if (b.state == BattleState.WON && a.health > 0) assertEquals(b.xp / 2, a.xp)
            assertTrue(all.all { it.allyHp in 0..a.maxHealth })
        }
        assertTrue(won > 180 && helped > 190 && hurt in 100..199, "$won $helped $hurt")
    }

    @Test fun theDaysTheCampAndTheDead() {
        val g = Game(true); val bands = g.neighborhood.bands
        g.party[2].health = 10; g.stash.clear(); g.stash.add(Items.herb)
        assertTrue(g.newDay(never).isEmpty()); assertEquals(2, g.camp.day); assertEquals(30, g.party[2].health); assertTrue(g.stash.isEmpty())   // six eat one thing
        assertTrue(g.newDay(never).any { it.contains("not enough") }); assertEquals(40, g.party[2].health); assertTrue(g.camp.hungry); assertEquals(2f, g.revoltHeat)
        // something happens on a quarter of the days or so
        var events = 0; repeat(400) { g.stash.add(Items.herb); if (g.newDay(Random(it)).isNotEmpty()) events++ }
        assertTrue(events in 60..140, "$events")
        // building takes parts; the workshop opens recipes
        g.stash.clear(); assertTrue(!g.camp.build(Upgrade.WORKSHOP, g.stash)); repeat(2) { g.stash.add(Items.antiseptic) }
        val inv = g.inventory; for (i in inv.slots.indices) inv.remove(i); inv.add(Items.herb); inv.add(ItemCatalog.get("red_herb")!!)
        assertNull(inv.combine(0, 1)); assertTrue(g.camp.build(Upgrade.WORKSHOP, g.stash)); assertTrue(g.stash.isEmpty()); assertEquals(4, g.camp.cost(Upgrade.WORKSHOP))
        assertEquals("first_aid_spray", inv.combine(0, 1)!!.id)
        // jobs and barricades make raids rarer; reputation follows how people are treated
        val b = bands.family(1) { Triple(listOf(Survivor("a", true, Arms.BAT, 4)), listOf(Items.herb), 0) }!!
        b.sour(100); assertTrue(bands.recruit(b)); assertEquals(55, bands.reputation); assertEquals(1f, g.raidEase)
        assertEquals(Job.GUARD, g.camp.cycle(b)); assertEquals(0.7f, g.raidEase, 0.001f)
        assertEquals(Job.SCAVENGER, g.camp.cycle(b)); g.stash.clear(); g.stash.add(Items.herb); g.stash.add(Items.herb)
        assertTrue(g.newDay(always).any { it.startsWith("The scavengers") })
        val c = bands.family(2) { Triple(listOf(Survivor("a", true, Arms.BAT, 4)), listOf(Items.herb), 0) }!!
        bands.capture(c); assertEquals(55, bands.reputation)   // nobody left free to tell of it
        val p = Player("t"); assertTrue(Nerve.zone(Nerve.Act.EXPLOIT, p, c.adults, 10) > Nerve.zone(Nerve.Act.EXPLOIT, p, c.adults, 50))
        // the dead stay dead when that is asked for, and somebody from the base steps up
        g.permadeath = true; g.lead(g.party[0], g.party[1]); val leon = g.party[0]; val jill = g.party[1]
        jill.health = 0; g.aftermath(); assertTrue(jill !in g.party && g.companion == null); assertEquals(6, g.party.size); assertTrue(bands.residents.isEmpty())
        g.collapse(); assertTrue(leon !in g.party); assertEquals(5, g.party.size); assertSame(g.party[0], g.player); assertTrue(g.notices.size >= 3)
        repeat(5) { g.collapse() }; assertEquals(6, g.party.size); assertEquals(1, g.camp.day); assertTrue(g.notices.last().contains("starts again"))
    }
}

class GoalsTest {
    private fun hood() = Neighborhood.parse(java.io.File("../app/src/main/assets/map/houses.json").readText(), null, 42L)
    private val dots = HouseVisit.parseDots(java.io.File("../app/src/main/assets/house_rooms/dots.json").readText())

    @org.junit.jupiter.api.Test fun theDayHasFourSectionsAndEndsInSleep() {
        val g = Game(true); val eq = { a: Any?, b: Any? -> org.junit.jupiter.api.Assertions.assertEquals(a, b) }
        eq(Hour.MORNING, g.camp.hour); org.junit.jupiter.api.Assertions.assertTrue(g.nap()); eq(Hour.AFTERNOON, g.camp.hour)
        g.stash.add(Items.herb); g.stash.add(Items.herb); org.junit.jupiter.api.Assertions.assertTrue(g.cook()); eq(Hour.NIGHT, g.camp.hour)
        org.junit.jupiter.api.Assertions.assertFalse(g.cook())                       // one meal a day
        org.junit.jupiter.api.Assertions.assertTrue(g.spend()); eq(Hour.MIDNIGHT, g.camp.hour)
        // at midnight there is nothing left but bed, and it is a short night
        org.junit.jupiter.api.Assertions.assertFalse(g.canAct); org.junit.jupiter.api.Assertions.assertFalse(g.nap()); org.junit.jupiter.api.Assertions.assertFalse(g.build(Upgrade.BARRICADES))
        g.party[2].health = 10
        val told = g.newDay(object : kotlin.random.Random() { override fun nextBits(bitCount: Int) = 0; override fun nextFloat() = 0.99f })
        org.junit.jupiter.api.Assertions.assertTrue(told.any { it.contains("short night") }); eq(Hour.MORNING, g.camp.hour); eq(2, g.camp.day)
        eq(10 + Game.REST / 2 + Game.MEAL, g.party[2].health)
    }

    @org.junit.jupiter.api.Test fun theDeadLieThreeDaysAndThenTheRoomIsOpenAgain() {
        val n = hood()
        val h = n.houses.first { !it.base }; val v = HouseVisit.of(n, h, dots, listOf("z1", "z2"))!!
        val room = v.room.roomId; val state = v.room.art.condition
        val list = n.zombies(h, room, state, listOf("z1", "z2")); list.clear(); list.add("z1")
        v.fell("z1", false, 0, 1f, 2f, 5); v.killed("z1")
        org.junit.jupiter.api.Assertions.assertEquals(1, v.bodies.size); org.junit.jupiter.api.Assertions.assertTrue(v.zombies.isEmpty())
        // nothing moves in while they lie there
        repeat(200) { org.junit.jupiter.api.Assertions.assertFalse(n.refill(h, room, state, listOf("z1"), kotlin.random.Random(it))) }
        n.dawn(7); org.junit.jupiter.api.Assertions.assertEquals(1, v.bodies.size)
        n.dawn(8); org.junit.jupiter.api.Assertions.assertTrue(v.bodies.isEmpty())
        // gone, and the room is rolled again from scratch somewhere along the line
        org.junit.jupiter.api.Assertions.assertTrue(n.zombies(h, room, state, listOf("z1", "z2")) !== list)
    }

    @org.junit.jupiter.api.Test fun objectivesLocksNoiseAndTheJournal() {
        val g = Game(true); val n = hood(); g.neighborhood = n
        val with = n.houses.filter { n.quest(it) != null }
        org.junit.jupiter.api.Assertions.assertTrue(with.size in 1 until n.houses.size, "some houses have something to do")
        // a keepsake is in one of the things of the house, and finding it pays
        var found = 0; var locks = 0; var things = 0
        for (h in n.houses) {
            val v = HouseVisit.of(n, h, dots, listOf("z1", "z2")) ?: continue
            val q = v.quest
            repeat(v.rooms.size) {
                for (f in v.room.fixtures) {
                    things++
                    if (v.locked(f)) { locks++; val before = v.contents(f).size; v.unlock(f, g); org.junit.jupiter.api.Assertions.assertEquals(before + 1, v.contents(f).size); org.junit.jupiter.api.Assertions.assertFalse(v.locked(f)) }
                    val said = v.open(f, g); if (said.any { it.startsWith("Objective done") }) found++
                    org.junit.jupiter.api.Assertions.assertTrue(v.open(f, g).isEmpty(), "told once")
                }
                v.step(1)
            }
            if (q == Quest.HEIRLOOM) org.junit.jupiter.api.Assertions.assertNull(v.quest, "house ${h.id} keepsake found")
        }
        org.junit.jupiter.api.Assertions.assertTrue(found > 0); org.junit.jupiter.api.Assertions.assertEquals(found, g.record.objectives)
        org.junit.jupiter.api.Assertions.assertTrue(locks in 1 until things / 2, "$locks of $things locked")
        org.junit.jupiter.api.Assertions.assertEquals(locks, g.record.locks); org.junit.jupiter.api.Assertions.assertEquals(things, g.record.searched)
        org.junit.jupiter.api.Assertions.assertTrue(Feat.RUMMAGER in g.record.feats); org.junit.jupiter.api.Assertions.assertTrue(g.notices.any { it.startsWith("Feat: ") })
        // noise: enough of it brings one more in, and quiet drains it
        val v = n.houses.firstNotNullOf { HouseVisit.of(n, it, dots, listOf("z1")) }
        val before = v.zombies.size; var came = false; repeat(9) { came = v.din(HouseVisit.SEARCH) || came }
        org.junit.jupiter.api.Assertions.assertTrue(came); org.junit.jupiter.api.Assertions.assertEquals(before + 1, v.zombies.size)
        v.hush(1000f); org.junit.jupiter.api.Assertions.assertEquals(0f, v.noise)
        // curios: every one can be found, and a full set leaves its reward in the stash
        val g2 = Game(true); val stash = g2.stash.size; var k = 0L
        while (g2.record.curios.size < Curios.all.size && k < 10_000) Curios.find(kotlin.random.Random(k++), g2, 1f)
        org.junit.jupiter.api.Assertions.assertEquals(Curios.all.size, g2.record.curios.size); org.junit.jupiter.api.Assertions.assertEquals(stash + Curios.sets.size, g2.stash.size)
        g2.feats(); org.junit.jupiter.api.Assertions.assertTrue(Feat.COLLECTOR in g2.record.feats)
        // the road: now and then a line, never without one when it is certain
        org.junit.jupiter.api.Assertions.assertNull(Road.event(kotlin.random.Random(1), g2, 0f))
        for (s in 0L until 30L) org.junit.jupiter.api.Assertions.assertTrue(Road.event(kotlin.random.Random(s), g2, 1f)!!.startsWith("On the road"))
        // a won fight counts its dead
        val b = g2.fight(listOf(Zombies.enemy(ZombieKind.values()[0], "z", 0))); while (b.state == BattleState.COMMAND) { b.attack(0, 2); b.waitTurn() }
        if (b.state == BattleState.WON) { org.junit.jupiter.api.Assertions.assertEquals(1, g2.record.kills); org.junit.jupiter.api.Assertions.assertTrue(g2.record.perfect > 0) }
    }
}
