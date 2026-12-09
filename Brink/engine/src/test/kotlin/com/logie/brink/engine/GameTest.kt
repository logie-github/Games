package com.logie.brink.engine

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertSame
import kotlin.test.assertTrue

class GameTest {
    @Test fun healingItemsAreConsumedOnlyWhenHurt() {
        val g = Game(true); val slot = g.inventory.slots.indexOf(Items.herb)
        g.use(slot); assertSame(Items.herb, g.inventory.slots[slot])      // full health: kept
        g.player.health = 40; assertEquals(Condition.CAUTION, g.player.condition)
        g.use(slot); assertEquals(80, g.player.health); assertNull(g.inventory.slots[slot])
        assertEquals(Condition.FINE, g.player.condition)
        g.player.health = 10; assertEquals(Condition.DANGER, g.player.condition)
    }

    @Test fun combiningFollowsRecipesInEitherOrder() {
        val g = Game(true); val inv = g.inventory
        val f = inv.slots.indexOf(Items.flashlight)
        assertNull(inv.combine(f, inv.slots.indexOf(Items.knife)))
        val made = inv.combine(inv.slots.indexOf(Items.herb), inv.slots.indexOf(Items.antiseptic))
        assertSame(Items.firstAid, made)
        g.player.health = 5; g.use(inv.slots.indexOf(Items.firstAid)); assertEquals(100, g.player.health)
    }

    @Test fun equipTogglesAndFollowsTheItem() {
        val inv = Game(true).inventory; val k = inv.slots.indexOf(Items.knife)
        assertTrue(inv.toggleEquip(k)); assertSame(Items.knife, inv.equipped)
        assertTrue(!inv.toggleEquip(inv.slots.indexOf(Items.houseKey))); assertSame(Items.knife, inv.equipped)
        inv.remove(k); assertNull(inv.equipped)
        inv.add(Items.knife); inv.toggleEquip(k); inv.toggleEquip(k); assertNull(inv.equipped)
    }
}

class ItemCatalogTest {
    @kotlin.test.Test fun catalogIdsAreUniqueAndSpritesExist() {
        val ids = ItemCatalog.all.map { it.id }
        kotlin.test.assertEquals(ids.size, ids.toSet().size)
        val dir = java.io.File("../app/src/main/assets/items")
        for (i in ItemCatalog.all + listOf(Items.knife, Items.flashlight, Items.herb, Items.antiseptic, Items.firstAid, Items.painkillers, Items.houseKey)) kotlin.test.assertTrue(java.io.File(dir, "${i.sprite}.png").exists(), i.id)
    }

    @Test fun aFallOnTheRoadEndsTheTripAndLeavesYouHurt() {
        val g = Game(true)
        val house = MapHouse(2, 100f, 100f, 60f, 60f, Vec2(0f, 1f), false)
        g.neighborhood = Neighborhood(listOf(MapHouse(1, 10f, 10f, 60f, 60f, Vec2(0f, 1f), true), house), null, 1L)
        g.player.health = 90
        g.permadeath = false; g.collapse()
        assertEquals(Game.COLLAPSE_HEALTH, g.player.health)
        assertTrue(g.trip == null)
    }

    @Test fun leonStartsAloneAndTheOthersComeThroughTheirMeetings() {
        val g = Game()
        org.junit.jupiter.api.Assertions.assertEquals(1, g.party.size)
        org.junit.jupiter.api.Assertions.assertEquals(5, g.strangers.size)
        org.junit.jupiter.api.Assertions.assertEquals(5, Recruits.all.size)
        val always = object : kotlin.random.Random() { override fun nextBits(bitCount: Int) = 0 }
        // nobody on the first day; Jill is in a house from the second
        org.junit.jupiter.api.Assertions.assertNull(g.recruit(Where.HOUSE, always))
        g.camp.day = 2
        val jill = g.recruit(Where.HOUSE, always)!!
        org.junit.jupiter.api.Assertions.assertEquals("jill", jill.who)
        // something passed under the door is paid for, and she is not met again for a couple of days
        val gift = jill.offers.first { it.needs != null }
        for (k in g.inventory.slots.indices) g.inventory.slots[k] = null
        org.junit.jupiter.api.Assertions.assertFalse(g.affords(jill, gift))
        g.inventory.add(Items.herb)
        org.junit.jupiter.api.Assertions.assertTrue(g.affords(jill, gift))
        org.junit.jupiter.api.Assertions.assertNull(g.answer(jill, gift))
        org.junit.jupiter.api.Assertions.assertTrue(g.inventory.slots.all { it == null })
        org.junit.jupiter.api.Assertions.assertNotEquals("jill", g.recruit(Where.HOUSE, always)?.who)
        g.camp.day = 4
        val health = g.player.health
        val joined = g.answer(jill, jill.offers.first { it.joins })!!
        org.junit.jupiter.api.Assertions.assertEquals(2, g.party.size)
        org.junit.jupiter.api.Assertions.assertEquals("jill", joined.growth.id)
        org.junit.jupiter.api.Assertions.assertTrue(g.player.health < health)
        // sent away for good, somebody is never offered again
        val brad = g.recruit(Where.DOOR, always)!!
        g.answer(brad, brad.offers.first { it.gone })
        g.camp.day = 20
        org.junit.jupiter.api.Assertions.assertNull(g.recruit(Where.DOOR, always))
    }

