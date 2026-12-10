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

class CamerasTest {
    /** Every roll comes up as low as it can, or as high. */
    private val always = object : Random() { override fun nextBits(bitCount: Int) = 0 }
    private val never = object : Random() { override fun nextBits(bitCount: Int) = (1 shl bitCount) - 1 }

    private val base = MapHouse(1, 500f, 400f, 60f, 60f, Vec2(0f, 1f), true)
    private val south = MapHouse(2, 500f, 600f, 60f, 60f, Vec2(0f, -1f), false)
    private val beside = MapHouse(3, 570f, 610f, 70f, 60f, Vec2(0f, -1f), false)
    private val far = MapHouse(4, 1000f, 100f, 60f, 70f, Vec2(0f, 1f), false)
    private fun hood(seed: Long = 7L, more: List<MapHouse> = emptyList()) = Neighborhood(listOf(base, south, beside, far) + more, null, seed)
    private fun part() = Items.antiseptic

    /** Lets days go by until [want] holds, with the base as well known as it can be so that somebody comes. */
    private fun until(g: Game, want: (Game) -> Boolean): Boolean {
        var tries = 0
        while (!want(g) && tries++ < 3000) { g.neighborhood.bands.leak = 100f; if (g.canAct) g.spend() else g.newDay() }
        return want(g)
    }

    @Test fun aLonePersonOutFrontMayBeBaitAndTheOtherCamerasShowIt() {
        val g = Game()
        assertTrue(until(g) { it.lurker != null && it.lurker != Game.Lurk.REFUGEES && !it.vague && !it.outlook.fog })
        g.cams.bait(g.lurker!!, never); assertNull(g.cams.ambush)
        g.cams.bait(g.lurker!!, always)
        val trap = assertNotNull(g.cams.ambush)
        assertEquals(Cameras.YARD, trap.camera); assertEquals(2, trap.size)
        // the ones waiting show on their camera's readout and nowhere else, and looking there is what finds them
        assertTrue(g.cams.notes(Cameras.YARD).any { "crouched" in it }); assertTrue(g.cams.notes(3).none { "crouched" in it })
        g.cams.look(3); g.cams.look(Cameras.SIDE); assertFalse(trap.spotted)
        g.cams.look(Cameras.YARD); assertTrue(trap.spotted)
        // walked into blind it costs the one in front before the fight; seen first, the one at the kerb starts half down
        val band = g.cams.gang(always, listOf("a"), trap.size + 1)
        assertEquals(3, band.adults.size); assertEquals(Mood.HOSTILE, band.mood)
        g.player.health = g.player.maxHealth; val before = g.player.health
        assertTrue(g.cams.spring(band, first = false).all { it.hp == it.maxHp }); assertEquals(before - Cameras.AMBUSH_HIT, g.player.health)
        val foes = g.cams.spring(band, first = true)
        assertEquals(foes[0].maxHp / 2, foes[0].hp); assertEquals(before - Cameras.AMBUSH_HIT, g.player.health)
        // they go when the one at the kerb does
        g.dealt(); assertNull(g.cams.ambush)
        // refugees are never bait, and nothing is in the full-party game
        g.cams.bait(Game.Lurk.REFUGEES, always); val full = Game(true); full.cams.bait(Game.Lurk.SCOUT, always)
        assertTrue(until(full) { it.lurker != null }); assertNull(full.cams.ambush)
    }

    @Test fun inTheDarkOrOnADeadCameraNobodyIsSpotted() {
        val g = Game()
        assertTrue(until(g) { it.lurker != null && it.lurker != Game.Lurk.REFUGEES && it.vague && !it.outlook.fog })
        g.cams.bait(g.lurker!!, always); val trap = g.cams.ambush!!
        g.cams.look(trap.camera); assertFalse(trap.spotted); assertTrue(g.cams.notes(trap.camera).none { "crouched" in it })
    }

