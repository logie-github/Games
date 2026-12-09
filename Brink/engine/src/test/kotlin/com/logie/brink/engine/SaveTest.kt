package com.logie.brink.engine

import java.io.File
import kotlin.random.Random
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertSame
import kotlin.test.assertTrue

class SaveTest {
    private val houses = File("../app/src/main/assets/map/houses.json").readText()
    private val dots = HouseVisit.parseDots(File("../app/src/main/assets/house_rooms/dots.json").readText())
    private val dead = listOf("z1", "z2", "z3", "z4")
    private val living = listOf("a", "b", "c", "d", "e")
    private fun hood(seed: Long) = Neighborhood.parse(houses, null, seed)

    /** A game on the real map whose street is rolled from [seed], so that a run of it is the same every time. */
    private fun game(full: Boolean, seed: Long) = Game(full).also { it.neighborhood = hood(seed); it.load(mapOf("sky" to "${seed * 31 + 5}")) }
    /** A game just made, on the same map, for a save to be read into. */
    private fun blank() = Game().also { it.neighborhood = hood(0L) }
    private fun copy(g: Game): Game = blank().also { assertTrue(Save.read(Save.write(g), it)) }

    private fun answer(g: Game, r: Recruit, rnd: Random) { val can = r.offers.filter { g.affords(r, it) }; if (can.isNotEmpty()) g.answer(r, can[rnd.nextInt(can.size)]) }

    /** Somebody met in a house: one of everything that can be done with them, by [rnd]. */
    private fun meet(g: Game, v: HouseVisit, band: Band, rnd: Random, clock: HouseClock) {
        val n = g.neighborhood; val b = n.bands; val bag = g.inventory; val day = g.camp.day
        b.spirit = g.player.stat(Stat.SPIRIT); band.met++
        when (rnd.nextInt(12)) {
            0 -> { b.talk(band, rnd); Talk.area(band, n, day); Talk.self(band, b, day); Talk.help(band, n, bag, day) }
            1 -> b.share(band, rnd, bag)
            2 -> { b.release(band, rnd, bag); v.gone(band) }
            3 -> if (b.give(band, bag) != null) v.gone(band)
            4 -> if (b.exploit(band, rnd, bag, g.player) != null) v.gone(band)
            5 -> if (b.degrade(band, rnd, bag) != null) v.gone(band)
            6 -> if (b.capture(band, band.adults.take(1 + rnd.nextInt(2)), cowed = rnd.nextBoolean())) v.gone(band)
            7 -> { band.sour(100); if (b.recruit(band)) { v.gone(band); v.joined(band, g) } }
            8 -> { val who = band.adults.take(1); v.fell(who[0].modelId, true, who[0].lookSeed, 1f, 1f, day); clock.fought(1); if (b.felled(band, who)) v.gone(band) }
            9 -> { Talk.threaten(band, b, g.player, bag.equipped, g.companion != null, day); Trade.offer(band, b, bag, listOf(rnd.nextInt(6)), listOf(0)) }
            10 -> Requests.of(band, n, day)?.let { r -> when (r.want) {
                Want.FOOD, Want.MEDICINE -> if (rnd.nextBoolean()) Requests.give(r, b, bag) ?: Requests.refuse(r, b) else Requests.refuse(r, b)
                Want.ESCORT -> { Requests.escort(r, g, rnd); v.gone(band) }
                Want.THREAT -> Requests.accept(r) } }
            else -> if (b.flee(band, rnd)) v.gone(band)
        }
    }