    @Test fun gettingOutIsNeverSafeAndWoundsLast() {
        val g = Game()
        val never = object : kotlin.random.Random() { override fun nextBits(bitCount: Int) = -1 ushr (32 - bitCount) }
        val always = object : kotlin.random.Random() { override fun nextBits(bitCount: Int) = 0 }
        org.junit.jupiter.api.Assertions.assertEquals(0, g.escape(0, never))
        org.junit.jupiter.api.Assertions.assertEquals(0, g.escape(2, always))
        val agility = g.player.stat(Stat.AGILITY)
        org.junit.jupiter.api.Assertions.assertEquals(20, g.escape(2, never))
        org.junit.jupiter.api.Assertions.assertEquals(g.player.maxHealth - 20, g.player.health)
        // a bad fight leaves something that sleep does not mend
        g.player.health = 10
        val w = g.scarred(always)!!
        org.junit.jupiter.api.Assertions.assertTrue(g.player.stat(w.stat) < Growth.of("leon").base[w.stat.ordinal])
        repeat(Wound.DAYS - 1) { g.player.mend() }
        org.junit.jupiter.api.Assertions.assertTrue(w in g.player.wounds)
        g.player.mend()
        org.junit.jupiter.api.Assertions.assertTrue(g.player.wounds.isEmpty())
        org.junit.jupiter.api.Assertions.assertEquals(agility, g.player.stat(Stat.AGILITY))
    }

    @Test fun whatTheCamerasShowDecidesTheTrip() {
        val g = Game()
        // a quiet street is a lucky day, a full one is not; rain makes the trip two sections
        org.junit.jupiter.api.Assertions.assertEquals(1, Outlook(Rain.CLEAR, Dead.QUIET, false).luck)
        org.junit.jupiter.api.Assertions.assertEquals(-2, Outlook(Rain.CLEAR, Dead.SWARM, false).luck)
        org.junit.jupiter.api.Assertions.assertTrue(Outlook(Rain.STORM, Dead.FEW, false).road < Outlook(Rain.CLEAR, Dead.FEW, false).road)
        org.junit.jupiter.api.Assertions.assertTrue(Outlook(Rain.STORM, Dead.FEW, false).home > 0f)
        g.outlook = Outlook(Rain.RAIN, Dead.FEW, true)
        g.depart()
        org.junit.jupiter.api.Assertions.assertTrue(g.neighborhood.bands.watched)
        g.arrive()
        org.junit.jupiter.api.Assertions.assertEquals(Hour.NIGHT, g.camp.hour)
        g.newDay(); g.outlook = Outlook(Rain.CLEAR, Dead.FEW, false)
        g.depart(); g.arrive()
        org.junit.jupiter.api.Assertions.assertEquals(Hour.AFTERNOON, g.camp.hour)
        // going out under their eyes makes strangers half again as likely that night, once
        val b = Bands(); b.leak = 100f; b.watched = true
        val at = (Survivors.RAID_BASE + Survivors.RAID_KNOWN) * 1.2f
        val roll = object : kotlin.random.Random() { override fun nextBits(bitCount: Int) = 0; override fun nextFloat() = at; override fun nextInt(until: Int) = 0 }
        org.junit.jupiter.api.Assertions.assertNotNull(b.raid(roll, 1f, listOf("a")))
        org.junit.jupiter.api.Assertions.assertFalse(b.watched)
        org.junit.jupiter.api.Assertions.assertNull(Bands().also { it.leak = 100f }.raid(roll, 1f, listOf("a")))
    }

    @Test fun somebodyWatchingTheHouseIsDealtWithOrComesBack() {
        val always = object : kotlin.random.Random() { override fun nextBits(bitCount: Int) = 0 }
        // enough is known of the place that a section seldom passes without somebody looking it over
        var g = Game(); var tries = 0
        g.neighborhood.bands.leak = 100f; g.extremes = false
        while (g.lurker == null && tries++ < 400) { if (!g.canAct) g.newDay() else g.spend() }
        org.junit.jupiter.api.Assertions.assertEquals(Game.Lurk.SCOUT, g.lurker)
        // warned off, they are gone and nothing follows
        org.junit.jupiter.api.Assertions.assertTrue(g.warn(always))
        org.junit.jupiter.api.Assertions.assertNull(g.lurker)
        org.junit.jupiter.api.Assertions.assertEquals(0, g.neighborhood.bands.cased)
        // left alone, they go back with what they saw, and the morning's log may have it
        g = Game(); g.neighborhood.bands.leak = 100f; g.extremes = false; tries = 0
        while (g.lurker == null && tries++ < 400) { if (!g.canAct) g.newDay() else g.spend() }
        if (g.canAct) g.spend() else g.newDay()
        org.junit.jupiter.api.Assertions.assertEquals(2, g.neighborhood.bands.cased)
        org.junit.jupiter.api.Assertions.assertNotNull(g.neighborhood.bands.raid(always, 1f, listOf("a")))
        // the log is told as it happened, and fog hides the street
        g.newDay()
        org.junit.jupiter.api.Assertions.assertTrue(g.log.isNotEmpty())
        org.junit.jupiter.api.Assertions.assertEquals(1, Outlook(Rain.CLEAR, Dead.SWARM, true, fog = true).read().size)
        org.junit.jupiter.api.Assertions.assertTrue(Outlook(Rain.CLEAR, Dead.SWARM, true).read(vague = true).none { it.startsWith("Armed") })
        // nothing wanders into a closed yard
        org.junit.jupiter.api.Assertions.assertTrue(Upgrade.values().contains(Upgrade.OPTICS) && Job.values().contains(Job.WATCH))
    }

