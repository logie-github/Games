package com.logie.brink.engine

import kotlin.random.Random
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class HoldingsTest {
    /** Never an event in the night, never a scavenger's find. */
    private val quiet = object : Random() { override fun nextBits(bitCount: Int) = 0; override fun nextFloat() = 0.99f }
    private val bullets = ItemCatalog.get("hand_gun_bullets")!!
    private val part = ItemCatalog.all.first { it.kind == ItemKind.PART }
    /** The full party, the weather mild, the stash holding only [things]. */
    private fun game(vararg things: ItemType) = Game(true).also { it.stash.clear(); it.stash.addAll(things) }

    @Test fun theBasesNumbersComeFromTheStashAndWhatIsBuilt() {
        val g = game(part, part)
        assertTrue(g.build(Upgrade.BARRICADES))
        g.stash.addAll(listOf(Gear.handgun, bullets, bullets, Supplies.tin, Items.firstAid, Gear.bandages, Supplies.batteries, Gear.fuel, Gear.toolKit,
            Gear.books, Gear.radio, Gear.binoculars))
        val stock = Holdings.stock(g.stash)
        assertEquals(mapOf(BaseStat.DEFENCE to 4, BaseStat.FOOD to 2, BaseStat.MEDICINE to 4, BaseStat.POWER to 3, BaseStat.TOOLS to 3, BaseStat.COMFORT to 2,
            BaseStat.WATCH to 3), stock)
        // what is built is added for the readout: two a level of barricades
        val all = Holdings.of(g)
        assertEquals(6, all[BaseStat.DEFENCE]); assertEquals(stock[BaseStat.WATCH], all[BaseStat.WATCH])
        // what is in the bag is out of the door and counts for nothing
        g.inventory.add(Gear.shotgun); assertEquals(6, Holdings.of(g)[BaseStat.DEFENCE])
        // each kind says what it adds
        assertEquals("DEF+2", Holdings.tag(Gear.handgun)); assertEquals("CMF+1 WCH+1", Holdings.tag(Gear.radio))
        assertEquals("", Holdings.tag(ItemCatalog.get("small_key")!!)); assertEquals("DEF+1 TLS+1", Holdings.tag(Gear.crowbar))
        assertEquals("FOOD+2", Holdings.tag(Gear.water)); assertEquals("MED+3", Holdings.tag(Items.firstAid))
    }

    @Test fun defenceHoldsTheHouseAndPutsRaidersOff() {
        val g = game(); g.lead(g.party[0], g.party[1])
        val before = Raids.defence(g); val ease = g.raidEase
        // a handgun and two boxes for it: four points, one more defender, raids a twentieth less likely
        g.stash.addAll(listOf(Gear.handgun, bullets, bullets))
        assertEquals(before + 1f, Raids.defence(g)); assertEquals(ease * 0.95f, g.raidEase, 1e-4f)
        // no more than three defenders' worth, and raids never under seven tenths as likely for it
        repeat(10) { g.stash.add(Gear.shotgun) }
        assertEquals(before + Holdings.GUARD_MAX, Raids.defence(g)); assertEquals(ease * Holdings.DETER_FLOOR, g.raidEase, 1e-4f)
    }

    @Test fun foodIsWhatTheHouseholdEats() {
        val g = Game().also { it.extremes = false; it.stash.clear(); it.stash.add(Gear.water); it.stash.add(Supplies.tin) }
        assertEquals(4, Holdings.of(g)[BaseStat.FOOD]); assertEquals(Supplies.PORTIONS * 2, g.supplies.portions(g.stash))
        g.newDay(quiet); assertTrue(!g.camp.hungry); assertEquals(3, Holdings.of(g)[BaseStat.FOOD])
    }

    @Test fun medicineInTheStashHealsMoreOvernight() {
        val plain = game(Supplies.tin); val kept = game(Supplies.tin, Items.firstAid, Items.firstAid)
        assertEquals(0, Holdings.mending(plain.stash)); assertEquals(4, Holdings.mending(kept.stash))
        for (g in listOf(plain, kept)) { for (p in g.party) p.health = 10; g.newDay(quiet) }
        assertEquals(plain.player.health + 4, kept.player.health)
        // ten at most
        assertEquals(Holdings.MEND_MAX, Holdings.mending(List(30) { Items.firstAid }))
    }

    @Test fun powerChargesTheFlashlightOvernight() {
        val g = game(Supplies.tin, Supplies.batteries, Gear.fuel); g.supplies.charge = 0
        g.newDay(quiet); assertEquals(6, g.supplies.charge)
        val none = game(Supplies.tin); none.supplies.charge = 0; none.newDay(quiet); assertEquals(0, none.supplies.charge)
    }

    @Test fun toolsCutWhatABuildCostsAndHelpTheScavengers() {
        val g = game(part, part); assertTrue(g.build(Upgrade.BARRICADES)); g.camp.hour = Hour.MORNING
        assertEquals(4, g.camp.cost(Upgrade.BARRICADES, g.stash))
        g.stash.add(Gear.toolKit); assertEquals(3, g.camp.cost(Upgrade.BARRICADES, g.stash)); assertEquals(1.15f, Holdings.work(g.stash), 1e-4f)
        g.stash.add(ItemCatalog.get("power_drill")!!); g.stash.add(Gear.rope); assertEquals(2, g.camp.cost(Upgrade.BARRICADES, g.stash))
        assertEquals(1.2f, Holdings.work(g.stash), 1e-4f)
        // a build takes only what it costs now
        g.stash.addAll(List(3) { part }); assertTrue(g.build(Upgrade.BARRICADES)); assertEquals(1, g.stash.count { it === part })
        // never under one part
        assertEquals(1, Camp().cost(Upgrade.WORKSHOP, List(9) { Gear.toolKit }))
    }

    @Test fun comfortRaisesWhereMoraleSettles() {
        val plain = game(); val cosy = game(Gear.books, Gear.books, Gear.clothes, Gear.radio, Gear.razor, Gear.books)
        assertEquals(6, Holdings.ease(cosy.stash)); cosy.stash.add(Gear.books); assertEquals(Holdings.EASE_MAX, Holdings.ease(cosy.stash))
        for (g in listOf(plain, cosy)) { g.supplies.morale = Supplies.BASE; g.supplies.night(g, false, false) }
        assertEquals(plain.supplies.morale + Supplies.DRIFT, cosy.supplies.morale)
    }

    @Test fun watchingGearCatchesWhatNobodyWasWatchingFor() {
        assertEquals(0.5f, Holdings.notice(emptyList())); assertEquals(0.8f, Holdings.notice(listOf(Gear.binoculars, Gear.radio)), 1e-4f)
        assertEquals(Holdings.NOTICE_MAX, Holdings.notice(List(9) { Gear.binoculars }))
        // a street that knows the house: scouts come often, and nobody sits at the monitors; with field glasses kept, more of them reach the log
        fun logged(vararg things: ItemType): Int {
            val g = game(*things); g.load(mapOf("sky" to "12345")); var n = 0
            repeat(300) {
                g.neighborhood.bands.leak = 100f
                while (g.canAct) g.spend()
                g.stash.add(Supplies.tin); g.newDay(quiet); n += g.log.count { it == Game.Lurk.SCOUT.missed }
            }
            return n
        }
        val plain = logged(); val sharp = logged(Gear.binoculars, Gear.binoculars)
        assertTrue(plain > 20, "$plain"); assertTrue(sharp > plain * 1.3, "$plain, $sharp")
    }
}
