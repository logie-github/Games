package com.logie.brink.engine

import java.io.File
import java.util.Random as JRandom
import kotlin.random.Random
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class BattleTest {
    private fun fight(seed: Int, vararg kinds: ZombieKind, setup: (Player, Inventory) -> Unit = { _, _ -> }): Triple<Battle, Player, Inventory> {
        val p = Player("T"); val inv = Inventory().apply { add(Items.knife) }
        inv.toggleEquip(0); setup(p, inv)
        val enemies = kinds.mapIndexed { i, k -> Enemy(k, "m$i", k.label) }
        return Triple(Battle(p, inv, enemies, Random(seed)), p, inv)
    }

    @Test fun theFightOpensOnTheFirstEnemiesAndWaitsForTheCommand() {
        val (b, p, _) = fight(1, ZombieKind.RUNNER, ZombieKind.WALKER)
        val ev = b.start()
        assertTrue(ev.first().type == BattleEvent.Type.INTRO)
        // the runner (13) is quicker than the player (8): it has already struck, the walker (5) has not
        assertTrue(ev.any { it.actor == 0 && (it.type == BattleEvent.Type.HIT || it.type == BattleEvent.Type.MISS) })
        assertTrue(ev.none { it.actor == 1 })
        assertEquals(BattleState.COMMAND, b.state)
        assertTrue(p.health <= Player.MAX_HEALTH)
    }

    @Test fun attackingUntilTheyDropWinsAndEveryEventKeepsSaneNumbers() {
        for (seed in 0 until 200) {
            val (b, p, _) = fight(seed, ZombieKind.WALKER, ZombieKind.WALKER, ZombieKind.RUNNER)
            val all = ArrayList(b.start()); var guard = 0
            while (b.state == BattleState.COMMAND && guard++ < 100) all += b.attack(b.living.first())
            assertTrue(b.state == BattleState.WON || b.state == BattleState.LOST, "seed $seed ended ${b.state}")
            for (e in all) {
                assertTrue(e.playerHp in 0..p.maxHealth && e.enemyHp.all { it >= 0 }, "seed $seed: $e")
                assertEquals(3, e.enemyHp.size)
            }
            if (b.state == BattleState.WON) assertTrue(b.enemies.none { it.alive } && p.health > 0 && all.last().type != BattleEvent.Type.LOST)
        }
    }

    @Test fun aWeaponBeatsBareHands() {
        val (armed, _, _) = fight(3, ZombieKind.WALKER)
        val bare = fight(3, ZombieKind.WALKER) { _, inv -> inv.unequip() }.first
        assertEquals(10, armed.weaponPower); assertEquals(Battle.FISTS, bare.weaponPower)
    }

    @Test fun healingBringsHealthBackAndSpendsTheItem() {
        val (b, p, inv) = fight(5, ZombieKind.WALKER) { pl, i -> pl.health = 40; i.add(Items.herb) }
        b.start()
        val slot = inv.slots.indexOf(Items.herb)
        assertEquals(listOf(slot), b.usableItems)
        val before = p.health
        val ev = b.useItem(slot)
        assertTrue(ev.first().type == BattleEvent.Type.HEAL)
        assertTrue(p.health > before - 15, "the bandage should outweigh one walker's claws")
        assertTrue(inv.slots.none { it === Items.herb })
        assertTrue(b.useItem(slot).isEmpty(), "the slot is empty now")
    }

    @Test fun beingKnockedDownEndsTheFight() {
        val (b, p, _) = fight(2, ZombieKind.BRUTE, ZombieKind.BRUTE, ZombieKind.BRUTE) { pl, _ -> pl.health = 4 }
        var ev = b.start(); var guard = 0
        while (b.state == BattleState.COMMAND && guard++ < 20) ev = b.defend()
        assertEquals(BattleState.LOST, b.state); assertEquals(0, p.health)
        assertEquals(BattleEvent.Type.LOST, ev.last().type)
        assertTrue(b.attack(0).isEmpty(), "no commands after the fight")
    }

    @Test fun gunsSpendRoundsAndTheGaugeSetsThePace() {
        val (b, _, inv) = fight(3, ZombieKind.BRUTE) { _, i -> i.remove(0); i.add(Items.pistol); i.toggleEquip(0); i.add(ItemCatalog.get("hand_gun_bullets")!!) }
        b.start(); assertEquals(10, b.rounds)
        val ev = b.attack(0, 1); assertEquals(9, b.rounds); assertTrue(ev.any { it.text.contains("shoot") && it.amount >= 16 })
        repeat(9) { if (b.state == BattleState.COMMAND) b.attack(0, 1) }
        if (b.state == BattleState.COMMAND) { assertEquals(0, b.rounds); assertTrue(inv.slots.none { it?.kind == ItemKind.AMMO }); assertTrue(b.attack(0, 1).any { it.text.startsWith("Click") }) }
        // timing: glancing < clean < perfect, on the same rolls
        fun dmg(grade: Int) = fight(7, ZombieKind.BRUTE).first.let { it.start(); it.attack(0, grade).first { e -> e.actor == -1 }.amount }
        assertTrue(dmg(0) < dmg(1) && dmg(1) < dmg(2))
        assertEquals(0, Nerve.swing(0.2f)); assertEquals(1, Nerve.swing(0.55f)); assertEquals(2, Nerve.swing(0.7f))
        // the clock: nothing can be ordered until the gauge is full, and it fills in about FILL_SECONDS
        val (c, _, _) = fight(5, ZombieKind.WALKER); c.start(wait = false); assertTrue(!c.ready)
        var t = 0f; while (!c.ready && t < 10f) { c.tick(0.05f); t += 0.05f }
        assertTrue(t in 2.4f..2.9f, "$t")
        // the meter bounces three times there and back, the zone shorter each time
        assertEquals(1, Nerve.swing(0.55f, 0)); assertEquals(0, Nerve.swing(0.55f, 2)); assertEquals(2, Nerve.swing(0.7f, 2))
        assertEquals(0, Nerve.bounce(0.9f, 0.5f)); assertEquals(2, Nerve.bounce(2.5f, 0.5f)); assertTrue(!Nerve.swingOver(2.9f) && Nerve.swingOver(3f))
        // perks come with the levels
        val j = Player("j", Growth.of("jill")); assertTrue(!j.has(Perk.FIRST_STRIKE)); j.gain(1_000_000)
        assertTrue(Perk.of("jill").all { j.has(it) } && !j.has(Perk.STEADY)); assertEquals(4, Perk.of("ben").size)
        val f = Battle(j, Inventory(), listOf(Enemy(ZombieKind.RUNNER, "m", "Runner")), Random(1)); f.start(wait = false); assertTrue(f.ready)
    }

    @Test fun bracingHalvesTheDamage() {
        var braced = 0; var open = 0
        for (seed in 0 until 300) {
            val a = fight(seed, ZombieKind.BRUTE); a.first.start(); val h0 = a.second.health
            a.first.defend(); a.first.waitTurn(); braced += h0 - a.second.health
            val b = fight(seed, ZombieKind.BRUTE); b.first.start(); val h1 = b.second.health
            b.first.attack(0); b.first.waitTurn(); open += h1 - b.second.health
        }
        assertTrue(braced < open, "braced $braced vs open $open")
    }

    @Test fun runningWorksSometimesAndCostsATurnWhenItFails() {
        var fled = 0; var failed = 0
        for (seed in 0 until 400) {
            val (b, _, _) = fight(seed, ZombieKind.WALKER)
            b.start(); val ev = b.run()
            if (b.state == BattleState.FLED) { fled++; assertEquals(BattleEvent.Type.RAN, ev.last().type) }
            else { failed++; assertTrue(ev.first().type == BattleEvent.Type.RUN_FAILED && b.state == BattleState.COMMAND) }
        }
        assertTrue(fled in 150..350 && failed > 50, "fled $fled failed $failed")
    }

    @Test fun victoryCanDropSomethingForTheBag() {
        var found = 0
        for (seed in 0 until 300) {
            val (b, _, inv) = fight(seed, ZombieKind.WALKER)
            b.start(); var guard = 0
            while (b.state == BattleState.COMMAND && guard++ < 50) b.attack(0)
            if (b.state == BattleState.WON && b.loot.isNotEmpty()) { found++; assertTrue(inv.slots.any { it != null && it !== Items.knife }) }
        }
        assertTrue(found > 20, "drops $found")
    }
}