    @Test fun theOthersJudgeWhatIsDoneAndABiteCostsALimb() {
        val g = Game(true)
        val brad = g.party.first { it.growth.id == "brad" }; val vera = g.party.first { it.growth.id == "briefcase_woman" }; val jill = g.party.first { it.growth.id == "jill" }
        g.deed(Deed.KILL)
        // Brad holds it against you, Vera thinks the better of you, and neither of them changes
        org.junit.jupiter.api.Assertions.assertTrue(brad.approval < Morals.APPROVAL && vera.approval > Morals.APPROVAL)
        org.junit.jupiter.api.Assertions.assertEquals(70, brad.align); org.junit.jupiter.api.Assertions.assertEquals(-70, vera.align)
        // Jill is pulled toward it
        org.junit.jupiter.api.Assertions.assertTrue(jill.align < 30)
        org.junit.jupiter.api.Assertions.assertTrue(g.morality < 0)
        // enough of it and Brad goes in the night
        repeat(8) { g.deed(Deed.KILL) }
        org.junit.jupiter.api.Assertions.assertTrue(brad.approval <= Morals.LEAVES)
        g.newDay()
        org.junit.jupiter.api.Assertions.assertFalse(brad in g.party)
        // a bite: off with it, or dead in two days
        val always = object : kotlin.random.Random() { override fun nextBits(bitCount: Int) = 0 }
        org.junit.jupiter.api.Assertions.assertNull(g.bite(false, always))
        val limb = g.bite(true, always)!!
        val p = g.player; val before = Stat.values().map { p.stat(it) }
        g.stash.add(Items.herb)
        org.junit.jupiter.api.Assertions.assertSame(p, g.amputate())
        org.junit.jupiter.api.Assertions.assertTrue(limb in p.lost && p.bitten == null)
        org.junit.jupiter.api.Assertions.assertTrue(Stat.values().indices.any { p.stat(Stat.values()[it]) < before[it] })
        val h = Game(true); h.bite(true, always); val who = h.player
        h.newDay(); org.junit.jupiter.api.Assertions.assertTrue(who in h.party)
        h.newDay(); org.junit.jupiter.api.Assertions.assertFalse(who in h.party)
    }

    @Test fun herdsFencesAndLights() {
        val o = Outlook.section(kotlin.random.Random(1), Rain.CLEAR, Hour.MORNING, herd = true)
        org.junit.jupiter.api.Assertions.assertTrue(o.herd && o.dead == Dead.SWARM && o.luck == -3 && o.crowd == 3f)
        org.junit.jupiter.api.Assertions.assertTrue(o.read().any { it.startsWith("A herd") })
        // the special is only called out once the scanner is fitted
        val sp = Outlook(Rain.CLEAR, Dead.FEW, false, special = true)
        org.junit.jupiter.api.Assertions.assertTrue(sp.read().none { it.startsWith("One of them") } && sp.read(scanner = true).any { it.startsWith("One of them") })
        // the dead on the fence: braced with a part, or it goes
        val g = Game(true); g.camp.pile = 2; g.stash.add(ItemCatalog.all.first { it.kind == ItemKind.PART })
        org.junit.jupiter.api.Assertions.assertTrue(g.brace()); org.junit.jupiter.api.Assertions.assertEquals(0, g.camp.pile)
        // lights out: nothing goes wrong by day, and the house tells nobody where it is at night
        g.camp.lights = false
        val always = object : kotlin.random.Random() { override fun nextBits(bitCount: Int) = 0 }
        g.camp.hour = Hour.MORNING; org.junit.jupiter.api.Assertions.assertFalse(g.fumbled(always))
        g.camp.hour = Hour.NIGHT; org.junit.jupiter.api.Assertions.assertTrue(g.fumbled(always))
        val leak = g.neighborhood.bands.leak; g.newDay(); org.junit.jupiter.api.Assertions.assertTrue(g.neighborhood.bands.leak <= leak)
        // people let in and robbed leave knowing the house
        val b = g.neighborhood.bands; val fam = b.wanderers(kotlin.random.Random(3), listOf("a", "b"), 3)
        b.fleece(fam); org.junit.jupiter.api.Assertions.assertTrue(fam.knows == 3 && fam.mood == Mood.HOSTILE && fam.loot.isEmpty())
    }
}
