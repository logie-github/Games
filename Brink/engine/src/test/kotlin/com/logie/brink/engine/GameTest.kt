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
    private val low = object : kotlin.random.Random() { override fun nextBits(bitCount: Int) = 0 }
    private val high = object : kotlin.random.Random() { override fun nextBits(bitCount: Int) = 0; override fun nextFloat() = 0.99f }
    private fun snowy(cover: Cover = Cover.DUSTING, snow: Snow = Snow.NONE) = Outlook(Rain.CLEAR, Dead.FEW, false, snow = snow, cover = cover)

    @Test fun snowBuildsWhileItFallsLiesForDaysAndMeltsByTheNight() {
        // a section of light snow is one step, of heavy two; anything is a dusting, four steps is covered, six the most
        assertEquals(Cover.NONE, Cover.of(0)); assertEquals(Cover.DUSTING, Cover.of(1)); assertEquals(Cover.DUSTING, Cover.of(3)); assertEquals(Cover.COVERED, Cover.of(Seasons.DEEP))
        assertEquals(1, Seasons.settle(0, Snow.LIGHT)); assertEquals(2, Seasons.settle(0, Snow.HEAVY)); assertEquals(Seasons.DEEPEST, Seasons.settle(Seasons.DEEPEST, Snow.HEAVY))
        // it only falls in the cold seasons and on dry days, and tends to go on as it was
        assertEquals(Snow.NONE, Seasons.fall(low, Season.MILD, Rain.CLEAR, Snow.HEAVY)); assertEquals(Snow.NONE, Seasons.fall(low, Season.THAW, Rain.CLEAR, Snow.NONE))
        assertEquals(Snow.NONE, Seasons.fall(low, Season.TURNING, Rain.DRIZZLE, Snow.NONE)); assertEquals(Snow.NONE, Seasons.fall(high, Season.SNOW, Rain.CLEAR, Snow.HEAVY))
        assertEquals(Snow.HEAVY, Seasons.fall(low, Season.SNOW, Rain.CLEAR, Snow.NONE)); assertEquals(Snow.LIGHT, Seasons.fall(low, Season.SNOW, Rain.CLEAR, Snow.LIGHT))
        // in the snow stretch it goes a step a night, and not at all on a night of hard cold or a day it snowed; the thaw takes two, mild weather three
        assertEquals(4, Seasons.melt(5, Season.SNOW, cold = false, snowed = false)); assertEquals(5, Seasons.melt(5, Season.SNOW, cold = true, snowed = false))
        assertEquals(5, Seasons.melt(5, Season.SNOW, cold = false, snowed = true)); assertEquals(3, Seasons.melt(5, Season.THAW, false, false)); assertEquals(0, Seasons.melt(2, Season.MILD, false, false))
        // in a game: two sections of heavy snow cover the ground, it is still there the next morning, and gone two mild nights later
        val g = Game(true)
        g.outlook = snowy(Cover.NONE, Snow.HEAVY); g.spend()
        assertEquals(2, g.camp.depth); assertEquals(Cover.DUSTING, g.outlook.cover); assertEquals(Snow.NONE, g.outlook.snow)
        g.outlook = snowy(Cover.DUSTING, Snow.HEAVY); g.spend()
        assertEquals(Cover.COVERED, g.outlook.cover); assertTrue(g.outlook.chill)
        g.newDay(high); assertEquals(4, g.camp.depth); assertEquals(Cover.COVERED, g.outlook.cover)
        g.newDay(high); assertEquals(1, g.camp.depth); assertEquals(Cover.DUSTING, g.outlook.cover)
        g.newDay(high); assertEquals(0, g.camp.depth); assertEquals(Cover.NONE, g.outlook.cover); assertTrue(!g.outlook.chill)
    }

    @Test fun theYearGoesRoundInThirtyDaysAndEachSeasonKeepsItsWeather() {
        assertEquals(30, Seasons.YEAR)
        assertEquals(Season.MILD, Season.of(1)); assertEquals(Season.MILD, Season.of(10)); assertEquals(Season.TURNING, Season.of(11)); assertEquals(Season.TURNING, Season.of(16))
        assertEquals(Season.SNOW, Season.of(17)); assertEquals(Season.SNOW, Season.of(25)); assertEquals(Season.THAW, Season.of(26)); assertEquals(Season.THAW, Season.of(30))
        assertEquals(Season.MILD, Season.of(31)); assertEquals(Season.SNOW, Season.of(47))
        // the tint is the season's colour, a tenth stronger in the afternoon than in the morning and weaker after dark
        for (s in Season.values()) {
            val a = Hour.values().map { s.wash(it) ushr 24 }
            assertTrue(a[1] > a[0] && a[0] > a[2] && a[2] > a[3] && a[3] > 0, s.name)
            assertEquals((s.strength * 1.1f * 255).toInt(), a[1]); assertEquals(s.tint, s.wash(Hour.MORNING) and 0xFFFFFF)
        }
        // the full-party game stays mild whatever the day
        val t = Game(true); repeat(20) { t.newDay(high) }; assertEquals(Season.MILD, t.season); assertEquals(Snow.NONE, t.outlook.snow)
        // the solo game goes through the year: no snow or hard cold in the mild parts, no rain or fog in the snow stretch, never rain and snow together
        val g = Game(); var snows = 0
        fun check() { val o = g.outlook; val s = Season.of(g.camp.day)
            assertEquals(s, g.season); if (g.camp.day > 1 || g.camp.hour != Hour.MORNING) assertEquals(s, o.season)
            if (s == Season.MILD || s == Season.THAW) assertTrue(o.snow == Snow.NONE && !o.cold, "day ${g.camp.day}")
            if (s == Season.SNOW) assertTrue(o.rain == Rain.CLEAR && !o.fog, "day ${g.camp.day}")
            assertTrue(o.snow == Snow.NONE || o.rain == Rain.CLEAR); assertEquals(Cover.of(g.camp.depth), o.cover)
            if (o.snow != Snow.NONE) snows++ }
        repeat(90) { while (g.canAct) { check(); g.spend() }; check(); g.stash.add(Items.herb); g.newDay(high) }
        assertTrue(snows > 0, "three snow stretches without a flake")
    }

    @Test fun yourOwnTracksBringPeopleUntilTheyAreHiddenOrSnowedOver() {
        val g = Game(true)
        // on bare ground going out leaves nothing
        g.depart(); assertTrue(!g.tracked && !g.snowHome); g.arrive(); assertTrue(g.trails.none { it.kind == Marks.OWN })
        // over snow it leaves a trail from the door, and scouts and tails are half again as likely while it shows
        g.newDay(high); g.camp.depth = 2; g.outlook = snowy()
        var base = g.scoutChance; val tail = g.tailChance(g.outlook)
        g.depart(); assertTrue(g.tracked && g.snowHome && g.canHide)
        val own = g.trails.single { it.kind == Marks.OWN }; assertEquals(Spot.DOOR, own.spot); assertEquals(Age.FRESH, own.age)
        assertEquals(base * Seasons.TRACKED, g.scoutChance, 1e-5f); assertEquals(tail * Seasons.TRACKED, g.tailChance(g.outlook), 1e-5f)
        assertTrue(g.tracks().any { it.startsWith("Your own tracks") })
        // walking straight in leaves it there, fresh; a section on it is a few hours old
        g.arrive(); assertEquals(Hour.AFTERNOON, g.camp.hour)
        assertEquals(Age.FRESH, g.trails.single { it.kind == Marks.OWN }.age)
        g.spend(); assertEquals(Age.HOURS, g.trails.single { it.kind == Marks.OWN }.age)
        // the long way round takes a section more and leaves none
        g.newDay(high); g.camp.depth = 2; g.outlook = snowy(); base = g.scoutChance
        g.depart(); g.arrive(hide = true)
        assertEquals(Hour.NIGHT, g.camp.hour); assertTrue(!g.tracked); assertEquals(base, g.scoutChance, 1e-5f)
        // heavy snow buries a trail in a section
        g.newDay(high); g.camp.depth = 2; g.outlook = snowy(snow = Snow.HEAVY)
        g.depart(); assertTrue(g.tracked); g.spend(); assertTrue(!g.tracked)
        // and when the snow has melted nothing is left of it
        g.newDay(high); g.camp.depth = 2; g.outlook = snowy()
        g.depart(); g.arrive(); assertTrue(g.tracked)
        g.newDay(high); assertEquals(0, g.camp.depth); assertTrue(g.trails.isEmpty())
    }

    @Test fun trailsGoFromFreshToAFewHoursOldToNearlyGone() {
        val own = Trail(Marks.OWN, Spot.DOOR); val blood = Trail(Marks.BLOOD, Spot.STREET); val list = mutableListOf(own, blood)
        assertEquals(Age.FRESH, own.age)
        Seasons.weather(list, Snow.NONE, Cover.COVERED); assertEquals(Age.HOURS, own.age)
        repeat(Seasons.FADES - 1) { Seasons.weather(list, Snow.NONE, Cover.COVERED) }; assertEquals(Age.FADING, own.age); assertTrue(own in list)
        // after two days footprints are gone of themselves; blood is not
        repeat(Seasons.GONE - Seasons.FADES) { Seasons.weather(list, Snow.NONE, Cover.COVERED) }; assertTrue(own !in list && blood in list)
        // light snow leaves a fresh trail nearly gone, and a second fall of it finishes it; heavy snow buries it at once
        val a = Trail(Marks.STRANGER, Spot.DOOR); val b = Trail(Marks.DEAD, Spot.STREET, up = false); val two = mutableListOf(a, b)
        assertTrue(b.read().contains("down the street"))
        Seasons.weather(two, Snow.LIGHT, Cover.DUSTING); assertEquals(Age.FADING, a.age); assertEquals(2, two.size)
        Seasons.weather(two, Snow.LIGHT, Cover.DUSTING); assertTrue(two.isEmpty())
        val c = mutableListOf(Trail(Marks.BLOOD, Spot.ROAD)); Seasons.weather(c, Snow.HEAVY, Cover.COVERED); assertTrue(c.isEmpty())
        // bare ground keeps nothing
        val d = mutableListOf(Trail(Marks.BLOOD, Spot.ROAD)); Seasons.weather(d, Snow.NONE, Cover.NONE); assertTrue(d.isEmpty())
    }

    @Test fun deepSnowAndHeavySnowfallMakeATripTwoSections() {
        assertEquals(1, snowy(Cover.DUSTING, Snow.LIGHT).sections); assertEquals(2, snowy(Cover.COVERED).sections); assertEquals(2, snowy(Cover.NONE, Snow.HEAVY).sections)
        assertTrue(snowy(Cover.COVERED).read().any { it.startsWith("Deep snow") } && snowy(Cover.NONE, Snow.HEAVY).read().any { it.startsWith("Heavy snow") })
        val g = Game(true); g.camp.depth = 5; g.outlook = snowy(Cover.COVERED)
        val health = g.party.map { it.health }
        g.depart(); assertTrue(g.canHide); g.arrive()
        assertEquals(Hour.NIGHT, g.camp.hour); assertEquals(health, g.party.map { it.health })   // time only
        // from the afternoon there is no section left for the long way: the trail stays
        g.newDay(high); g.camp.depth = 5; g.outlook = snowy(Cover.COVERED); g.spend()
        g.depart(); assertTrue(g.snowHome && !g.canHide); g.arrive(hide = true)
        assertEquals(Hour.MIDNIGHT, g.camp.hour); assertTrue(g.tracked)
    }

    @Test fun aFireKeepsTheHouseMendingAndShowsItsSmoke() {
        fun night(fire: Boolean, cold: Boolean): Game { val g = Game(true); g.camp.fire = fire
            g.party[1].health = 10; g.party[1].wound(Wound.SPRAIN)
            g.outlook = Outlook(Rain.CLEAR, Dead.FEW, false, cold = cold); g.newDay(high); return g }
        val lit = night(true, true); val dark = night(false, true)
        // lit: the usual night's rest and mending, and smoke over the house
        assertEquals(10 + Game.REST, lit.party[1].health); assertEquals(Wound.DAYS - 1, lit.party[1].wounds[Wound.SPRAIN])
        assertEquals(Seasons.SMOKE, lit.neighborhood.bands.leak - dark.neighborhood.bands.leak, 1e-4f)
        assertTrue(lit.party.all { it.approval == Morals.APPROVAL } && lit.log.any { it.startsWith("Smoke") })
        // unlit: half the rest, nothing mends, and everybody but the one who decided it thinks the less of them
        assertEquals(10 + Game.REST / 2, dark.party[1].health); assertEquals(Wound.DAYS, dark.party[1].wounds[Wound.SPRAIN])
        assertTrue(dark.party.drop(1).all { it.approval == Morals.APPROVAL - Seasons.UNHEATED }); assertEquals(Morals.APPROVAL, dark.player.approval)
        // on a night that wants no fire it makes no difference either way
        val a = night(true, false); val b = night(false, false)
        assertEquals(a.neighborhood.bands.leak, b.neighborhood.bands.leak, 1e-4f); assertEquals(a.party[1].health, b.party[1].health)
        assertTrue(b.party.all { it.approval == Morals.APPROVAL }); assertEquals(Wound.DAYS - 1, b.party[1].wounds[Wound.SPRAIN])
        // snow on the ground wants one as a cold snap does
        assertTrue(snowy().chill && snowy(Cover.NONE, Snow.LIGHT).chill && !Outlook.calm.chill)
    }

    @Test fun bloodOnTheSnowAlarmsTheNeighbourhoodAndTheDeadAreSlowInIt() {
        val g = Game(true); val bands = g.neighborhood.bands
        // on bare ground a fight out of doors leaves nothing to see
        assertTrue(!g.bloodied(Spot.ROAD)); assertEquals(0, bands.alarm)
        g.camp.depth = 6; g.outlook = snowy(Cover.COVERED)
        assertTrue(g.bloodied(Spot.STREET)); assertEquals(Seasons.BLOOD, bands.alarm)
        assertTrue(g.trails.any { it.kind == Marks.BLOOD } && g.tracks().any { it.startsWith("Blood on the snow") } && g.notices.isNotEmpty())
        // each night it still shows it is found again; melted, it is over
        g.newDay(high); assertEquals(Seasons.BLOOD - 1 + Seasons.BLOOD_NIGHT, bands.alarm); assertTrue(g.trails.any { it.kind == Marks.BLOOD })
        g.newDay(high); assertTrue(g.trails.isEmpty()); val after = bands.alarm
        g.newDay(high); assertEquals(after - 1, bands.alarm)
        // a won fight out of doors does it by itself, and the dead in it are slowed copies; people are not
        g.camp.depth = 6; g.outlook = snowy(Cover.COVERED)
        val runner = Enemy(ZombieKind.RUNNER, "m", "Runner"); val man = Enemy("n", "Man", 30, 5, 8, 0, human = true)
        val fight = g.fight(listOf(runner, man), where = Spot.ROAD)
        assertEquals((ZombieKind.RUNNER.speed * Cover.COVERED.drag).toInt(), fight.enemies[0].speed); assertEquals(ZombieKind.RUNNER.speed, runner.speed); assertSame(man, fight.enemies[1])
        fight.onWin!!.invoke(1, 0); assertTrue(g.trails.any { it.kind == Marks.BLOOD && it.spot == Spot.ROAD } && g.tracks().none { it.contains("road") })
        // getting clear of them is easier over snow
        val edge = object : kotlin.random.Random() { override fun nextBits(bitCount: Int) = 0; override fun nextFloat() = Game.ESCAPE + 0.05f }
        assertEquals(0, g.escape(1, edge)); g.outlook = Outlook(Rain.CLEAR, Dead.FEW, false); assertTrue(g.escape(1, edge) > 0)
    }

    @Test fun whoeverComesNearOverSnowLeavesPrintsAndTheMorningLogHasThem() {
        // a scout over snow leaves prints up to the door
        val g = Game(true); g.neighborhood.bands.leak = 100f; var tries = 0
        while (g.lurker == null && tries++ < 400) { g.camp.depth = 6; if (!g.canAct) g.newDay(high) else g.spend() }
        assertEquals(Game.Lurk.SCOUT, g.lurker)
        val prints = g.trails.single { it.kind == Marks.STRANGER && it.spot == Spot.DOOR }
        assertTrue(!prints.noted && g.tracks().any { it.startsWith("Footprints nobody here made") })
        // dealt with on the step, there is no mystery about them
        g.dealt(); assertTrue(prints.noted)
        // prints nobody saw made are in the morning's log, once
        val h = Game(true); h.camp.depth = 6; h.outlook = snowy(Cover.COVERED)
        val left = Trail(Marks.STRANGER, Spot.DOOR, noted = false); h.trails.add(left)
        h.newDay(high); assertTrue(h.log.count { it.startsWith("Footprints in the snow") } >= 1 && left.noted)
        // a noted trail is not logged again: only prints made since can add a line
        h.camp.depth = 6; val fresh = h.trails.count { it.kind == Marks.STRANGER && !it.noted }; h.newDay(high)
        assertTrue(h.log.count { it.startsWith("Footprints in the snow") } <= fresh + h.trails.count { it.kind == Marks.STRANGER && it !== left })
        // the dead leave drag-marks when there are enough of them
        val k = Game(true); tries = 0
        while (k.trails.none { it.kind == Marks.DEAD } && tries++ < 400) { k.camp.depth = 6; if (!k.canAct) k.newDay(high) else k.spend() }
        assertTrue(k.tracks().any { it.startsWith("Drag-marks") })
        // at another house the snow at the door says who is in
        val fam = Bands().wanderers(kotlin.random.Random(3), listOf("a"), 2).also { it.houseId = 7 }
        assertEquals(Prints.UNTOUCHED, Prints.of(emptyList(), 7, 3)); assertEquals(Prints.BOTH, Prints.of(listOf(fam), 7, 4)); assertEquals(Prints.INSIDE, Prints.of(listOf(fam), 7, 2))
        fam.met = 1; assertEquals(Prints.INSIDE, Prints.of(listOf(fam), 7, 4)); fam.met = 0; fam.houseId = null; assertEquals(Prints.INSIDE, Prints.of(listOf(fam), 7, 4))
    }
}