    /** Out to [house], through its rooms and home again, doing by [rnd] whatever there is to do there. */
    private fun trip(g: Game, house: MapHouse, rnd: Random) {
        val n = g.neighborhood; val bag = g.inventory
        if (g.party.size > 1 && rnd.nextBoolean()) g.lead(g.party[rnd.nextInt(g.party.size)], g.party[rnd.nextInt(g.party.size)])
        for (i in g.stash.indices.reversed()) if (rnd.nextFloat() < 0.2f) g.pack(i)
        g.depart(house); Road.event(rnd, g)
        (g.recruit(Where.ROAD, rnd) ?: g.recruit(Where.HOUSE, rnd))?.let { answer(g, it, rnd) }
        val v = HouseVisit.of(n, house, dots, dead, living, rnd)
        if (v != null) {
            val clock = HouseClock(g, v, living, rnd); g.reclaim(house); g.cams.claim(house, rnd)
            repeat(v.rooms.size) {
                for (z in v.zombies.toList()) if (rnd.nextFloat() < 0.6f) { if (rnd.nextBoolean()) v.fell(z, false, 0, 2f, 1f, g.camp.day); v.killed(z); g.record.kills++; clock.fought(); v.din(HouseVisit.FIGHT, rnd) }
                v.cleared(g); v.band?.let { meet(g, v, it, rnd, clock) }
                for (f in v.room.fixtures) if (rnd.nextFloat() < 0.5f) {
                    if (v.locked(f)) { if (rnd.nextBoolean()) v.unlock(f, g, rnd) else v.force(f, rnd); clock.lock(rnd.nextBoolean()) }
                    v.open(f, g); clock.search(f)
                    if (v.contents(f).isNotEmpty() && v.take(f, 0, bag)) clock.took()
                }
                v.step(1); clock.moved()
            }
            if (rnd.nextBoolean()) clock.hideBodies(); if (rnd.nextBoolean()) clock.closeUp(); clock.leave()
            g.escape(v.zombies.size, rnd); g.scarred(rnd)
            val unit = bag.slots.indexOfFirst { it === Cameras.ITEM }; if (unit >= 0) g.cams.place(unit, house, "Cam ${house.number}")
            if (rnd.nextFloat() < 0.2f) { g.bloodied(Spot.ROAD); g.loud() }
        }
        if (g.player.health <= 0) g.player.health = 1
        Raids.away(g, rnd, living); g.arrive(g.canHide && rnd.nextBoolean())
        for (i in bag.slots.indices) if (i != bag.equippedSlot && rnd.nextFloat() < 0.4f) g.unpack(i)
    }

    /** [days] days of a run, every choice made by [rnd]: trips, work at the base, the night, and what the morning brings. */
    private fun play(g: Game, rnd: Random, days: Int) {
        val n = g.neighborhood; val b = n.bands; val bag = g.inventory; val others = n.houses.filter { !it.base }
        repeat(days) {
            repeat(2) { if (g.canAct && rnd.nextFloat() < 0.6f) trip(g, others[rnd.nextInt(8)], rnd) }
            when (rnd.nextInt(8)) { 0 -> g.cook(); 1 -> g.nap(); 2 -> g.treat(); 3 -> g.build(Upgrade.values()[rnd.nextInt(Upgrade.values().size)]); 4 -> g.brace(); 5 -> g.repair()
                6 -> g.cams.assemble(); else -> g.cams.broken.firstOrNull()?.let { g.cams.mend(it) } }
            if (rnd.nextFloat() < 0.2f) g.camp.lights = !g.camp.lights
            if (rnd.nextFloat() < 0.2f) g.camp.fire = !g.camp.fire
            for (band in b.residents + b.captives) if (rnd.nextFloat() < 0.3f) g.camp.cycle(band)
            for (p in g.party) if (p !== g.player && rnd.nextFloat() < 0.2f) g.cams.post(p)
            for (p in g.party) { if (rnd.nextFloat() < 0.1f) p.wound(Wound.values()[rnd.nextInt(4)]); while (p.canRaise(Stat.STAMINA) && rnd.nextBoolean()) p.raise(Stat.values()[rnd.nextInt(5)]); p.gain(rnd.nextInt(40)) }
            for (p in g.party) if (p !== g.player && rnd.nextFloat() < 0.15f) { Company.tend(g, p); Company.warn(g, p) }
            g.lurker?.let { if (rnd.nextBoolean()) g.warn(rnd) else if (rnd.nextBoolean()) { g.dealt(); g.cams.fell(1) } }
            g.cams.look(1 + rnd.nextInt(Cameras.BASE)); g.cams.search(rnd)
            val slot = rnd.nextInt(bag.capacity); if (bag.slots[slot]?.equippable == true) bag.toggleEquip(slot)
            if (rnd.nextFloat() < 0.1f) g.deed(Deed.values()[rnd.nextInt(Deed.values().size)])
            g.notices.addAll(g.newDay(rnd)); g.feats()
            g.recruit(Where.DOOR, rnd)?.let { answer(g, it, rnd) }
            b.raid(rnd, g.raidEase, living)?.let { r -> when (rnd.nextInt(4)) { 0 -> Raids.hide(g, r, rnd); 1 -> Raids.surrender(g, r, rnd); 2 -> Raids.pay(g, r, rnd) ?: Raids.lost(g, r, rnd); else -> Raids.won(g, r) } }
            b.revolt(rnd, g.revoltHeat)?.let { b.escaped(it, rnd); b.plunder(it, bag, rnd) }
            b.produce(rnd, bag); b.visit(rnd, bag)
            b.dealings.caller?.let { r -> if (rnd.nextBoolean()) Requests.give(r, b, null, g.stash) ?: Requests.refuse(r, b) else Requests.refuse(r, b) }
            if (g.lurker == Game.Lurk.REFUGEES && rnd.nextBoolean()) { b.settle(b.wanderers(rnd, living, 2 + rnd.nextInt(2))); g.dealt() }
            if (g.lurker == Game.Lurk.WOUNDED && rnd.nextBoolean()) { b.fleece(b.wanderers(rnd, living, 1)); g.dealt() }
            // enough comes in to keep it going
            g.stash.add(Supplies.tin); g.stash.add(Items.antiseptic); g.stash.add(Items.herb); if (rnd.nextFloat() < 0.1f) g.stash.add(Cameras.ITEM)
            if (g.notices.size > 6) g.notices.clear()
            g.player.health += 40
            // whoever was along and walked out in the night is no longer along (the loadout screen does this before every trip)
            g.lead(g.player, g.companion)
        }
    }