    @Test fun theFiveAreSeenGoingByTheDayBeforeTheyCanBeMet() {
        val g = Game()
        g.cams.section(always)
        // day 1: Jill can be met from day 2, so she is the one seen; the line names nobody and is on the front cameras
        val jill = assertNotNull(g.cams.passer); assertEquals("jill", jill.who); assertFalse("Jill" in jill.line)
        for (c in Cameras.FRONT) assertTrue(jill.line in g.cams.notes(c)); assertFalse(jill.line in g.cams.notes(Cameras.SIDE))
        // each is seen once for each time they are due: next Ben (day 2 as well), then nobody until later
        g.cams.before(always); g.cams.section(always); assertEquals("ben", g.cams.passer?.who)
        g.cams.before(always); g.cams.section(always); assertNull(g.cams.passer)
        g.camp.day = 4; g.cams.section(always); assertEquals("claire", g.cams.passer?.who)
        // what went by is in the morning's log
        g.newDay(); assertTrue(g.log.any { it == jill.line })
        // somebody who has joined is not seen, and there is nobody to see in the full-party game
        assertEquals(Cameras.SEEN.keys, Recruits.all.map { it.who }.toSet())
        val full = Game(true); full.cams.section(always); assertNull(full.cams.passer)
    }

    @Test fun theDeadOnTheFenceShowOnTheSideAndYardCameras() {
        val g = Game(true)
        assertTrue((1..Cameras.BASE).all { g.cams.notes(it).isEmpty() })
        g.camp.pile = 2
        assertTrue(g.cams.notes(Cameras.SIDE).single().startsWith("4 of the dead")); assertEquals(1, g.cams.notes(Cameras.YARD).size)
        assertTrue(Cameras.FRONT.all { g.cams.notes(it).isEmpty() })
        assertEquals(6, Cameras.pressed(3))
    }

    @Test fun bodiesInTheStreetCanBeGoneThroughForALittleAtALittleRisk() {
        val g = Game(true)
        assertNull(g.cams.search(always))
        // armed people passing leave some; they lie four sections
        g.outlook = Outlook(Rain.CLEAR, Dead.FEW, true); g.cams.section(never); assertEquals(Cameras.RAIDER_BODIES, g.cams.bodies)
        g.outlook = Outlook.calm; repeat(Cameras.BODY_SECTIONS - 1) { g.cams.section(never) }; assertEquals(Cameras.RAIDER_BODIES, g.cams.bodies)
        g.cams.section(never); assertEquals(0, g.cams.bodies)
        // a fight out front leaves its own
        g.cams.fell(2); assertTrue(g.cams.notes(4).any { "2 bodies" in it }); assertTrue(g.cams.notes(Cameras.SIDE).isEmpty())
        val hour = g.camp.hour; val stash = g.stash.size; val leak = g.neighborhood.bands.leak; val hp = g.player.health
        val bad = g.cams.search(always)!!
        assertEquals(1, bad.found.size); assertEquals(stash + 1, g.stash.size); assertEquals(Cameras.BODY_HURT, bad.hurt); assertEquals(hp - Cameras.BODY_HURT, g.player.health)
        assertEquals(hour, g.camp.hour); assertEquals(leak + Cameras.BODY_NOISE, g.neighborhood.bands.leak); assertEquals(1, g.cams.bodies)
        val dry = g.cams.search(never)!!
        assertTrue(dry.found.isEmpty()); assertEquals(0, dry.hurt); assertEquals(0, g.cams.bodies); assertNull(g.cams.search(always))
        // it never kills, and armed people still about remember who came out
        g.cams.fell(1); g.player.health = 3; g.outlook = Outlook(Rain.CLEAR, Dead.FEW, true)
        g.cams.search(always); assertEquals(1, g.player.health); assertTrue(g.neighborhood.bands.watched)
        g.cams.fell(50); assertEquals(Cameras.MOST_BODIES, g.cams.bodies)
    }