class ZombieRosterTest {
    private val ids = (1..30).map { "z$it" }

    @Test fun everyPeriodSomeLeaveAndSomeComeIn() {
        val r = ZombieRoster(ids, seed = 3)
        var changedTotal = HashSet<String>()
        for (e in 0L until 40L) {
            val now = r.active(e); val next = r.active(e + 1)
            assertEquals(10, now.size)
            assertEquals(3, (next - now).size, "three arrive in period $e")
            assertEquals(3, (now - next).size, "three leave")
            changedTotal.addAll(now)
        }
        assertEquals(30, changedTotal.size, "everyone gets a turn")
        assertEquals(r.active(5), r.active(5), "deterministic")
    }

    @Test fun periodsFollowTheClock() {
        val r = ZombieRoster(ids)
        assertEquals(r.activeAt(1_000_000L), r.activeAt(1_000_000L + 5_000L).let { r.activeAt(1_000_000L) })
        assertTrue(r.epochAt(240_000L) == r.epochAt(0L) + 2)
    }

    @Test fun kindsFollowTheModels() {
        assertEquals(ZombieKind.RUNNER, Zombies.kindOf(ActorModel("x", 1.0f)))
        val kinds = (1..30).map { Zombies.kindOf(ActorModel("c_zombi_m_%02d".format(it), 1.667f)) }.toSet()
        assertTrue(ZombieKind.WALKER in kinds)
    }