    /** Plays [before] days and [sections] of the next, saves and loads; the copy must save to the same string, and
     *  [after] more days of the same choices must leave the two in the same state. */
    private fun roundTrip(full: Boolean, seed: Long, before: Int, after: Int, sections: Int = (seed % 4).toInt()): Pair<Game, Game> {
        val a = game(full, seed); play(a, Random(seed), before); repeat(sections) { a.spend() }
        val first = Save.write(a); val b = blank()
        assertTrue(Save.read(first, b), "seed $seed")
        assertEquals(first, Save.write(b), "seed $seed")
        play(a, Random(seed + 1000), after); play(b, Random(seed + 1000), after)
        assertEquals(Save.write(a), Save.write(b), "seed $seed, $after days on")
        return a to b
    }

    @Test fun aSoloRunComesBackAsItWasAndGoesOnTheSame() { for (seed in 1L..10L) roundTrip(false, seed, 6 + seed.toInt() * 3, 12) }

    @Test fun aFullPartyRunComesBackAsItWasAndGoesOnTheSame() { for (seed in 21L..30L) roundTrip(true, seed, 4 + (seed - 20).toInt() * 3, 12) }

    @Test fun aLongRunHasSeenEverythingASaveHolds() {
        // across the seeds, every kind of thing a save carries has been there at least once when one was written and read back
        val seen = HashSet<String>()
        fun full(v: Any?) = (v as? Map<*, *>)?.isNotEmpty() == true || (v as? List<*>)?.isNotEmpty() == true || v is String
        for (seed in 37L..58L) {
            val (g, _) = roundTrip(seed % 2 == 0L, seed, 12 + (seed - 40).toInt() * 2, 4, 1 + (seed % 3).toInt()); val b = g.neighborhood.bands
            val m = Json.parse(Save.write(g)) as Map<*, *>
            for (part in listOf("hood", "bands", "cams", "camp", "game", "record")) for ((k, v) in m.obj(part)) if (full(v)) seen += "$part.$k"
            for (k in listOf("trails", "notices", "log", "strangers")) if (full(m[k])) seen += k
            if (g.party.size > 1) seen += "party"; if (g.party.any { it.wounds.isNotEmpty() }) seen += "wounds"; if (g.inventory.equipped != null) seen += "equipped"
            if (b.home.values.any { it == null }) seen += "gone"; if (g.camp.depth > 0) seen += "snow"
            if (Upgrade.values().any { g.camp.level(it) > 0 }) seen += "built"; if (g.morality != 0) seen += "morality"; if (b.abroad.any { it.returns > 0 }) seen += "returns"
        }
        val want = listOf("hood.stashes", "hood.lurkers", "hood.waves", "hood.cleared", "hood.bodies", "hood.quests", "hood.finished", "hood.opened", "hood.unlocked",
            "bands.all", "bands.home", "bands.roaming", "bands.captives", "bands.residents", "bands.deeds", "bands.signs", "cams.out", "cams.sentries", "cams.lying", "cams.up", "cams.sighted",
            "camp.jobs", "game.waits", "game.lurker", "record.feats", "trails", "log", "strangers", "party", "wounds", "equipped", "gone", "snow", "built", "morality", "returns")
        assertEquals(emptyList(), want.filter { it !in seen }, "never in a save")
    }