    @Test fun aLitWindowIsRareAndOnlyAtNightInAHouseSomebodyLivesIn() {
        val g = Game(true)
        val more = (5..30).map { MapHouse(it, 100f + it * 30f, 700f, 55f + it % 5 * 6f, 60f, Vec2(0f, -1f), false) }
        g.neighborhood = hood(11L, more)
        val all = g.neighborhood.houses.filter { !it.base }
        assertTrue(all.any { g.cams.occupied(it) } && all.any { !g.cams.occupied(it) })
        var lit = 0; var chances = 0
        for (day in 1..60) for (hour in Hour.values()) for (h in all) {
            g.camp.day = day; g.camp.hour = hour
            val on = g.cams.window(h)
            if (on) { assertTrue(hour.ordinal >= Hour.NIGHT.ordinal); assertTrue(g.cams.occupied(h)); lit++ }
            if (hour.ordinal >= Hour.NIGHT.ordinal && g.cams.occupied(h)) chances++
        }
        assertTrue(lit > 0 && lit < chances * 0.12f, "$lit of $chances")
        assertFalse(g.cams.window(base))
        // it is a line on the one base camera that looks that way, for the nearest houses only
        assertEquals(Cameras.NEAR, g.cams.neighbours().size)
        assertEquals(Cameras.FRONT_YARD, g.cams.facing(south)); assertEquals(Cameras.YARD, g.cams.facing(MapHouse(90, 500f, 200f, 60f, 60f, Vec2(0f, 1f), false)))
        assertEquals(Cameras.SIDE, g.cams.facing(MapHouse(91, 200f, 410f, 60f, 60f, Vec2(0f, 1f), false))); assertEquals(Cameras.DRIVE, g.cams.facing(MapHouse(92, 800f, 410f, 60f, 60f, Vec2(0f, 1f), false)))
        var told = 0
        for (day in 1..400) { g.camp.day = day; g.camp.hour = Hour.NIGHT
            for (h in g.cams.neighbours()) if (g.cams.window(h)) { told++
                assertTrue(g.cams.notes(g.cams.facing(h)).any { "number ${h.number}" in it })
                assertTrue((1..Cameras.BASE).filter { it != g.cams.facing(h) }.all { c -> g.cams.notes(c).none { "number ${h.number}" in it } }) } }
        assertTrue(told > 0)
        assertEquals("north", Cameras.compass(0f, -5f)); assertEquals("south-east", Cameras.compass(5f, 5f)); assertEquals("west", Cameras.compass(-5f, 0f))
    }

    @Test fun whoIsSaidToBeAtHomeIsWhoTheVisitFinds() {
        val g = Game(true)
        val more = (5..60).map { MapHouse(it, 100f + it * 30f, 700f, 50f + it % 7 * 6f, 55f + it % 3 * 8f, Vec2(0f, -1f), false) }
        g.neighborhood = hood(3L, more); val n = g.neighborhood
        var seen = 0
        for (h in n.houses.filter { !it.base }) {
            val said = g.cams.occupied(h)
            HouseVisit.of(n, h, emptyMap(), emptyList(), listOf("a", "b", "c")) ?: continue
            assertEquals(said, n.bands.home[h.id] != null, "house ${h.id}"); assertEquals(said, g.cams.occupied(h)); if (said) seen++
        }
        assertTrue(seen > 3)
        // once they have been beaten the house is empty, and the camera there says so
        val h = n.houses.first { !it.base && n.bands.home[it.id] != null }
        g.inventory.add(Cameras.ITEM); val cam = g.cams.place(g.inventory.slots.indexOf(Cameras.ITEM), h, "")!!
        assertTrue(g.cams.report(cam).any { "Somebody is living in number ${h.number}" in it })
        n.bands.home[h.id]!!.met = 1; assertTrue(g.cams.report(cam).any { "at home in number ${h.number}" in it })
        n.bands.beaten(n.bands.home[h.id]!!); assertFalse(g.cams.occupied(h)); assertTrue(g.cams.report(cam).any { "stands empty" in it })
    }

    @Test fun aLivedInHouseHasItsDoorOpenSomeDaysAndAnEmptyOneNever() {
        val g = Game(true)
        val more = (5..60).map { MapHouse(it, 100f + it * 30f, 700f, 50f + it % 7 * 6f, 55f + it % 3 * 8f, Vec2(0f, -1f), false) }
        g.neighborhood = hood(3L, more)
        val houses = g.neighborhood.houses.filter { !it.base }
        for (h in houses.filter { !g.cams.occupied(it) }) assertFalse(g.cams.ajar(h))
        for (h in houses.filter { g.cams.comings(it) }) assertTrue(g.cams.ajar(h))
        val quiet = houses.filter { g.cams.occupied(it) && !g.cams.comings(it) }; assertTrue(quiet.isNotEmpty())
        // the same all day, and over a month about half the days open
        val h = quiet.first(); val day = g.cams.ajar(h); g.camp.hour = Hour.NIGHT; assertEquals(day, g.cams.ajar(h))
        val open = (1..200).count { g.camp.day = it; g.cams.ajar(h) }; assertTrue(open in 70..130, "$open")
    }

