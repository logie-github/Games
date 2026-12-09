package com.logie.brink.engine

import kotlin.random.Random
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class TalkTest {
    // look seeds that give each intent: (seed * 13 + 5) mod 4
    private val desperate = 3; private val honest = 0; private val opportunist = 1; private val predator = 2

    /** A street of twelve houses and the base, on a seed where the six nearest houses 2 and 7 each hold a bloodstained and an untouched one. */
    private fun street(): Neighborhood {
        val houses = listOf(MapHouse(1, 10f, 10f, 60f, 60f, Vec2(0f, 1f), true)) + (2..13).map { MapHouse(it, 100f * it, 100f, 60f + it, 60f, Vec2(0f, 1f), false) }
        for (seed in 1L..5000L) {
            val n = Neighborhood(houses, null, seed)
            if (listOf(houses[1], houses[6]).all { h -> Talk.nearby(n, h).take(Talk.KNOWN).map { Talk.condition(n, it) }.let { RoomState.BLOODY in it && RoomState.TIDY in it } }) return n
        }
        error("no street")
    }
    private fun family(n: Neighborhood, seed: Int, house: Int = 2, adults: Int = 1, kids: Int = 0, arms: Arms = Arms.FISTS, loot: List<ItemType> = listOf(Items.herb, Items.painkillers)): Band =
        n.bands.family(house) { Triple(List(adults) { Survivor("a$it", true, arms, seed + 4 * it) } + List(kids) { Survivor("k$it", false, Arms.FISTS, 90 + it) }, loot, 0) }!!.also { it.met = 1 }
    private fun game(n: Neighborhood = street()) = Game(true).also { it.neighborhood = n }

    @Test fun intentsComeFromTheSeedsUsedHere() {
        val n = street()
        assertEquals(Intent.DESPERATE, family(n, desperate, 2).intent); assertEquals(Intent.HONEST, family(n, honest, 3).intent)
        assertEquals(Intent.OPPORTUNIST, family(n, opportunist, 4).intent); assertEquals(Intent.PREDATOR, family(n, predator, 5).intent)
    }

    @Test fun honestPeopleSayWhatIsSoAboutTheHousesNearThem() {
        val n = street(); val b = family(n, honest)
        assertNull(Talk.motive(b, n.bands, 1))
        val tips = (0 until 8).map { Talk.area(b, n, 1) }
        assertTrue(tips.all { it.truth && it.motive == null })
        val bad = tips.first { it.house != null && "went bad" in it.text }; assertEquals(RoomState.BLOODY, Talk.condition(n, bad.house!!))
        val clean = tips.first { it.house != null && "not been touched" in it.text }; assertEquals(RoomState.TIDY, Talk.condition(n, clean.house!!))
        assertTrue(tips.map { it.text }.toSet().size > 1, "asked again, they tell something else")
        val self = Talk.self(b, n.bands, 1); assertTrue(self.truth); assertEquals(1, self.claimed)
    }

    @Test fun theAreaTalkFollowsWhatIsReallyGoingOn() {
        val n = street(); val b = family(n, honest); val other = family(n, honest, 3, adults = 2, arms = Arms.KNIFE)
        assertTrue(Talk.facts(n, b).any { it.house?.id == 3 && other.surname in it.text && "a knife" in it.text })
        assertFalse(Talk.facts(n, other).any { "bare hands" in it.text }, "the unarmed are not said to keep bare hands by the door")
        assertFalse(Talk.facts(n, b).any { "counting windows" in it.text })
        n.bands.cased = 2
        assertTrue("counting windows" in Talk.facts(n, b).first().text)
    }

    @Test fun peopleWhoMeanHarmPointAtTheWorstHouseAndPlayDownTheirNumbers() {
        val n = street(); val b = family(n, predator, adults = 3, arms = Arms.KNIFE)
        assertEquals(Motive.HOSTILE, Talk.motive(b, n.bands, 1))
        val tip = Talk.area(b, n, 1)
        assertFalse(tip.truth); assertEquals(Motive.HOSTILE, tip.motive); assertEquals(RoomState.BLOODY, Talk.condition(n, tip.house!!))
        val self = Talk.self(b, n.bands, 1); assertFalse(self.truth); assertEquals(2, self.claimed)
        // however well they have come to think of the player
        b.sour(100); assertEquals(Motive.HOSTILE, Talk.motive(b, n.bands, 1))
        // and a grudge does the same to anybody
        val h = family(n, honest, 3); h.mood = Mood.HOSTILE; assertFalse(Talk.area(h, n, 1).truth)
    }

    @Test fun peopleLieToHideChildrenToKeepSuppliesAndOutOfFearAndStopWhenTheReasonGoes() {
        val n = street()
        val kin = family(n, honest, 3, adults = 2, kids = 2)
        assertEquals(Motive.KIN, Talk.motive(kin, n.bands, 1))
        Talk.self(kin, n.bands, 1).let { assertFalse(it.truth); assertEquals(2, it.claimed) }
        assertTrue(Talk.area(kin, n, 1).truth, "they hide the children, not the street")
        kin.sour(60); assertNull(Talk.motive(kin, n.bands, 1)); assertEquals(4, Talk.self(kin, n.bands, 1).claimed)

        val keeper = family(n, opportunist, 2)
        assertEquals(Motive.SUPPLIES, Talk.motive(keeper, n.bands, 1))
        Talk.area(keeper, n, 1).let { assertFalse(it.truth); assertEquals(RoomState.TIDY, Talk.condition(n, it.house!!)); assertTrue("stripped" in it.text) }
        keeper.loot.clear(); assertNull(Talk.motive(keeper, n.bands, 1))

        val scared = family(n, honest, 4)
        assertNull(Talk.motive(scared, n.bands, 1))
        n.bands.alarm = 60; assertEquals(Motive.FEAR, Talk.motive(scared, n.bands, 1))
        Talk.self(scared, n.bands, 1).let { assertFalse(it.truth); assertTrue(it.claimed!! > 1) }
        scared.sour(30); assertNull(Talk.motive(scared, n.bands, 1))
    }

    @Test fun aSharpListenerNoticesAndADullOneDoesNot() {
        assertFalse(Talk.reads(Player("LEON")))
        assertTrue(Talk.reads(Player("VERA", Growth.of("briefcase_woman"))))
    }

    @Test fun aWarningCowsTheOutmatchedAndProvokesThoseWhoOutmatchYou() {
        val n = street(); var deeds = 0; n.bands.onDeed = { if (it == Deed.THREATEN) deeds++ }
        val lone = family(n, predator); val p = Player("LEON")
        assertEquals(Stand.COWED, Talk.threaten(lone, n.bands, p, Items.pistol, false, 1))
        assertNull(Talk.motive(lone, n.bands, 1)); assertTrue(Talk.self(lone, n.bands, 1).truth, "frightened into a straight answer")
        assertEquals(Motive.HOSTILE, Talk.motive(lone, n.bands, 2), "only for the day")
        val gang = family(n, predator, 3, adults = 2, arms = Arms.SHOTGUN)
        val rep = n.bands.reputation
        assertEquals(Stand.PROVOKED, Talk.threaten(gang, n.bands, p, Items.knife, false, 1)); assertEquals(Mood.HOSTILE, gang.mood)
        val meek = family(n, honest, 4, adults = 2, arms = Arms.SHOTGUN)
        assertEquals(Stand.FIRM, Talk.threaten(meek, n.bands, p, Items.knife, false, 1)); assertEquals(Mood.WARY, meek.mood)
        assertEquals(3, deeds); assertTrue(n.bands.reputation < rep); assertTrue(n.bands.alarm > 0)
    }

    @Test fun helpIsGivenByThoseWhoThinkWellOfYouOnceADay() {
        val n = street(); val b = family(n, honest); val bag = Inventory()
        assertNull(Talk.help(b, n, bag, 1).let { it.given ?: it.tip })
        b.sour(30); Talk.help(b, n, bag, 1).let { assertNull(it.given); assertTrue(it.tip!!.truth) }
        b.sour(30); assertEquals(Items.herb, Talk.help(b, n, bag, 1).given); assertEquals(1, b.loot.size)
        assertNull(Talk.help(b, n, bag, 1).given, "one thing a day"); assertNotNull(Talk.help(b, n, bag, 2).given)
        val trap = family(n, predator, 3); Talk.help(trap, n, bag, 1).let { assertNull(it.given); assertFalse(it.tip!!.truth) }
    }

    // ---- trade

    @Test fun aFairSwapIsTakenAndTheThingsChangeHands() {
        val n = street(); val b = family(n, honest, loot = listOf(ItemCatalog.get("hand_gun_bullets")!!, Items.herb)); val bag = Inventory()
        bag.add(Items.knife); bag.add(Items.herb); bag.add(Items.painkillers); bag.add(Items.houseKey)
        assertFalse(Trade.offerable(bag, 3), "keys are not for trading"); bag.toggleEquip(0); assertFalse(Trade.offerable(bag, 0), "nor what is in the hand")
        assertEquals(Deal.EMPTY, Trade.offer(b, n.bands, bag, emptyList(), emptyList()))
        // a herb and painkillers (8 + 5) for a box of bullets (10): over what the unsure ask
        assertTrue(Trade.ratio(listOf(Items.herb, Items.painkillers), listOf(b.loot[0]), b) >= Trade.needed(b, n.bands))
        val before = b.disposition
        assertEquals(Deal.ACCEPTED, Trade.offer(b, n.bands, bag, listOf(1, 2), listOf(0)))
        assertEquals(listOf("knife", "hand_gun_bullets", "house_key"), bag.slots.filterNotNull().map { it.id })
        assertEquals(listOf(Items.herb, Items.herb, Items.painkillers), b.loot.toList()); assertTrue(b.disposition > before)
    }

    @Test fun aBadOfferIsRefusedAnInsultIsRememberedAndGenerosityIsOwed() {
        val n = street(); val bullets = ItemCatalog.get("hand_gun_bullets")!!
        val b = family(n, honest, loot = listOf(Items.pistol, bullets, Items.herb)); val bag = Inventory()
        repeat(4) { bag.add(Items.painkillers) }; bag.add(Items.pistol)
        val need = Trade.needed(b, n.bands)
        // painkillers (5) for a herb (8): short of what they ask but no insult
        assertEquals(Deal.REFUSED, Trade.offer(b, n.bands, bag, listOf(0), listOf(2))); assertEquals(0, b.ties.slights); assertEquals(3, b.loot.size)
        // painkillers for a pistol (26): an insult
        assertEquals(Deal.INSULTED, Trade.offer(b, n.bands, bag, listOf(0), listOf(0))); assertEquals(1, b.ties.slights)
        assertTrue(Trade.needed(b, n.bands) > need, "every deal is dearer after it"); assertEquals(4, bag.count - 1)
        // asking for something for nothing is the same
        assertEquals(Deal.INSULTED, Trade.offer(b, n.bands, bag, emptyList(), listOf(2)))
        // a pistol for a herb: far over
        assertEquals(Deal.GENEROUS, Trade.offer(b, n.bands, bag, listOf(4), listOf(2))); assertEquals(1, b.ties.owed)
    }

    @Test fun friendsAskLessGrudgesMoreAndAFullBagTakesNothing() {
        val n = street(); val b = family(n, honest)
        val wary = Trade.needed(b, n.bands)
        b.mood = Mood.HOSTILE; assertTrue(Trade.needed(b, n.bands) > wary)
        b.mood = Mood.FRIENDLY; b.sour(100); assertTrue(Trade.needed(b, n.bands) < wary)
        assertTrue(Trade.needed(family(n, opportunist, 3), n.bands) > wary)
        // the hungry pay over the odds for food
        val hungry = family(n, desperate, 4, loot = listOf(Items.knife))
        assertTrue(Trade.worth(Items.herb, hungry) > Trade.value(Items.herb)); assertTrue(Trade.worth(Items.knife, hungry) > Trade.value(Items.knife))
        val bag = Inventory().apply { add(Items.herb); limit = { 1 } }
        assertEquals(Deal.FULL, Trade.offer(b, n.bands, bag, emptyList(), listOf(0)))
        assertEquals(0.5f, Trade.meter(listOf(Items.herb), listOf(Items.herb))); assertTrue(Trade.meter(listOf(Items.herb), listOf(Items.pistol)) > 0.5f)
    }

    // ---- requests

    @Test fun whatPeopleAskForFollowsFromHowTheyAre() {
        val n = street()
        assertEquals(Want.FOOD, Requests.of(family(n, desperate, 5), n, 1)!!.want)
        assertEquals(Want.FOOD, Requests.of(family(n, honest, 3, loot = listOf(Items.antiseptic)), n, 1)!!.want)
        assertEquals(Want.MEDICINE, Requests.of(family(n, honest, 4, kids = 1, loot = listOf(Items.herb)), n, 1)!!.want)
        val threat = Requests.of(family(n, honest, 2), n, 1)!!
        assertEquals(Want.THREAT, threat.want); assertEquals(RoomState.BLOODY, Talk.condition(n, threat.house!!)); assertTrue("${threat.house!!.number}" in threat.line)
        val onRoad = n.bands.wanderers(Random(honest), listOf("m"), 1).also { it.loot.clear(); it.loot.addAll(listOf(Items.herb, Items.painkillers)) }
        if (onRoad.intent != Intent.PREDATOR && onRoad.intent != Intent.DESPERATE) Requests.of(onRoad, n, 1)?.let { assertEquals(Want.ESCORT, it.want); assertEquals(RoomState.TIDY, Talk.condition(n, it.house!!)) }
        assertNull(Requests.of(family(n, predator, 6), n, 1), "predators do not ask")
    }

    @Test fun givingWhatWasAskedIsADeedAndLeavesThemOwing() {
        val g = game(); val n = g.neighborhood; val b = family(n, desperate); val r = Requests.of(b, n, 1)!!
        val bag = Inventory().apply { add(Items.firstAid); add(Items.painkillers) }
        assertTrue(Requests.affords(r, bag)); val m = g.morality
        assertEquals(Items.painkillers, Requests.give(r, n.bands, bag), "the least of what fits")
        assertEquals(m + Deed.GIVE.weight, g.morality); assertEquals(Mood.FRIENDLY, b.mood); assertEquals(2, b.ties.owed); assertTrue(b.disposition >= Requests.THANKS); assertTrue(b.knows > 0)
        assertFalse(Requests.affords(Request(Want.FOOD, b, null, 1), Inventory(), emptyList()))
        assertNull(Requests.give(Request(Want.FOOD, b, null, 1), n.bands, Inventory(), ArrayList()))
        // at the door it comes out of the stash
        val stash = arrayListOf(Items.knife, Items.herb); assertEquals(Items.herb, Requests.give(Request(Want.FOOD, b, null, 1), n.bands, null, stash)); assertEquals(listOf(Items.knife), stash)
    }

    @Test fun refusingIsADeedAndIsRemembered() {
        val g = game(); val n = g.neighborhood; val b = family(n, desperate); b.sour(40)
        val m = g.morality; Requests.refuse(Requests.of(b, n, 1)!!, n.bands)
        assertEquals(m + Deed.ABANDON.weight, g.morality); assertEquals(1, b.ties.refused); assertEquals(20, b.disposition)
    }

    @Test fun anEscortMovesThemAndAThreatIsSettledByClearingTheHouse() {
        val g = game(); val n = g.neighborhood
        val b = family(n, honest, kids = 1, loot = listOf(Items.herb, Items.painkillers))
        val to = Talk.nearby(n, Talk.houseOf(b, n)).first { Talk.condition(n, it) == RoomState.TIDY }
        val walk = Request(Want.ESCORT, b, to, 1); val m = g.morality
        val hurt = Requests.escort(walk, g, Random(1)); assertTrue(hurt == 0 || hurt == Requests.SCRAPE_HURT)
        assertEquals(to.id, b.houseId); assertEquals(b, n.bands.home[to.id]); assertNull(n.bands.home[2]); assertEquals(m + Deed.HELP.weight, g.morality); assertEquals(3, b.ties.owed)

        val c = family(n, honest, 7); val r = Requests.of(c, n, 1)!!; assertEquals(Want.THREAT, r.want)
        Requests.accept(r); assertEquals(r, c.ties.request); assertNull(Requests.of(c, n, 1), "one request at a time")
        assertFalse(Requests.settle(r, n), "nobody has been in")
        n.zombies(r.house!!, 1, RoomState.BLOODY, listOf("z")).clear()
        assertTrue(Requests.settle(r, n)); assertNull(c.ties.request); assertEquals(Mood.FRIENDLY, c.mood)
    }

    @Test fun aPromiseLeftTooLongCountsAgainstYou() {
        val n = street(); val b = family(n, honest, 7); b.sour(50); val r = Requests.of(b, n, 1)!!; Requests.accept(r)
        assertFalse(Requests.lapse(r, n.bands, 1 + Requests.DAYS)); assertTrue(Requests.lapse(r, n.bands, 2 + Requests.DAYS))
        assertEquals(1, b.ties.refused); assertNull(b.ties.request); assertEquals(20, b.disposition)
    }

    // ---- reactions

    @Test fun thoseWhoSawItSpeakForOrAgainstByWhereTheyStand() {
        val g = game(); g.deed(Deed.KILL)
        val brad = g.notices.first { it.startsWith("Brad: ") }; val vera = g.notices.first { it.startsWith("Vera: ") }
        val brad0 = g.party.first { it.growth.id == "brad" }; val vera0 = g.party.first { it.growth.id == "briefcase_woman" }
        assertTrue(Reactions.felt(brad0, Deed.KILL) < 0 && Reactions.felt(vera0, Deed.KILL) > 0)
        assertTrue(brad != vera)
        assertNull(Reactions.line(g.party.first { it.growth.id == "ben" }, Deed.KILL, 0), "the unmoved say nothing")
        assertFalse(g.notices.any { it.startsWith("Ben") })
        for (d in Deed.values()) { assertNotNull(Reactions.line(brad0, d, 1)); assertNotNull(Reactions.line(brad0, d, -1)) }
        assertEquals(Deed.KILL, g.neighborhood.bands.dealings.deeds.last().first)
    }

    @Test fun onATripOnlyWhoeverIsAlongSpeaksAndTheRestOnlyHearOfIt() {
        val g = game(); val brad = g.party.first { it.growth.id == "brad" }; val jill = g.party.first { it.growth.id == "jill" }
        g.lead(g.party[0], jill); g.depart(); g.deed(Deed.KILL)
        assertTrue(g.notices.any { it.startsWith("Jill: ") }); assertTrue("Brad disapproves." in g.notices); assertFalse(g.notices.any { it.startsWith("Brad: ") })
        assertTrue(brad.approval < Morals.APPROVAL)
    }

    @Test fun somebodyOnTheWayOutSaysSoInThreeStepsBeforeTheyGo() {
        val g = game(); val brad = g.party.first { it.growth.id == "brad" }
        assertEquals(listOf(0, 1, 2, 3), listOf(50, Morals.SOUR, Reactions.PACKED, Reactions.LAST).map { Reactions.stage(it) })
        while (brad.approval > Reactions.LAST) g.deed(Deed.KILL)
        val apart = g.notices.indexOfFirst { it.startsWith("Brad has started keeping") }; val packed = g.notices.indexOfFirst { it.startsWith("Brad's bag is packed") }
        val last = g.notices.indexOfFirst { it.startsWith("Brad says it to your face") }
        assertTrue(apart in 0 until packed && packed <= last, "$apart $packed $last"); assertTrue(brad.approval > Morals.LEAVES || last >= 0)
        assertEquals(1, g.notices.count { it.startsWith("Brad's bag is packed") })
        assertEquals("Has said they will go.", Reactions.note(brad)); assertNull(Reactions.note(g.party[1].also { it.approval = 60 }))
        assertEquals(3, Reactions.crossed(brad, 50, 5).size)
    }

    // ---- betrayal

    private fun outsider(g: Game, align: Int, approval: Int) = Player("HARLAN", Growth.of("briefcase_woman")).also { it.align = align; it.approval = approval; g.party.add(it) }

    @Test fun theNamedNeverBetrayHoweverLittleTheyThinkOfYou() {
        val g = game()
        for (p in g.party.drop(1)) { p.approval = 15; p.align = -90; assertTrue(Betrayal.loyal(p)); assertFalse(Betrayal.reason(g, p)) }
        val stash = g.stash.size
        repeat(6) { Betrayal.night(g) }
        assertEquals(6, g.party.size); assertEquals(stash, g.stash.size); assertEquals(0, g.neighborhood.bands.cased)
        assertTrue(g.party.drop(1).all { Betrayal.signs(g, it) == 0 && Betrayal.note(g, it) == null })
    }

    @Test fun somebodyElseTurnsOnlyWithReasonAndAfterTwoSigns() {
        val g = game(); val b = g.neighborhood.bands
        repeat(6) { g.stash.add(Items.herb) }
        val decent = outsider(g, 40, 5); val content = Player("OKAFOR", Growth.of("ben")).also { it.align = -80; it.approval = 60; g.party.add(it) }
        val h = outsider(g, -70, 15)
        assertFalse(Betrayal.loyal(h)); assertTrue(Betrayal.reason(g, h)); assertFalse(Betrayal.reason(g, decent)); assertFalse(Betrayal.reason(g, content))
        assertTrue(Betrayal.night(g).isEmpty()); assertEquals(1, Betrayal.signs(g, h)); assertNotNull(Betrayal.note(g, h))
        assertTrue(Company.leader(g, h).any { "No complaints" in it }, "they do not say so"); assertTrue(Company.worries(g, g.party[1]).isNotEmpty())
        assertTrue(Betrayal.night(g).isEmpty()); assertEquals(2, Betrayal.signs(g, h)); assertTrue(Betrayal.note(g, h) != Betrayal.note(g, decent))
        val stash = g.stash.size; val leak = b.leak
        val told = Betrayal.night(g)
        assertTrue(told.single().startsWith("HARLAN went in the night")); assertFalse(h in g.party); assertEquals(stash - 4, g.stash.size)
        assertEquals(2, b.cased); assertEquals(leak + Betrayal.SOLD, b.leak)
        assertTrue(decent in g.party && content in g.party); assertEquals(0, Betrayal.signs(g, decent))
    }

    @Test fun theReasonGoingOrAWarningStopsIt() {
        val g = game(); val h = outsider(g, -30, 15)
        Betrayal.night(g); h.approval = 40; Betrayal.night(g); assertEquals(0, Betrayal.signs(g, h))
        h.approval = 18; Betrayal.night(g); Betrayal.night(g); assertEquals(2, Betrayal.signs(g, h))
        assertTrue(Company.warn(g, h)); assertEquals(18 - Company.RANK, h.approval); assertNull(Betrayal.note(g, h))
        repeat(Betrayal.WARNED_OFF) { assertTrue(Betrayal.night(g).isEmpty()) }; assertTrue(h in g.party)
        // somebody ruthless goes at once instead
        val r = Player("VANCE", Growth.of("ben")).also { it.align = -80; it.approval = 15; g.party.add(it) }
        Betrayal.night(g); assertTrue(Company.warn(g, r)); Betrayal.night(g); assertFalse(r in g.party)
        assertFalse(Company.warn(g, g.party[1]), "nothing to warn the others off")
    }

    @Test fun aPlantedHouseholdGoesWhenThereIsSomethingWorthTakingAndAnHonestOneNever() {
        val g = game(); val n = g.neighborhood; val b = n.bands
        val plant = family(n, predator, 2); val good = family(n, honest, 3); val trader = family(n, opportunist, 4)
        for (f in listOf(plant, good, trader)) { f.sour(100); assertTrue(b.recruit(f)) }
        assertFalse(Betrayal.reason(g, plant), "four things in the stash are not worth it")
        repeat(3) { Betrayal.night(g) }; assertEquals(3, b.residents.size)
        repeat(6) { g.stash.add(Items.herb) }
        assertTrue(Betrayal.reason(g, plant)); assertFalse(Betrayal.reason(g, good)); assertFalse(Betrayal.reason(g, trader), "an opportunist stays while there is food")
        Betrayal.night(g); assertNotNull(Betrayal.note(g, plant)); assertNull(Betrayal.note(g, good))
        assertTrue(Company.worries(g, g.party[1]).any { plant.surname in it }, "somebody at the base has noticed")
        Betrayal.night(g); val stash = g.stash.size
        assertTrue(Betrayal.night(g).single().contains(plant.surname)); assertEquals(listOf(good, trader), b.residents.toList()); assertEquals(stash - 3, g.stash.size)
        assertTrue(plant in b.roaming); assertEquals(Mood.HOSTILE, plant.mood); assertEquals(3, plant.knows); assertEquals(2, b.cased)
    }

    @Test fun turningAHouseholdOutInTimePreventsItAndWithoutCauseIsHeldAgainstYou() {
        val g = game(); val n = g.neighborhood; val b = n.bands
        val plant = family(n, predator, 2); val good = family(n, honest, 3)
        for (f in listOf(plant, good)) { f.sour(100); b.recruit(f) }
        repeat(6) { g.stash.add(Items.herb) }; Betrayal.night(g)
        val m = g.morality; val stash = g.stash.size
        Betrayal.expel(g, plant); assertEquals(m, g.morality); assertFalse(plant in b.residents); repeat(4) { Betrayal.night(g) }; assertEquals(stash, g.stash.size)
        Betrayal.expel(g, good); assertEquals(m + Deed.ABANDON.weight, g.morality); assertTrue(good in b.roaming); assertEquals(3, good.knows)
    }

    // ---- what households do from day to day

    private fun dayOf(b: Band): Int = (1..3).first { Households.due(b, it) }

    @Test fun theDesperateComeToTheDoorAndStealWhenTurnedAwayTwice() {
        val g = game(); val n = g.neighborhood; val b = family(n, desperate); val never = Random(1)
        g.camp.day = dayOf(b)
        assertTrue(Households.day(g, never).isEmpty()); assertNull(n.bands.dealings.caller, "they do not know the way")
        b.knows = 1; Households.day(g, never)
        val r = n.bands.dealings.caller!!; assertEquals(b, r.band); assertEquals(Want.FOOD, r.want)
        Requests.refuse(r, n.bands); assertNull(n.bands.dealings.caller)
        Households.day(g, never); Requests.refuse(n.bands.dealings.caller!!, n.bands); assertEquals(2, b.ties.refused); assertTrue(b.disposition < 25)
        val food = g.stash.count { it.kind == ItemKind.HEAL }
        assertTrue(Households.day(g, never).single().startsWith("A pane was lifted")); assertEquals(food - 1, g.stash.count { it.kind == ItemKind.HEAL }); assertNull(n.bands.dealings.caller)
    }

    @Test fun honestFriendsSendWordAndThoseWhoOweWarnOffAScout() {
        val g = game(); val n = g.neighborhood; val b = family(n, honest)
        g.camp.day = dayOf(b); b.mood = Mood.FRIENDLY
        assertTrue(Households.day(g, Random(1)).isEmpty()); b.knows = 1
        val word = Households.day(g, Random(1)).single(); assertTrue(word.startsWith("Word from ${Talk.name(b)}: ")); assertTrue(Talk.facts(n, b).any { it.text in word })
        n.bands.cased = 2; b.ties.owed = 2; g.camp.day++
        assertTrue(Households.day(g, Random(1)).single().contains("That was owed")); assertEquals(0, n.bands.cased); assertEquals(0, b.ties.owed)
    }

    @Test fun aPredatorThatKnowsTheWayLooksTheBaseOverThenMarksIt() {
        val g = game(); val n = g.neighborhood; val b = family(n, predator); repeat(6) { g.stash.add(Items.herb) }
        Households.day(g, Random(1)); assertEquals(0, b.ties.casing, "not without knowing where")
        b.knows = 1; assertTrue(Households.day(g, Random(1)).isEmpty(), "nobody is at the monitors"); assertEquals(1, b.ties.casing); assertEquals(0, n.bands.cased)
        Households.day(g, Random(1)); assertEquals(2, n.bands.cased); assertEquals(3, b.knows)
        n.bands.cased = 0; Households.day(g, Random(1)); assertEquals(0, b.ties.casing, "they lie low for a few days after")
        // with somebody on watch the first night is seen
        val c = family(n, predator, 3); c.knows = 1; val guard = family(n, honest, 4); guard.sour(100); n.bands.recruit(guard)
        while (g.camp.job(guard) != Job.WATCH) g.camp.cycle(guard)
        assertTrue(Households.day(g, Random(1)).any { it.startsWith("From the monitors") })
        // people never met do nothing at all
        val unmet = family(n, predator, 5); unmet.met = 0; unmet.knows = 3; repeat(3) { Households.day(g, Random(1)) }; assertEquals(0, unmet.ties.casing)
    }

    @Test fun theRefusedWhoAreOutForThemselvesTurnAndTheFrightenedShutTheDoor() {
        val g = game(); val n = g.neighborhood
        val o = family(n, opportunist); val h = family(n, honest, 3)
        for (b in listOf(o, h)) { b.knows = 1; Requests.refuse(Request(Want.FOOD, b, null, 1), n.bands) }
        Households.day(g, Random(3))
        assertEquals(Mood.HOSTILE, o.mood); assertTrue(o in n.bands.roaming); assertEquals(1, o.returns); assertEquals(Mood.WARY, h.mood)
        assertTrue(Talk.open(h, g.camp.day)); n.bands.alarm = 60; Households.day(g, Random(3))
        assertFalse(Talk.open(h, g.camp.day)); assertFalse(Talk.open(h, g.camp.day + 1)); assertTrue(Talk.open(h, g.camp.day + 2))
        // an opportunist who thinks little of the player sells what it knows once the base looks worth it
        val s = family(n, opportunist, 4); s.knows = 1; n.bands.alarm = 0; n.bands.wealth = 20; g.camp.day = dayOf(s); val leak = n.bands.leak
        Households.day(g, Random(3)); assertEquals(leak + Households.TALK, n.bands.leak)
    }

    @Test fun aNightWithTheSameRollsTellsTheSameStory() {
        fun run(): List<String> { val g = game(); val n = g.neighborhood
            family(n, desperate, 2).knows = 1; family(n, honest, 3).also { it.knows = 1; it.mood = Mood.FRIENDLY }; family(n, predator, 4).knows = 2
            repeat(6) { g.stash.add(Items.herb) }
            val rnd = Random(11); return (1..6).flatMap { g.camp.day = it; Betrayal.night(g) + Households.day(g, rnd) } + listOf("${n.bands.cased}", "${n.bands.dealings.caller?.band?.id}") }
        val told = run(); assertEquals(told, run())
        assertTrue(told.any { it.startsWith("Word from") }); assertEquals(listOf("2", "1"), told.takeLast(2))
        // and a whole night, with everything else that happens in it, still ends with these and breaks nothing
        val g = game(); family(g.neighborhood, desperate, 2).knows = 1; g.newDay(Random(4)); g.newDay(Random(4)); g.newDay(Random(4))
        assertEquals(1, g.neighborhood.bands.dealings.caller?.band?.id)
    }

    // ---- talk at the base

    @Test fun whatSomebodyAtTheBaseSaysIsReadOffHowThingsAre() {
        val g = game(); val jill = g.party.first { it.growth.id == "jill" }
        assertTrue(Company.how(g, jill).single().contains("Rested"))
        jill.wound(Wound.SPRAIN); jill.health = 10; jill.bitten = Limb.HAND to 2
        Company.how(g, jill).let { assertTrue(it[0].contains("Bad")); assertTrue(it.any { l -> "sprained ankle" in l }); assertTrue(it.any { l -> "left hand" in l && "2 days" in l }) }
        assertTrue(Company.leader(g, jill).single().contains("Mostly I agree")); jill.approval = 90; assertTrue(Company.leader(g, jill)[0].contains("follow you"))
        g.deed(Deed.ROB); assertEquals(2, Company.leader(g, jill).size, "and the last thing done that she had a view on")
        g.stash.clear(); assertTrue(Company.worries(g, jill).any { "nothing to eat" in it })
        assertTrue(Company.worries(g, g.party[2]).any { "Jill. The bite" in it })
        val tip = Company.area(g, jill); assertTrue(tip.truth)
        g.stash.add(Items.herb); val before = jill.approval; assertEquals(Items.herb, Company.tend(g, jill)); assertTrue(jill.health > 10); assertEquals((before + Company.TENDED).coerceAtMost(100), jill.approval)
        assertNull(Company.tend(g, jill), "nothing left to do it with")
    }
}