    @Test fun everythingAboutAPersonAndTheirThingsIsKept() {
        val g = game(true, 3L); val jill = g.party[1]; val ben = g.party[4]
        g.lead(jill, ben); jill.gain(500); while (jill.canRaise(Stat.STAMINA)) jill.raise(Stat.STAMINA)
        jill.wound(Wound.SPRAIN); jill.wound(Wound.CONCUSSION); jill.mend(2); jill.weak = 2; jill.align = -40; jill.approval = 12
        ben.bitten = Limb.FOOT to 1; ben.lost += Limb.HAND; ben.health = 37; g.cams.post(g.party[2])
        val bag = g.inventory; bag.add(Items.pistol); bag.add(ItemCatalog.get("hand_gun_bullets")!!)
        val gun = bag.slots.indexOf(Items.pistol); bag.toggleEquip(gun); repeat(3) { bag.spend(Items.gun(Items.pistol)!!) }
        g.stash.clear(); g.stash.addAll(listOf(Supplies.tin, Items.herb, Cameras.ITEM, Supplies.batteries, Items.herb))
        g.supplies.morale = 22; g.supplies.charge = 3; g.spend(); g.deed(Deed.KILL); g.waking = true
        val c = copy(g); val j = c.party[1]; val b = c.party[4]
        assertSame(j, c.player); assertSame(b, c.companion); assertEquals("JILL", j.name); assertSame(Growth.of("jill"), j.growth)
        assertEquals(jill.level, j.level); assertEquals(jill.xp, j.xp); assertEquals(jill.points, j.points); assertEquals(jill.maxHealth, j.maxHealth); assertEquals(jill.health, j.health)
        for (s in Stat.values()) assertEquals(jill.stat(s), j.stat(s))
        assertEquals(jill.wounds, j.wounds); assertEquals(3, j.wounds[Wound.SPRAIN]); assertEquals(-40, j.align); assertEquals(12, j.approval); assertEquals(2, j.weak)
        assertEquals(Limb.FOOT to 1, b.bitten); assertEquals(setOf(Limb.HAND), b.lost); assertEquals(37, b.health); assertSame(b, c.bitten)
        assertTrue(c.cams.sentry(c.party[2])); assertFalse(c.cams.sentry(c.party[3]))
        assertSame(Items.pistol, c.inventory.equipped); assertEquals(gun, c.inventory.equippedSlot); assertEquals(7, c.inventory.rounds(Items.gun(Items.pistol)!!))
        for (i in bag.slots.indices) assertSame(bag.slots[i], c.inventory.slots[i])
        assertEquals(g.stash.size, c.stash.size); for (i in g.stash.indices) assertSame(g.stash[i], c.stash[i])
        assertEquals(22, c.supplies.morale); assertEquals(3, c.supplies.charge); assertFalse(c.supplies.rationed); assertFalse(c.extremes)
        assertEquals(Hour.AFTERNOON, c.camp.hour); assertEquals(Deed.KILL.weight, c.morality); assertTrue(c.waking); assertFalse(copy(game(false, 1L)).waking); assertEquals(g.carry, c.carry)
        // a full-party game stays one: when nobody is left it starts again with all six
        assertEquals(0, c.runs); while (c.runs == 0) { c.player.health = 0; c.collapse() }
        assertEquals(6, c.party.size); assertTrue(c.strangers.isEmpty())
    }