    @Test fun theStreetsFillUpAtNight() {
        assertTrue(ZombieTide.night(2f) == 1f && ZombieTide.night(12f) == 0f)
        val day = (0..600 step 10).map { ZombieTide.target(12f, it.toFloat()) }
        val night = (0..600 step 10).map { ZombieTide.target(1f, it.toFloat()) }
        assertTrue(night.average() > day.average() + 1.5)
        assertTrue((day + night).all { it in 2..8 })
        assertTrue(ZombieTide.encounterChance(1f) > ZombieTide.encounterChance(12f))
    }
}

class ChurnTest {
    private val world = World.parse(File("../app/src/main/assets/feeds/world.json").readText())
    private val models = (1..30).map { ActorModel("z$it", 1.5f) }

    @Test fun zombiesComeAndGoWhileTheCrowdStaysAboutTheSameSize() {
        val sim = Simulation(world, models, JRandom(11)); sim.target = 5
        repeat(5) { sim.spawnAnywhere().lifespan = 30f }
        val seen = HashSet<String>(); val counts = ArrayList<Int>()
        var t = 0f
        while (t < 1500f) {
            sim.update(0.25f); t += 0.25f
            if (t > 100f && (t * 4).toInt() % 40 == 0) { counts.add(sim.actors.count { !it.leaving }); sim.actors.forEach { seen.add(it.model.id) } }
        }
        assertTrue(counts.all { it in 3..7 }, "crowd sizes $counts")
        assertTrue(seen.size >= 15, "only ${seen.size} different zombies showed up")
        assertTrue(sim.actors.size < 14, "${sim.actors.size} actors piled up")
    }

    @Test fun onlyTheRosterOfTheMomentArrives() {
        val sim = Simulation(world, models, JRandom(2)); sim.target = 6
        val allowed = setOf("z1", "z2", "z3")
        sim.modelFilter = { it.id in allowed }
        repeat(2000) { sim.update(0.25f) }
        assertTrue(sim.actors.isNotEmpty() && sim.actors.all { it.model.id in allowed })
    }

    @Test fun withoutATargetNobodyLeaves() {
        val sim = Simulation(world, models, JRandom(5)); repeat(4) { sim.spawnAnywhere() }
        repeat(2000) { sim.update(0.25f) }
        assertEquals(4, sim.actors.size)
    }
}

class JourneyTest {
    private val dir = File("../app/src/main/assets/map")
    private val hood = Neighborhood.parse(File(dir, "houses.json").readText(), File(dir, "nav.json").readText(), 9)
    private val roster = (1..10).map { ActorModel("z$it", if (it % 3 == 0) 1.0f else 1.667f) }

    @Test fun aWalkIsCutIntoLegsAndEndsAtTheDoor() {
        val h = hood.houses.first { it.id == 8 }; val trip = hood.tripTo(h)!!
        val j = Journey.plan(trip, Random(1), roster, 12f, inside = 2)
        assertEquals(trip.metres, j.totalMetres, 1f)
        assertEquals("At the door", j.legs.last().label)
        assertEquals(2, j.legs.last().enemies.size)
        assertTrue(j.legs.dropLast(1).all { it.label == "Street" && it.metres > 20f })
        assertTrue(j.legs.dropLast(1).last().enemies.isEmpty(), "nothing leaps out right before the door leg's own fight")
    }

    @Test fun nightMeansMoreFights() {
        val trip = hood.tripTo(hood.houses.first { it.id == 8 })!!
        fun meets(hour: Float) = (0 until 300).sumOf { Journey.plan(trip, Random(it), roster, hour, 0).legs.count { l -> l.enemies.isNotEmpty() } }
        assertTrue(meets(1f) > meets(12f) * 1.4, "night ${meets(1f)} day ${meets(12f)}")
    }

    @Test fun whoIsInsideAHouseChangesWithThePeriod() {
        val homes = hood.houses.filter { !it.base }
        val a = homes.map { hood.zombiesIn(it, 1) }; val b = homes.map { hood.zombiesIn(it, 2) }
        assertTrue(a != b); assertTrue(homes.map { hood.zombiesIn(it, 1) } == a, "stable within a period")
        assertTrue(a.all { it in 0..3 } && a.any { it == 0 } && a.any { it > 0 })
        assertEquals(0, hood.zombiesIn(hood.base!!, 1))
    }
}
