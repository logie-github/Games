package com.logie.brink.engine

import java.io.File
import kotlin.random.Random
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class SuppliesTest {
    private val low = object : Random() { override fun nextBits(bitCount: Int) = 0 }
    private val high = object : Random() { override fun nextBits(bitCount: Int) = 0; override fun nextFloat() = 0.99f }
    private val bullets = ItemCatalog.get("hand_gun_bullets")!!
    private val part = ItemCatalog.all.first { it.kind == ItemKind.PART }
    private val dots = HouseVisit.parseDots(File("../app/src/main/assets/house_rooms/dots.json").readText())
    private fun hood(seed: Long = 42L) = Neighborhood.parse(File("../app/src/main/assets/map/houses.json").readText(), null, seed)
    /** Leon alone, with the weather and the rest of the extremes off, and nothing in the stash. */
    private fun solo(): Game = Game().also { it.extremes = false; it.stash.clear() }
    private fun raiders(g: Game, n: Int = 2, arms: Arms = Arms.BAT) = Band(900, List(n) { Survivor("a", true, arms, it) }, ArrayList()).also { it.mood = Mood.HOSTILE; g.neighborhood.bands.roaming.add(it) }

    @Test fun foodIsEatenAPortionAPersonADayAndMedicineIsNot() {
        val g = solo(); g.stash.add(Supplies.tin); g.stash.add(Items.herb)
        // one person, one portion: the tin is opened and half of it kept
        assertEquals(2, g.supplies.portions(g.stash)); assertEquals(2, g.supplies.days(g.stash, 1))
        g.newDay(high); assertFalse(g.camp.hungry); assertEquals(1, g.supplies.open); assertTrue(g.stash.none { it.kind == ItemKind.FOOD })
        g.newDay(high); assertFalse(g.camp.hungry); assertEquals(0, g.supplies.open)
        // with the food gone the herb is not eaten: medicine is medicine
        g.newDay(high); assertTrue(g.camp.hungry); assertTrue(Items.herb in g.stash)
        // three people need three portions: two items, and one portion over
        val t = solo(); t.join(t.strangers[0]); t.join(t.strangers[0]); repeat(2) { t.stash.add(Supplies.dried) }
        t.newDay(high); assertFalse(t.camp.hungry); assertEquals(1, t.supplies.open); assertTrue(t.stash.isEmpty())
        // a cooked meal takes one item and puts three portions on the table
        val c = solo(); c.join(c.strangers[0]); c.join(c.strangers[0]); c.stash.add(Supplies.tin); c.stash.add(Items.herb)
        assertTrue(c.cook()); assertTrue(Items.herb in c.stash); c.newDay(high); assertFalse(c.camp.hungry)
        assertFalse(solo().also { it.stash.add(Items.herb) }.cook())
        // the full-party game keeps the old rule: one thing feeds six, food before medicine
        val f = Game(true); f.stash.clear(); f.stash.add(Items.herb); f.stash.add(Supplies.tin)
        f.newDay(high); assertFalse(f.camp.hungry); assertEquals(listOf(Items.herb), f.stash.toList())
        // the solo game starts with food and batteries in the stash; the readout can count them apart
        val s = Game().stash
        assertTrue(s.count { it.kind == ItemKind.FOOD } == 2 && s.count { it.kind == ItemKind.HEAL } == 3 && Supplies.batteries in s)
    }

    @Test fun hungerWeakensThenHurtsAndTheUnfedHoldItAgainstYou() {
        val g = solo(); val jill = g.join(g.strangers[0])!!; val leon = g.player
        val str = leon.stat(Stat.STRENGTH); val agi = leon.stat(Stat.AGILITY); val wit = leon.stat(Stat.INTELLECT)
        leon.health = 50; jill.health = 50
        // the first hungry night: slower and weaker, health untouched by it (the night's rest still comes)
        assertTrue(g.newDay(high).any { it.contains("not enough to eat") })
        assertEquals(1, g.supplies.hunger); assertEquals(str - Supplies.WEAK, leon.stat(Stat.STRENGTH)); assertEquals(agi - Supplies.WEAK, leon.stat(Stat.AGILITY)); assertEquals(wit, leon.stat(Stat.INTELLECT))
        assertEquals(50 + Game.REST, leon.health); assertEquals(Morals.APPROVAL - Supplies.UNFED, jill.approval); assertEquals(Morals.APPROVAL, leon.approval)
        // the second: weaker still, and it comes off health, but a night's rest is still worth more than it costs
        g.newDay(high)
        assertEquals(str - Supplies.STARVED, leon.stat(Stat.STRENGTH)); assertEquals(50 + 2 * Game.REST - Supplies.STARVE, leon.health); assertEquals(Morals.APPROVAL - 2 * Supplies.UNFED, jill.approval)
        // hunger alone never kills
        leon.health = 1; repeat(3) { g.newDay(high) }; assertTrue(leon in g.party && leon.health >= 1)
        // fed, it passes at once
        g.stash.add(Supplies.tin); assertTrue(g.newDay(high).any { it.startsWith("Everybody ate") })
        assertEquals(0, g.supplies.hunger); assertEquals(str, leon.stat(Stat.STRENGTH)); assertEquals(agi, leon.stat(Stat.AGILITY))
    }

    @Test fun ammunitionIsRareAndKitchensHoldFood() {
        val rnd = Random(5)
        fun share(name: String, state: RoomState = RoomState.TIDY, of: (ItemType) -> Boolean): Double { val all = List(4000) { Loot.roll(rnd, name, state) }.flatten(); return all.count(of) / all.size.toDouble() }
        val ammo = { i: ItemType -> i.kind == ItemKind.AMMO }
        for (name in listOf("Drawer", "Dresser", "Box", "Fridge", "Toolbox")) assertTrue(share(name, of = ammo) < 0.15, name)
        assertTrue(share("Dresser", RoomState.BLOODY, ammo) < 0.22); assertTrue(share("Medicine Cabinet", of = ammo) == 0.0)
        // food is where food was kept, tools and materials where tools were, batteries in drawers
        for (name in listOf("Fridge", "Pantry", "Oven", "Chest Freezer", "Open Cupboard")) assertTrue(share(name) { it.kind == ItemKind.FOOD } > 0.7, name)
        assertTrue(share("Toolbox") { it.kind == ItemKind.PART || it.kind == ItemKind.TOOL || (Holdings.adds(it)[BaseStat.TOOLS] ?: 0) > 0 } > 0.6)
        assertTrue(share("Drawer") { it === Supplies.batteries } > 0.1)
        // across a whole neighbourhood: plenty of food, rounds scarce but there, and enough of them to keep a gun fed
        val n = hood(); val found = ArrayList<ItemType>()
        for (h in n.houses) { val v = HouseVisit.of(n, h, dots) ?: continue
            repeat(v.rooms.size) { for (f in v.room.fixtures) found += v.contents(f); v.step(1) } }
        val food = found.count { it.kind == ItemKind.FOOD }; val rounds = found.count(ammo); val guns = found.count { Items.gun(it) != null }
        assertTrue(rounds in 1 until found.size / 10, "$rounds of ${found.size}"); assertTrue(food > 3 * rounds, "$food food, $rounds ammo")
        assertTrue(guns in 1..rounds, "$guns guns, $rounds ammo")
        assertTrue(found.any { it === Supplies.batteries })
        // what the people at the base make and scavenge is mostly not ammunition either
        assertTrue(List(2000) { Survivors.made(rnd) }.count(ammo) < 150)
    }

    @Test fun restHealsWithoutMedicineAndMedicineIsFaster() {
        val g = solo(); val p = g.player; g.stash.add(Supplies.tin)
        // a nap: a little health and a day off a wound, for nothing
        p.health = 30; p.wound(Wound.SPRAIN)
        assertTrue(g.nap()); assertEquals(30 + Game.NAP, p.health); assertEquals(Wound.DAYS - Supplies.NAP_MEND, p.wounds[Wound.SPRAIN])
        // medicine does three days of mending at once, and more health
        g.stash.add(Items.herb); val before = p.health
        assertTrue(g.treat()); assertEquals(Wound.DAYS - Supplies.NAP_MEND - Game.TREAT_DAYS, p.wounds[Wound.SPRAIN]); assertTrue(p.health - before > Game.NAP)
        // a night's rest is never worth less than the floor, however late and cold
        val c = solo(); c.stash.add(Supplies.tin); c.camp.fire = false; c.player.health = 10
        c.spend(); c.spend(); c.spend(); assertFalse(c.canAct)
        c.outlook = Outlook(Rain.CLEAR, Dead.FEW, false, cold = true); c.newDay(high)
        assertEquals(10 + Supplies.REST_FLOOR, c.player.health)
        // alone, hurt and with no medicine at all, a few fed days put Leon back on his feet
        val s = solo(); s.player.health = 5; repeat(3) { s.stash.add(Supplies.tin) }
        repeat(5) { s.newDay(high) }; assertEquals(s.player.maxHealth, s.player.health)
    }

    private fun visit(g: Game, pick: (HouseVisit) -> Boolean = { true }): HouseVisit {
        val n = g.neighborhood
        return n.houses.mapNotNull { HouseVisit.of(n, it, dots, listOf("z1", "z2")) }.first { v -> v.rooms.any { it.fixtures.size >= 2 } && pick(v) }
            .also { v -> while (v.room.fixtures.size < 2) v.step(1) }
    }
    private fun bright(g: Game) = visit(g) { !HouseClock.shuttered(g.neighborhood.seed, it.house.id) }

    @Test fun theHouseClockRunsAndOverstayingBringsTrouble() {
        val g = solo(); g.neighborhood = hood(); val v = bright(g); val f = v.room.fixtures[0]
        var dead = 0; var people = 0
        val clock = HouseClock(g, v, listOf("a", "b"), low).also { it.onDead = { dead++ }; it.onPeople = { people++ } }
        assertFalse(clock.dark); assertTrue(clock.lit)
        clock.search(f); assertEquals(1, clock.ticks); clock.moved(); clock.lock(false); assertEquals(3, clock.ticks); clock.fought(); assertEquals(5, clock.ticks)
        repeat(HouseClock.LIMIT - 5) { clock.moved() }
        assertFalse(clock.over); assertEquals(1f, clock.share); assertEquals(0, dead + people)
        // one tick more is too long: with the worst luck the people of the house walk in, once, and after that the dead
        val had = v.zombies.size
        assertTrue(clock.moved().any { it.contains("too long") }); assertTrue(clock.over)
        assertEquals(1, people); assertNotNull(v.band); assertEquals(v.house.id, v.band!!.houseId)
        clock.moved(); assertEquals(1, people); assertEquals(1, dead); assertEquals(had + 1, v.zombies.size)
        // with better luck nothing comes, however long
        val w = bright(solo().also { it.neighborhood = hood() }); val calm = HouseClock(g, w, listOf("a"), high).also { it.onDead = { dead++ } }
        repeat(HouseClock.LIMIT * 2) { calm.moved() }; assertEquals(1, dead)
    }

    @Test fun aDarkHouseWantsALightAndTheLightWantsBatteries() {
        val g = solo(); g.neighborhood = hood(); g.spend(); g.spend(); assertEquals(Hour.NIGHT, g.camp.hour)
        val v = visit(g) { it.rooms.any { r -> r.fixtures.any { f -> it.also { x -> while (x.room !== r) x.step(1) }.contents(f).size >= 2 } } }
        val f = v.rooms.flatMap { r -> while (v.room !== r) v.step(1); r.fixtures.filter { v.contents(it).size >= 2 } }.first()
        while (f !in v.room.fixtures) v.step(1)
        val n = v.contents(f).size
        // at night with a flashlight: lit, and every tick of the clock is a tick of the battery
        val clock = HouseClock(g, v, rnd = high); assertTrue(clock.dark && clock.torch && clock.lit)
        g.supplies.charge = 2; clock.search(f); assertEquals(1, g.supplies.charge); assertEquals(n, clock.sees(f, n)); assertEquals(1, clock.ticks)
        // it gives out: by feel a search takes two ticks, finds half, and the rest stays in there
        assertTrue(clock.moved().any { it.contains("gives out") }); assertFalse(clock.lit)
        val at = clock.ticks; assertTrue(clock.search(f).any { it.startsWith("Too dark") }); assertEquals(at + 2, clock.ticks)
        assertEquals(n - n / 2, clock.sees(f, n)); assertEquals(n - n / 2 - 1, clock.sees(f, n - 1))
        // hands get cut in the dark
        val hp = g.player.health; HouseClock(g, v, rnd = low).search(f); assertEquals(hp - HouseClock.CUT, g.player.health)
        // a set of batteries in the bag goes in by itself, and then everything in there can be seen
        assertTrue(g.inventory.add(Supplies.batteries)); assertTrue(clock.lit); assertEquals(Supplies.BATTERY, g.supplies.charge); assertTrue(g.inventory.slots.none { it === Supplies.batteries })
        clock.search(f); assertEquals(n, clock.sees(f, n)); assertEquals(Supplies.BATTERY - 1, g.supplies.charge)
        // with no light in the bag at all it is simply dark; by day none of it matters
        for (i in g.inventory.slots.indices) if (g.inventory.slots[i]?.id in Supplies.torches) g.inventory.remove(i)
        assertFalse(HouseClock(g, v).lit)
        val day = solo().also { it.neighborhood = hood() }; val c = HouseClock(day, bright(day)); val full = day.supplies.charge
        c.moved(); assertEquals(full, day.supplies.charge)
        // one house in five or so is shuttered and dark at any hour
        val shut = (1..2000).count { HouseClock.shuttered(42L, it) }; assertTrue(shut in 300..500, "$shut")
    }

    @Test fun moraleFollowsFoodColdDeathsAndWinsAndLowMoraleCosts() {
        val g = solo(); val s = g.supplies; val jill = g.join(g.strangers[0])!!
        assertEquals(Supplies.MORALE, s.morale); assertEquals("STEADY", s.mood); assertEquals(1f, s.output)
        // a fed night: the drift toward what the house offers, and one for the supper; a cooked meal is worth more
        repeat(2) { g.stash.add(Supplies.tin) }; g.newDay(high); assertEquals(Supplies.MORALE - Supplies.DRIFT + 1, s.morale)
        val fed = s.morale; g.stash.add(Supplies.tin); assertTrue(g.cook()); g.newDay(high); assertEquals(fed - Supplies.DRIFT + 1 + Supplies.HOT, s.morale)
        // what is built is a comfort: the level morale settles at rises with barricades and the infirmary
        s.morale = Supplies.BASE; repeat(2) { g.stash.add(part) }; assertTrue(g.build(Upgrade.BARRICADES)); g.camp.pile = 0; g.camp.breached = false; g.stash.add(Supplies.tin); g.newDay(high)
        assertEquals(Supplies.BASE + Supplies.DRIFT + 1, s.morale)
        // hunger, and a cold night with no fire
        s.morale = 50; g.stash.clear(); g.newDay(high); assertEquals(50 + (if (g.camp.barricades > 0) Supplies.DRIFT else 0) + Supplies.HUNGRY, s.morale)
        g.newDay(high); assertTrue(s.morale < 50 + Supplies.HUNGRY)
        val c = solo(); c.stash.add(Supplies.tin); c.camp.fire = false; c.supplies.morale = Supplies.BASE; c.outlook = Outlook(Rain.CLEAR, Dead.FEW, false, cold = true); c.newDay(high)
        assertEquals(Supplies.BASE + 1 + Supplies.COLD, c.supplies.morale)
        // a death is felt, a fight won a little, raiders driven off more
        s.morale = 60; jill.health = 0; g.lead(g.player, jill); g.aftermath(); assertTrue(jill !in g.party); assertEquals(60 - Supplies.DEATH, s.morale)
        g.fight(listOf(Enemy(ZombieKind.WALKER, "m", "Walker"))).onWin!!.invoke(1, 0); assertEquals(61 - Supplies.DEATH, s.morale)
        Raids.won(g, raiders(g)); assertEquals(61 - Supplies.DEATH + Supplies.DEFENDED, s.morale)
        // low: less gets done, and somebody already unhappy goes sooner; said once, on the way down
        val l = solo(); val claire = l.join(l.strangers[1])!!; l.supplies.morale = Supplies.LOW + 3; claire.approval = Morals.LEAVES + 5
        assertTrue(l.newDay(high).any { it.startsWith("Morale is low") }); assertTrue(l.supplies.low && claire in l.party)
        assertEquals(0.6f, l.supplies.output); assertEquals("LOW", l.supplies.mood); assertEquals(Morals.LEAVES + Supplies.WALKOUT, l.supplies.leaves)
        assertTrue(l.newDay(high).any { it.contains("did not say goodbye") }); assertFalse(claire in l.party)
        // with morale steady the same approval would have kept her
        val k = solo(); val her = k.join(k.strangers[1])!!; her.approval = Morals.LEAVES + 5; k.stash.add(Supplies.tin); k.newDay(high); assertTrue(her in k.party)
        // low morale: scavengers bring in less
        // a fresh house each time, so nothing a household does over the weeks gets into the count
        fun hauls(morale: Int): Int = (0 until 300).count { val x = Game(true); val b = x.neighborhood.bands; val fam = b.wanderers(Random(1), listOf("a"), 1); b.settle(fam)
            while (x.camp.job(fam) != Job.SCAVENGER) x.camp.cycle(fam)
            x.supplies.morale = morale; x.stash.add(Items.herb); x.newDay(Random(it)).any { l -> l.startsWith("The scavengers") } }
        assertTrue(hauls(20) < hauls(60) - 30)
    }

    @Test fun lightWorkCookingMachinesAndShotsTellTheStreet() {
        fun game() = solo().also { repeat(8) { _ -> it.stash.add(part) }; it.stash.add(Supplies.tin); it.stash.add(Supplies.tin) }
        fun leak(g: Game) = g.neighborhood.bands.leak
        // hammering carries at any hour, cooking a little less, a nap not at all
        var g = game(); assertTrue(g.build(Upgrade.BARRICADES)); assertEquals(Din.HAMMER.leak, leak(g))
        assertTrue(g.cook()); assertEquals(Din.HAMMER.leak + Din.COOK.leak, leak(g))
        g = game(); g.nap(); assertEquals(0f, leak(g))
        // at night with the lights on the lit window is one more; with them off it is not
        g = game(); g.spend(); g.spend(); assertTrue(g.build(Upgrade.BARRICADES)); assertEquals(Din.HAMMER.leak + Supplies.LAMP, leak(g))
        g = game(); g.camp.lights = false; g.spend(); g.spend(); assertTrue(g.cook()); assertEquals(Din.COOK.leak, leak(g))
        g = game(); g.spend(); g.spend(); g.player.health = 20; g.stash.add(Items.herb); assertTrue(g.treat()); assertEquals(Supplies.LAMP, leak(g))
        // machines that run all night hum: each level of optics or scanner, on top of the lit house
        fun night(build: Boolean): Float { val x = game(); if (build) assertTrue(x.build(Upgrade.OPTICS)); x.neighborhood.bands.leak = 10f; x.newDay(high); return leak(x) }
        assertEquals(Supplies.HUM, night(true) - night(false), 1e-4f)
        // shots at the base
        g = game(); g.supplies.gunfire(g); assertEquals(Supplies.SHOTS, leak(g))
    }

    @Test fun coveringTracksKeepsADeedFromBeingPutDownToYou() {
        val g = solo(); g.neighborhood = hood(); val v = bright(g); val bands = g.neighborhood.bands; val f = v.room.fixtures
        // looking and taking a little leaves only open drawers, and closing up leaves nothing at all
        var c = HouseClock(g, v, rnd = low); assertEquals(0, c.signs); assertFalse(c.leave())
        c.search(f[0]); repeat(HouseClock.LIGHT) { c.took() }; assertEquals(1, c.signs); assertEquals(HouseClock.LINK, c.linkChance, 1e-5f)
        assertTrue(c.canCloseUp && !c.canHideBodies); val at = c.ticks
        assertTrue(c.closeUp().isNotEmpty()); assertEquals(at + HouseClock.TIDY, c.ticks); assertEquals(0, c.signs); assertFalse(c.leave()); assertEquals(0, bands.alarm)
        // emptying the place shows whatever is shut afterwards, and a forced lock cannot be put right
        c = HouseClock(g, v, rnd = low); c.search(f[0]); repeat(HouseClock.LIGHT + 1) { c.took() }; c.lock(true); assertEquals(4, c.signs)
        c.closeUp(); assertEquals(3, c.signs); assertTrue(c.describe().any { it.contains("emptied") } && c.describe().any { it.contains("forced lock") })
        // left like that and noticed: alarm, a worse name, more known of the base
        val rep = bands.reputation; assertTrue(c.leave()); assertEquals(9, bands.alarm); assertEquals(rep - 4, bands.reputation); assertEquals(3f, bands.leak)
        // the same signs, unnoticed, cost nothing
        val q = solo().also { it.neighborhood = hood() }; val cq = HouseClock(q, bright(q), rnd = high); cq.lock(true); assertFalse(cq.leave()); assertEquals(0, q.neighborhood.bands.alarm)
        // people left dead on the floor are the loudest sign; hidden, they are no sign, and nobody will find them later
        val k = solo().also { it.neighborhood = hood() }; val kv = bright(k); val kb = k.neighborhood.bands
        val fam = kb.wanderers(Random(2), listOf("a"), 2); kb.felled(fam, fam.adults); assertEquals(1, kb.lying)
        kv.fell("a", true, 1, 0f, 0f, 1); kv.fell("z1", false, 0, 0f, 0f, 1)
        c = HouseClock(k, kv, rnd = low); c.fought(people = 2); assertEquals(HouseClock.DEAD, c.signs); assertTrue(c.canHideBodies)
        val t = c.ticks; assertTrue(c.hideBodies().isNotEmpty()); assertEquals(t + HouseClock.BURY, c.ticks)
        assertEquals(0, c.signs); assertEquals(0, kb.lying); assertEquals(1, kv.bodies.size); assertFalse(kv.bodies[0].human); assertFalse(c.leave())
        // not hidden, and seen: strangers are likelier at the base tonight, and whoever belongs to the house turns on you
        val m = solo().also { it.neighborhood = hood() }; val mv = bright(m); val mb = m.neighborhood.bands
        val owners = mb.family(mv.house.id) { Triple(listOf(Survivor("a", true, Arms.BAT, 1)), emptyList(), 0) } ?: mb.home[mv.house.id]!!
        owners.mood = Mood.WARY; val knew = owners.knows
        c = HouseClock(m, mv, rnd = low); c.fought(people = 1); assertTrue(c.leave())
        assertTrue(mb.watched); assertEquals(Mood.HOSTILE, owners.mood); assertEquals(knew + 1, owners.knows)
        // fog hides the coming and going
        val fog = solo().also { it.neighborhood = hood() }; val cf = HouseClock(fog, bright(fog)); cf.lock(true); val clear = cf.linkChance
        fog.outlook = Outlook(Rain.CLEAR, Dead.FEW, false, fog = true); assertEquals(clear / 2, cf.linkChance, 1e-5f)
    }

    private fun stocked(full: Boolean = false): Game = (if (full) Game(true) else solo()).also { g -> g.stash.clear()
        repeat(4) { g.stash.add(Supplies.tin) }; repeat(2) { g.stash.add(bullets) }; repeat(2) { g.stash.add(Items.herb) }; repeat(2) { g.stash.add(part) }; g.stash.add(Items.houseKey) }

    @Test fun aRaidHasStakesAndFourWaysToEnd() {
        // they take a share, rounded up: food and ammunition first, then medicine, never keys
        val pile = stocked().stash; val took = Raids.seize(pile, 0.5f, Random(1))
        assertEquals(5, took.size); assertTrue(took.all { it.kind == ItemKind.FOOD || it.kind == ItemKind.AMMO }); assertTrue(Items.houseKey in pile)
        assertEquals(3, Raids.seize(stocked().stash, Raids.SKIMMED, Random(1)).size); assertTrue(Raids.seize(ArrayList(), 1f, Random(1)).isEmpty())
        // surrender: half the stash, nobody touched, nothing forced, and the base looks poorer; captives walk out
        var g = stocked(true); var b = raiders(g); repeat(2) { g.stash.add(part) }; g.build(Upgrade.BARRICADES); val bands = g.neighborhood.bands
        val held = bands.wanderers(Random(4), listOf("a"), 1); bands.capture(held); bands.wealth = 30; val morale = g.supplies.morale
        var r = Raids.surrender(g, b, low)
        assertEquals(5, r.taken.size); assertEquals(5, g.stash.count { it.kind != ItemKind.KEY }); assertTrue(r.hurt.isEmpty() && !g.camp.breached && !r.held)
        assertTrue(g.party.all { it.health == it.maxHealth }); assertEquals(20, bands.wealth); assertTrue(held !in bands.captives && held in bands.roaming)
        assertTrue(b.loot.containsAll(r.taken)); assertTrue(g.supplies.morale < morale)
        // pay off: a third of the food, ammunition and medicine (two at least), nothing forced, and the house looks worth coming back to
        g = stocked(); b = raiders(g); assertTrue(Raids.canPay(g)); assertEquals(3, Raids.price(g))
        r = Raids.pay(g, b, Random(2))!!; assertEquals(3, r.taken.size); assertTrue(r.held && !g.camp.breached); assertEquals(10, g.neighborhood.bands.wealth); assertEquals(2, g.stash.count { it.kind == ItemKind.PART })
        val poor = solo(); poor.stash.add(Supplies.tin); assertFalse(Raids.canPay(poor)); assertNull(Raids.pay(poor, raiders(poor), low))
        // hide: barricades and dark windows help, company does not
        g = stocked(); val alone = Raids.hideChance(g); assertEquals(0.5f, alone, 1e-5f)
        g.camp.lights = false; assertEquals(0.6f, Raids.hideChance(g), 1e-5f); assertTrue(Raids.hideChance(stocked(true)) < alone)
        // unfound, they skim the front rooms and force the way in
        g = stocked(); repeat(2) { g.stash.add(part) }; g.build(Upgrade.BARRICADES); b = raiders(g)
        r = Raids.hide(g, b, low); assertEquals("They did not find you", r.title); assertFalse(r.found);assertEquals(3, r.taken.size); assertTrue(r.hurt.isEmpty() && g.camp.breached)
        // found, it is a sacking: six in ten gone, somebody hurt
        g = stocked(); b = raiders(g); r = Raids.hide(g, b, high)
        assertEquals(6, r.taken.size); assertEquals(listOf(g.player), r.hurt); assertEquals(g.player.maxHealth - Raids.FOUND, g.player.health); assertTrue(r.found)
        // a lost fight: the same share, the barricades forced, one of those at home hurt but never killed, the household that lived there marched off
        g = stocked(true); repeat(2) { g.stash.add(part) }; g.build(Upgrade.BARRICADES); b = raiders(g)
        val fam = g.neighborhood.bands.wanderers(Random(5), listOf("a"), 2); g.neighborhood.bands.settle(fam)
        for (p in g.party) p.health = 5
        r = Raids.lost(g, b, low)
        assertEquals(6, r.taken.size); assertTrue(g.camp.breached); assertEquals(0, g.camp.barricades); assertEquals(1, r.hurt.size); assertTrue(r.hurt[0] !== g.player && r.hurt[0].health == 1 && r.hurt[0] in g.party)
        assertEquals(fam, r.seized); assertTrue(fam !in g.neighborhood.bands.residents); assertTrue(r.lines.any { it.contains("marched off") } && r.lines.any { it.startsWith("Gone from the stash") })
        // won: they are finished
        g = stocked(); b = raiders(g); r = Raids.won(g, b); assertTrue(r.held && b !in g.neighborhood.bands.roaming)
        // what is at stake is said before the choice
        g = stocked(); assertTrue(Raids.stakes(g, raiders(g)).let { it.size == 2 && it[0].contains("10 things") && it[1].contains("Surrender: they take 5") })
    }

    @Test fun aRaidWhileThePartyIsOutIsSettledByTheDefencesAndWhoStayed() {
        // nobody at home: six in ten of the stash goes, and it is told on the return
        var g = stocked(); var b = raiders(g)
        var r = Raids.settle(g, b, low); assertEquals(6, r.taken.size); assertFalse(r.held); assertTrue(r.hurt.isEmpty() && r.lines[0].contains("Nobody was here"))
        // barricades cost them time: each level saves an eighth or so, and they are forced
        g = stocked(); repeat(2) { g.stash.add(part) }; g.build(Upgrade.BARRICADES); g.stash.removeAll { it.kind == ItemKind.PART }; repeat(2) { g.stash.add(part) }
        r = Raids.settle(g, raiders(g), low); assertEquals(5, r.taken.size); assertTrue(g.camp.breached)
        // somebody at home: what they can do follows from numbers, weapons and barricades
        g = stocked(true); g.lead(g.party[0], g.party[1]); assertEquals(4, Raids.home(g).size); assertEquals(4f, Raids.defence(g)); assertEquals(2.5f, Raids.force(raiders(g)))
        val fam = g.neighborhood.bands.wanderers(Random(5), listOf("a"), 2); g.neighborhood.bands.settle(fam); assertEquals(5f, Raids.defence(g))
        while (g.camp.job(fam) != Job.GUARD) g.camp.cycle(fam); assertEquals(6f, Raids.defence(g))
        // held: nothing is lost; one of them may be hurt for it
        val all = g.stash.size; r = Raids.settle(g, raiders(g), object : Random() { override fun nextBits(bitCount: Int) = 0; override fun nextBoolean() = true })
        assertTrue(r.held && r.taken.isEmpty()); assertEquals(all, g.stash.size); assertEquals(1, r.hurt.size); assertEquals(r.hurt[0].maxHealth - Raids.GRAZED, r.hurt[0].health)
        assertTrue(r.hurt[0] !== g.player && r.hurt[0] !== g.companion)
        // not held: four in ten gone, everybody who stayed hurt (never killed), and the ones out untouched
        g = stocked(true); g.lead(g.party[0], g.party[1]); g.party[5].health = 3
        r = Raids.settle(g, raiders(g, 4, Arms.SHOTGUN), high)
        assertFalse(r.held); assertEquals(4, r.taken.size); assertEquals(4, r.hurt.size); assertEquals(1, g.party[5].health); assertEquals(6, g.party.size)
        assertEquals(g.player.maxHealth, g.player.health); assertEquals(g.companion!!.maxHealth, g.companion!!.health)
        // a strong raid against a weak house is seldom held, a weak one against a strong house usually
        fun holds(strong: Boolean) = (0 until 400).count { val x = stocked(true); x.lead(x.party[0], x.party[1]); if (!strong) for (p in x.party.drop(3)) p.health = 0
            Raids.settle(x, raiders(x, if (strong) 1 else 4, if (strong) Arms.FISTS else Arms.SHOTGUN), Random(it)).held }
        val easy = holds(true); val hard = holds(false); assertTrue(easy > 320 && hard < 80, "$easy $hard")
        // it only comes when a raid would: nobody knows the place, nobody comes; everybody does, and they come about half as often as by night
        assertNull(Raids.away(stocked(), high, listOf("a")))
        val came = (0 until 1000).count { val x = stocked(); x.neighborhood.bands.leak = 100f; Raids.away(x, Random(it), listOf("a")) != null }
        assertTrue(came in 110..210, "$came")
    }
}