    @Test fun theComingsAndGoingsThePicturesShowAreWhatTheCameraSays() {
        val g = Game(true)
        val more = (5..60).map { MapHouse(it, 100f + it * 30f, 700f, 50f + it % 7 * 6f, 55f + it % 3 * 8f, Vec2(0f, -1f), false) }
        g.neighborhood = hood(3L, more); val n = g.neighborhood
        var both = 0; var inside = 0; var none = 0
        fun check(h: MapHouse) {
            val said = g.cams.report(PlacedCamera("x", h.id, h.cx, h.cy, 10f)).any { "come and go" in it }
            assertEquals(said, g.cams.comings(h), "house ${h.id}")
            val p = g.cams.prints(h)
            when (p) { Prints.UNTOUCHED -> { assertFalse(g.cams.occupied(h)); none++ }; Prints.BOTH -> { assertTrue(said); both++ }
                Prints.INSIDE -> { assertTrue(g.cams.occupied(h)); assertFalse(said); inside++ } }
        }
        val houses = n.houses.filter { !it.base }
        houses.forEach { check(it) }
        // and the same once the houses have been gone into
        for (h in houses) HouseVisit.of(n, h, emptyMap(), emptyList(), listOf("a", "b", "c"))
        houses.forEach { check(it) }
        assertTrue(none > 0 && inside + both > 0, "$none $inside $both")
        assertFalse(g.cams.comings(base))
        val h = houses.first { n.bands.home[it.id] != null }
        n.bands.home[h.id]!!.met = 1; assertFalse(g.cams.comings(h)); assertEquals(Prints.INSIDE, g.cams.prints(h))
        n.bands.beaten(n.bands.home[h.id]!!); assertEquals(Prints.UNTOUCHED, g.cams.prints(h))
    }

    @Test fun aFlareIsANightThingThatMarksOneHouseForADay() {
        val g = Game(); g.neighborhood = hood()
        g.cams.section(always); assertNull(g.cams.flare)                      // not by day
        g.camp.hour = Hour.NIGHT; g.cams.section(never); assertNull(g.cams.flare)
        g.cams.section(always)
        val f = assertNotNull(g.cams.flare)
        assertEquals(south.id, f.house); assertEquals("south", f.bearing); assertEquals(40, f.metres); assertTrue(f.armed); assertEquals(g.camp.day + 1, f.until)
        assertTrue(g.notices.any { "flare" in it && "south" in it })
        assertNotNull(g.cams.flareAt(south)); assertNull(g.cams.flareAt(far)); assertNull(g.cams.claim(far, always))
        // only one at a time; what was left there is good, and taking it ends it
        g.cams.section(always); assertSame(f, g.cams.flare)
        val bag = g.inventory.count
        assertNotNull(g.cams.claim(south, always)); assertEquals(bag + Cameras.FLARE_LOOT, g.inventory.count); assertNull(g.cams.flare)
        // left alone it is over after the next day
        g.cams.section(always); assertNotNull(g.cams.flare); g.camp.day += 1; assertNotNull(g.cams.flare); g.camp.day += 1; assertNull(g.cams.flare)
        // none in the full-party game
        val full = Game(true); full.neighborhood = hood(); full.camp.hour = Hour.NIGHT; full.cams.section(always); assertNull(full.cams.flare)
    }