    @Test fun theHousesAndThePeopleInThemAreAsTheyWereLeft() {
        val g = game(false, 5L); val n = g.neighborhood; val rnd = Random(5)
        val house = n.houses.filter { !it.base }.first { h -> HouseVisit.of(hood(5L), h, dots, dead, living, Random(1))?.let { v -> v.bands.isNotEmpty() && v.rooms.any { it.fixtures.size > 1 } } == true }
        val v = HouseVisit.of(n, house, dots, dead, living, rnd)!!; val band = v.bands.first()
        val room = v.rooms.first { it.fixtures.size > 1 }; while (v.room !== room) v.step(1)
        val f = room.fixtures[0]; v.open(f, g); n.stash(house, room.roomId, f.id, f.name, room.art.condition).apply { clear(); add(Items.firstAid); add(Supplies.tin) }
        assertTrue(v.take(f, 0, g.inventory)); v.force(room.fixtures[1], rnd)
        val here = v.zombies.toList() + "z9"; n.zombies(house, room.roomId, room.art.condition, dead).apply { clear(); addAll(here) }
        v.fell("z1", false, 0, 1.5f, 2.5f, g.camp.day); v.killed("z9"); n.finish(house)
        band.met = 2; band.knows = 2; band.mood = Mood.FRIENDLY; band.sour(63); band.members[0].broken = 1; band.ties.owed = 2; band.ties.shut = 9
        band.loot.clear(); band.loot.addAll(listOf(Items.herb, Items.pistol)); Requests.accept(Request(Want.THREAT, band, n.houses[3], 4)); g.camp.cycle(band)
        n.bands.reputation = 71; n.bands.leak = 12.5f; n.bands.wealth = 9; n.bands.alarm = 33; n.bands.cased = 2; n.bands.watched = true
        val c = copy(g); val cn = c.neighborhood; val cb = cn.bands; val kin = assertNotNull(cb.home[house.id])
        assertEquals(n.seed, cn.seed); assertEquals(n.plan(house)!!.summary, cn.plan(cn.houses.first { it.id == house.id })!!.summary)
        assertEquals(band.id, kin.id); assertEquals(band.surname, kin.surname); assertEquals(band.members.map { it.name }, kin.members.map { it.name }); assertEquals(band.intent, kin.intent)
        assertEquals(band.disposition, kin.disposition); assertEquals(1, kin.members[0].broken); assertEquals(Mood.FRIENDLY, kin.mood); assertEquals(2, kin.met); assertEquals(2, kin.knows)
        assertEquals(2, kin.ties.owed); assertEquals(9, kin.ties.shut); assertSame(Items.herb, kin.loot[0]); assertSame(Items.pistol, kin.loot[1]); assertEquals(band.roomId, kin.roomId)
        val r = assertNotNull(kin.ties.request); assertSame(kin, r.band); assertSame(cn.houses[3], r.house); assertTrue(r.accepted); assertEquals(Want.THREAT, r.want); assertEquals(4, r.day)
        assertEquals(g.camp.job(band), c.camp.job(kin)); assertEquals(n.bands.exposure, cb.exposure)
        assertEquals(71, cb.reputation); assertEquals(12.5f, cb.leak); assertEquals(9, cb.wealth); assertEquals(33, cb.alarm); assertEquals(2, cb.cased); assertTrue(cb.watched)
        // the same house, come to again: the same people in the same room, the same things left, the same dead standing and lying
        val ch = cn.houses.first { it.id == house.id }; val again = HouseVisit.of(cn, ch, dots, dead, living, object : Random() { override fun nextBits(bitCount: Int) = (1 shl bitCount) - 1 })!!
        assertSame(kin, again.bands.single()); assertEquals(v.roomOf(band), again.roomOf(kin)); while (again.room.roomId != room.roomId) again.step(1)
        assertEquals(listOf(Supplies.tin), again.contents(f)); assertSame(Supplies.tin, again.contents(f)[0]); assertFalse(again.locked(room.fixtures[1]))
        assertEquals(here - "z9", again.zombies); assertEquals(1, again.bodies.size); assertEquals(2.5f, again.bodies[0].y); assertTrue(cn.questDone(ch)); assertEquals(emptyList(), again.open(f, c))
        assertEquals(n.quest(house), cn.quest(ch)); assertEquals(HouseClock.shuttered(n.seed, house.id), HouseClock.shuttered(cn.seed, ch.id))
        // a household that lost the one it was named for keeps its name
        val two = n.bands.wanderers(Random(2), living, 2); n.bands.settle(two); val name = two.surname; n.bands.capture(two, two.adults.take(1)); assertEquals(1, two.members.size)
        val c2 = copy(g); assertEquals(name, c2.neighborhood.bands.residents.single().surname); assertEquals(1, c2.neighborhood.bands.captives.size)
    }