    @Test fun aCameraIsPlacedFromTheBagNamedReadAndTakenDownForASection() {
        val g = Game(true); g.neighborhood = hood()
        assertTrue(g.inventory.add(Cameras.ITEM)); val slot = g.inventory.slots.indexOf(Cameras.ITEM)
        assertFalse(g.cams.canPlace(slot, base)); assertFalse(g.cams.canPlace(0, south)); assertNull(g.cams.place(0, south, "x"))
        val hour = g.camp.hour
        val cam = assertNotNull(g.cams.place(slot, south, "  Corner of the long street  "))
        assertEquals("Corner of the lo", cam.name); assertEquals(south.id, cam.house); assertEquals(hour, g.camp.hour)
        assertTrue(g.inventory.slots.none { it === Cameras.ITEM }); assertSame(cam, g.cams.at(south)); assertEquals(listOf(cam), g.cams.placed)
        // one to a house; a name left empty is the house's number
        g.inventory.add(Cameras.ITEM); val again = g.inventory.slots.indexOf(Cameras.ITEM)
        assertNull(g.cams.place(again, south, "two")); val other = g.cams.place(again, far, " ")!!
        assertEquals("House ${far.number}", other.name)
        // the farther from the base, the weaker the signal
        assertTrue(cam.metres > 20f && cam.metres < 40f); assertTrue(other.metres > cam.metres); assertTrue(other.signal < cam.signal && cam.signal < 1f && other.signal >= Cameras.WEAKEST)
        // it reads its own street: the base's weather, the dead within a step of the base's, and says who comes and goes
        for (day in 1..40) { g.camp.day = day
            val o = g.cams.local(cam); assertEquals(g.outlook.rain, o.rain); assertTrue(kotlin.math.abs(o.dead.ordinal - g.outlook.dead.ordinal) <= 1)
            assertEquals(o.dead, g.cams.local(cam).dead) }
        assertTrue((1..40).map { g.camp.day = it; g.cams.local(cam).dead }.toSet().size > 1)
        g.camp.day = 1
        assertTrue(g.cams.report(cam).size >= 2); assertTrue(g.cams.report(cam).any { "number ${south.number}" in it })
        // houses near it go by it, the rest by the base
        assertSame(cam, g.cams.covering(south)); assertSame(cam, g.cams.covering(beside)); assertNull(g.cams.covering(MapHouse(9, 100f, 700f, 60f, 60f, Vec2(0f, 1f), false)))
        assertEquals(g.cams.local(cam).dead, g.cams.over(beside).dead); assertSame(g.outlook, g.cams.over(MapHouse(9, 100f, 700f, 60f, 60f, Vec2(0f, 1f), false)))
        g.depart(beside); g.arrive()
        // in a herd every street is the same
        g.outlook = Outlook(Rain.CLEAR, Dead.SWARM, false, herd = true); assertSame(g.outlook, g.cams.local(cam)); g.outlook = Outlook.calm
        // taking it down is a section, needs room in the bag, and cannot be done at midnight
        g.camp.hour = Hour.MORNING
        assertTrue(g.cams.remove(cam)); assertEquals(Hour.AFTERNOON, g.camp.hour); assertTrue(g.inventory.slots.any { it === Cameras.ITEM }); assertNull(g.cams.at(south))
        assertFalse(g.cams.remove(cam))
        g.camp.hour = Hour.MIDNIGHT; assertFalse(g.cams.remove(other)); assertEquals(listOf(other), g.cams.placed)
    }

    @Test fun aBaseCameraRarelyGoesDarkAndIsMendedWithPartsAndASection() {
        val g = Game()
        // a storm may take one out
        g.outlook = Outlook(Rain.STORM, Dead.FEW, false)
        g.cams.section(never); assertTrue(g.cams.broken.isEmpty())
        g.cams.section(always); assertEquals(setOf(1), g.cams.broken); assertTrue(g.notices.any { "CAM 01" in it })
        // and so may a scout nobody dealt with, on his way off
        assertTrue(until(g) { it.lurker == Game.Lurk.SCOUT })
        // the sections waited through may have put every front camera out already
        g.cams.out.removeAll(Cameras.FRONT.toSet())
        val n = g.cams.broken.size; g.cams.before(never); assertEquals(n, g.cams.broken.size)
        g.cams.before(always); assertEquals(n + 1, g.cams.broken.size); assertTrue(g.cams.broken.any { it in Cameras.FRONT })
        // mending: two parts and a section
        val cam = g.cams.broken.first { it in Cameras.FRONT }
        g.stash.removeAll { it.kind == ItemKind.PART }; assertFalse(g.cams.mend(cam))
        repeat(Cameras.REPAIR) { g.stash.add(part()) }
        val hour = g.camp.hour; assertFalse(g.cams.mend(Cameras.YARD.takeIf { it !in g.cams.broken } ?: 99))
        val said = g.notices.size; assertTrue(g.cams.mend(cam))
        // the section the mending takes may be a storm that puts one out again; then the notice says so
        assertTrue(cam !in g.cams.broken || g.notices.size > said); assertEquals(0, g.camp.parts(g.stash)); assertEquals(hour.ordinal + 1, g.camp.hour.ordinal)
        // neither happens in the full-party game
        val full = Game(true); full.outlook = Outlook(Rain.STORM, Dead.FEW, false); full.cams.section(always); assertTrue(full.cams.broken.isEmpty())
    }

    @Test fun aCameraUnitIsFoundSeldomOrBuiltOnceTheOpticsAreIn() {
        val g = Game()
        assertTrue(Cameras.hidden(always, g)); assertFalse(Cameras.hidden(never, g)); assertFalse(Cameras.hidden(always, Game(true)))
        assertEquals("camera_unit", Cameras.ITEM.id); assertTrue(File("../app/src/main/assets/items/${Cameras.ITEM.sprite}.png").exists())
        repeat(Cameras.PARTS + 2) { g.stash.add(part()) }
        assertFalse(g.cams.assemble())                                         // no optics yet
        assertTrue(g.build(Upgrade.OPTICS)); val hour = g.camp.hour
        g.stash.removeAll { it.kind == ItemKind.PART }; repeat(Cameras.PARTS - 1) { g.stash.add(part()) }; assertFalse(g.cams.assemble())
        g.stash.add(part()); assertTrue(g.cams.assemble())
        assertTrue(g.stash.any { it === Cameras.ITEM }); assertEquals(0, g.camp.parts(g.stash)); assertEquals(hour.ordinal + 1, g.camp.hour.ordinal)
    }

    @Test fun oneOfThePartyAtTheMonitorsMissesNothing() {
        repeat(20) {
            val g = Game(true)
            assertFalse(g.watched)
            // whoever leads is the one who goes out, and does not count
            g.cams.post(g.player); assertTrue(g.cams.sentry(g.player)); assertFalse(g.watched); g.cams.post(g.player); assertFalse(g.cams.sentry(g.player))
            val jill = g.party[1]; assertTrue(g.cams.post(jill)); assertTrue(g.watched)
            assertTrue(until(g) { it.lurker != null }); val who = g.lurker!!
            // said at once, and in the morning's log however the coin falls
            assertTrue(g.notices.any { who.seen in it })
            while (g.canAct) g.spend(); g.newDay()
            assertTrue(who.missed in g.log)
            // off the monitors, down, or out in front, they are not watching
            g.lead(jill); assertFalse(g.watched); g.lead(g.party[0]); assertTrue(g.watched)
            jill.health = 0; assertFalse(g.watched); jill.health = 50
            assertFalse(g.cams.post(jill)); assertFalse(g.watched)
        }
    }

    @Test fun nothingWandersIntoTheYardWhileTheFenceHolds() {
        val world = World.parse(File("../app/src/main/assets/feeds/world.json").readText())
        assertTrue(world.spawns.none { it.area == "back" })
        val sim = Simulation(world, listOf(ActorModel("z", 1f)), java.util.Random(5))
        val back = world.area("back")
        val stray = sim.spawnAt("back", back.exits.getValue("lawn"), autonomous = true)
        val put = sim.spawnAt("back", back.exits.getValue("lawn"), autonomous = false)
        sim.closed = setOf("back")
        // what had wandered in is put out; somebody placed there by hand stays
        assertFalse(stray in sim.actors); assertTrue(put in sim.actors)
        sim.target = 10; repeat(10) { sim.spawnAnywhere() }
        repeat(9000) { sim.update(0.1f); assertTrue(sim.actors.none { it.autonomous && it.area.id == "back" }) }
        // with the fence down they find their way in
        sim.closed = emptySet(); var inside = false
        repeat(40000) { if (!inside) { sim.update(0.1f); inside = sim.actors.any { it.autonomous && it.area.id == "back" } } }
        assertTrue(inside)
    }
}