    @Test fun whatIsNotASaveIsToldApartAndNeverThrows() {
        val g = game(false, 9L); play(g, Random(9), 8); val good = Save.write(g)
        for (bad in listOf("", " ", "nonsense", "{", "[1,2,3]", "null", "42", "{}", "{\"v\":0}", "{\"v\":\"1\"}", "{\"v\":${Save.VERSION + 1}}", "{\"v\":1,\"party\":[]}", "{\"v\":1,\"party\":[{\"growth\":\"nobody\"}]}",
            "{\"v\":1,\"party\":7}", good.dropLast(1), good.drop(1), good + "x", "\u0000\u0001", "{\"v\":1" + "[".repeat(50_000), "[".repeat(50_000), "{\"v\":1,\"a\":" + "[".repeat(50_000))) {
            assertFalse(Save.read(bad, blank()), bad.take(40)); assertFalse(Save.usable(bad, g)); assertNull(Save.summary(bad))
        }
        // cut short anywhere, it is never taken for a whole one
        for (cut in 0 until good.length step 97) assertFalse(Save.read(good.take(cut), blank()))
        // the right shape with the wrong things in it loads as far as it makes sense, and the rest is as in a new game
        val odd = "{\"v\":1,\"camp\":\"x\",\"party\":[{\"growth\":\"leon\",\"grown\":\"no\",\"wounds\":[3,[\"NO_SUCH\",2]],\"health\":\"full\",\"lost\":{\"a\":1}}],\"bag\":{\"slots\":[5,null,\"nope\",\"knife\"],\"equipped\":3}," +
            "\"stash\":{\"a\":1},\"bands\":{\"all\":[{\"id\":\"x\"},7,{\"id\":4,\"members\":[{\"model\":\"a\",\"arms\":\"LASER\"}],\"mood\":5}],\"home\":[[1],[2,4],\"q\"],\"roaming\":[4,99],\"signs\":{\"b4\":1,\"p9\":1,\"zz\":2}}," +
            "\"hood\":{\"seed\":12,\"stashes\":{\"1/2/x\":[\"knife\",3]},\"bodies\":{\"1/2\":[[1],[\"z1\",true,1,2,3,4]]},\"quests\":{\"x\":1,\"3\":\"NO_SUCH\",\"4\":null}},\"cams\":{\"trap\":[1],\"flare\":[\"a\",1,2,3,4],\"up\":[[1,2,3,4,5],7]},\"game\":{\"lead\":9,\"dropped\":[\"x\"]}}"
        val o = blank(); assertTrue(Save.read(odd, o)); assertTrue(Save.usable(odd, g))
        assertEquals(1, o.party.size); assertEquals(100, o.player.health); assertTrue(o.player.wounds.isEmpty()); assertEquals(1, o.camp.day)
        assertSame(Items.knife, o.inventory.equipped); assertEquals(1, o.inventory.count); assertTrue(o.stash.isEmpty())
        val b = o.neighborhood.bands; assertEquals(4, b.roaming.single().id); assertEquals(Arms.FISTS, b.roaming.single().members[0].arms); assertEquals(Mood.WARY, b.roaming.single().mood)
        assertSame(b.roaming[0], b.home[2]); assertEquals(0L, o.neighborhood.seed); assertNull(o.cams.ambush); assertNull(o.cams.flare); assertTrue(o.cams.placed.isEmpty()); assertNull(o.dropped)
        Save.write(o); play(o, Random(1), 3)
    }

    @Test fun aSaveFromBeforeAFieldExistedLoadsWithTheRestAsInANewGame() {
        // what a much older build might have written: a few of today's fields, and some this build has never heard of
        val old = "{\"v\":1,\"camp\":{\"day\":7,\"hour\":\"NIGHT\",\"greenhouse\":2},\"stash\":[\"green_herb\",\"thing_from_another_build\",\"tinned_food\"]," +
            "\"party\":[{\"name\":\"LEON\",\"growth\":\"leon\",\"health\":61,\"mood\":\"grim\"},{\"name\":\"JILL\",\"growth\":\"jill\"}],\"weather\":{\"wind\":3},\"hood\":{\"seed\":\"77\"}}"
        val g = blank(); val fresh = Game()
        assertTrue(Save.read(old, g)); assertEquals("Day 7, night. Leon and 1 other.", Save.summary(old))
        assertEquals(7, g.camp.day); assertEquals(Hour.NIGHT, g.camp.hour); assertEquals(listOf(Items.herb, Supplies.tin), g.stash); assertEquals(77L, g.neighborhood.seed)
        assertEquals(2, g.party.size); assertEquals(61, g.player.health); assertEquals(g.party[1].maxHealth, g.party[1].health); assertEquals(Morals.start["jill"], g.party[1].align)
        assertEquals(Morals.APPROVAL, g.party[1].approval); assertEquals(1, g.party[1].level); assertEquals(Growth.all.drop(2), g.strangers)
        // everything it does not mention is as a new game has it
        assertEquals(fresh.supplies.morale, g.supplies.morale); assertEquals(fresh.supplies.charge, g.supplies.charge); assertTrue(g.supplies.rationed); assertTrue(g.extremes); assertTrue(g.permadeath)
        assertEquals(fresh.inventory.slots.toList(), g.inventory.slots.toList()); assertEquals(50, g.neighborhood.bands.reputation); assertTrue(g.camp.lights); assertTrue(g.camp.fire)
        assertEquals(0, g.camp.level(Upgrade.WORKSHOP)); assertNull(g.lurker); assertTrue(g.trails.isEmpty()); assertEquals(Rain.CLEAR, g.outlook.rain)
        // and it plays on, and saves as today's
        play(g, Random(3), 5); val now = Save.write(g); assertTrue("\"v\":${Save.VERSION}" in now); assertEquals(now, Save.write(copy(g)))
    }

    @Test fun theStreetIsRolledOnFromWhereItWas() {
        val a = Dice(42L); repeat(100) { a.nextInt(); a.nextFloat(); a.nextBoolean() }
        val b = Dice(a.state); assertEquals(List(50) { a.nextInt(1000) }, List(50) { b.nextInt(1000) })
        // spread like a die: every face of six turns up about as often, and floats stay inside 0..1
        val d = Dice(7L); val faces = IntArray(6); repeat(60_000) { faces[d.nextInt(6)]++; val f = d.nextFloat(); assertTrue(f >= 0f && f < 1f) }
        assertTrue(faces.all { it in 9_500..10_500 }, faces.toList().toString())
        // and so the same days go by on a loaded game as on the one it was saved from
        val g = game(false, 11L); repeat(9) { if (g.canAct) g.spend() else g.newDay(Random(1)) }
        val c = copy(g); repeat(40) { for (x in listOf(g, c)) if (x.canAct) x.spend() else x.newDay(Random(2)) ; assertEquals(g.outlook.dead, c.outlook.dead); assertEquals(g.lurker, c.lurker) }
        assertEquals(g.log, c.log); assertEquals(Save.write(g), Save.write(c))
        // somebody who came and went unseen is kept for the morning's log
        val w = game(false, 13L); var tries = 0
        while ("\"unseen\":[\"" !in Save.write(w) && tries++ < 5000) { w.neighborhood.bands.leak = 100f; if (w.canAct) w.spend() else w.newDay(Random(tries)) }
        val k = copy(w); assertEquals(Save.write(w), Save.write(k)); assertTrue("\"unseen\":[\"" in Save.write(k))
        w.newDay(Random(4)); k.newDay(Random(4)); assertEquals(w.log, k.log); assertTrue(w.log.size > 1)
    }
}
