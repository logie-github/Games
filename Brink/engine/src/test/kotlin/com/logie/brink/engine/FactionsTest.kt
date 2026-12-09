package com.logie.brink.engine

import java.io.File
import kotlin.random.Random
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** Factions, the road and the doorstep. Every roll here is a fixed one: nothing depends on the weather or on who comes by. */
class FactionsTest {
    private val low = object : Random() { override fun nextBits(bitCount: Int) = 0 }
    private val high = object : Random() { override fun nextBits(bitCount: Int) = 0; override fun nextFloat() = 0.99f }
    private val ids = listOf("a", "b")
    private val dots = HouseVisit.parseDots(File("../app/src/main/assets/house_rooms/dots.json").readText())
    private fun hood(seed: Long = 42L) = Neighborhood.parse(File("../app/src/main/assets/map/houses.json").readText(), null, seed)
    private fun game() = Game(true)
    private fun trip(house: MapHouse) = Trip(house, listOf(Vec2(0f, 0f), Vec2(1000f, 0f)))
    private fun on(g: Game, f: Faction?) = g.neighborhood.houses.first { !it.base && Factions.ground(g.neighborhood, it) == f }

    @Test fun standingsStartApartAndAChangeWithOneSpillsToTheOthers() {
        val f = Factions()
        assertEquals(Stance.COLD, f.stance(Faction.TALLY)); assertEquals(Stance.NEUTRAL, f.stance(Faction.ROW)); assertEquals(Stance.NEUTRAL, f.stance(Faction.WARDENS))
        assertEquals(Stance.HOSTILE, Stance.of(-50)); assertEquals(Stance.COLD, Stance.of(-15)); assertEquals(Stance.NEUTRAL, Stance.of(24))
        assertEquals(Stance.FRIENDLY, Stance.of(25)); assertEquals(Stance.ALLIED, Stance.of(60))
        // what pleases the Row angers the Tally, pleases the Carriers and half pleases the Wardens
        f.move(Faction.ROW, 8)
        assertEquals(8, f.of(Faction.ROW)); assertEquals(-29, f.of(Faction.TALLY)); assertEquals(9, f.of(Faction.CARRIERS)); assertEquals(2, f.of(Faction.WARDENS))
        f.move(Faction.TALLY, -500); assertEquals(-100, f.of(Faction.TALLY)); assertEquals(100, f.of(Faction.ROW))
        f.reset(); assertEquals(Faction.TALLY.start, f.of(Faction.TALLY)); assertEquals(0, f.of(Faction.ROW))
    }

    @Test fun onlyDeedsSomebodyLivedToTellMoveAFaction() {
        val g = game(); val f = g.factions
        g.deed(Deed.KILL); g.deed(Deed.KILL_HOSTILE); assertEquals(0, f.of(Faction.ROW)); assertEquals(Faction.TALLY.start, f.of(Faction.TALLY))
        g.deed(Deed.HELP); assertEquals(4, f.of(Faction.ROW)); assertEquals(Faction.TALLY.start - 2, f.of(Faction.TALLY))
        g.deed(Deed.ROB); assertEquals(-1, f.of(Faction.ROW))
        // a killing counts once the street has taken alarm at it, and with the Wardens
        val w = f.of(Faction.WARDENS); g.neighborhood.bands.alarm = 9
        f.night(g); assertEquals(w - 3, f.of(Faction.WARDENS)); f.night(g); assertEquals(w - 3, f.of(Faction.WARDENS))
        // and they respect whoever puts the dead down
        g.record.kills = 10; f.night(g); assertEquals(w - 1, f.of(Faction.WARDENS))
    }

    @Test fun aDealCountsWithWhoeverItWasStruckWith() {
        val g = game(); val f = g.factions; val bands = g.neighborhood.bands
        val household = Band(700, listOf(Survivor("a", true, Arms.FISTS, 0)), arrayListOf(Items.herb))
        bands.onDeal!!(household, Deal.ACCEPTED); assertEquals(1, f.of(Faction.ROW)); assertEquals(Faction.CARRIERS.start + 1, f.of(Faction.CARRIERS))
        bands.onDeal!!(household, Deal.REFUSED); assertEquals(1, f.of(Faction.ROW))
        val carrier = Band(701, listOf(Survivor("a", true, Arms.FISTS, 0)), arrayListOf(Items.herb)); f.sworn[carrier.id] = Faction.CARRIERS
        val had = f.of(Faction.CARRIERS); f.deal(carrier, Deal.GENEROUS); assertEquals(had + 4, f.of(Faction.CARRIERS))
    }

    @Test fun whoRaidsFollowsFromTheStandings() {
        // as things begin, strangers at the door are the Tally's
        var g = game(); var f = g.factions
        val first = f.raid(g, low, 1f, ids)!!; assertEquals(Faction.TALLY, f.sworn[first.id]); assertEquals(Arms.BAT, first.adults[0].arms)
        // beating them is held against the house by them, and for it by the others
        Raids.won(g, first); assertEquals(Faction.TALLY.start - Factions.BEATEN, f.of(Faction.TALLY)); assertEquals(5, f.of(Faction.ROW)); assertEquals(5, f.of(Faction.WARDENS))
        // paying them off is the other way about
        val second = f.raid(g, low, 1f, ids)!!; val was = f.of(Faction.TALLY); val wardens = f.of(Faction.WARDENS)
        assertNotNull(Raids.pay(g, second, low)); assertEquals(was + Factions.TRIBUTE, f.of(Faction.TALLY)); assertEquals(wardens - 4, f.of(Faction.WARDENS))
        // friendly, they do not come, and say so
        f.move(Faction.TALLY, 60); assertTrue(f.friendly(Faction.TALLY))
        assertNull(f.raid(g, low, 1f, ids)); assertTrue(g.notices.any { "leave be" in it })
        // not the party that was paid before, and not a new one
        assertNull(f.raid(g, low, 1f, ids)); assertTrue(g.neighborhood.bands.roaming.isEmpty())
        // with the Wardens hostile it is they who come, better armed
        g = game(); f = g.factions; f.move(Faction.WARDENS, -60); assertTrue(f.hostile(Faction.WARDENS)); assertFalse(f.hostile(Faction.TALLY))
        val third = f.raid(g, low, 1f, ids)!!; assertEquals(Faction.WARDENS, f.sworn[third.id]); assertEquals(Arms.KNIFE, third.adults[0].arms)
        // a raid that was warned of finds the house ready
        g = game(); f = g.factions; f.warned = true
        val fourth = f.raid(g, low, 1f, ids)!!; assertEquals(1, fourth.adults[0].broken); assertFalse(f.warned)
        // and nobody gets past the Wardens' people at the gate
        g = game(); f = g.factions; f.guard = 2; assertNull(f.raid(g, low, 1f, ids)); assertTrue(g.neighborhood.bands.roaming.isEmpty())
        // a household with a grudge of its own is nobody's business but its own
        g = game(); f = g.factions; f.move(Faction.TALLY, 60)
        val own = Band(900, listOf(Survivor("a", true, Arms.BAT, 1)), ArrayList()).also { it.mood = Mood.HOSTILE; it.knows = 2; g.neighborhood.bands.roaming.add(it) }
        assertTrue(own === f.raid(g, low, 1f, ids)); assertNull(f.sworn[own.id])
    }

    @Test fun friendsSendWordOfARaidAndCanBeAskedForHelp() {
        val g = game(); val f = g.factions; val bands = g.neighborhood.bands
        bands.cased = 2; assertTrue(f.night(g).isEmpty()); assertFalse(f.warned)
        f.move(Faction.ROW, 40); val told = f.night(g); assertTrue(told.single().contains("Row")); assertTrue(f.warned); assertTrue(f.night(g).isEmpty())
        // help is for friends, costs some of their good opinion, and is not to be had every day
        assertFalse(f.canAsk(Faction.WARDENS, 1)); assertNull(f.ask(g, Faction.WARDENS, low))
        val row = f.of(Faction.ROW); val food = g.stash.count { it.kind == ItemKind.FOOD }
        assertNotNull(f.ask(g, Faction.ROW, low)); assertEquals(food + 2, g.stash.count { it.kind == ItemKind.FOOD }); assertEquals(row - Factions.FAVOUR, f.of(Faction.ROW))
        assertFalse(f.canAsk(Faction.ROW, 1 + Factions.EVERY - 1)); assertTrue(f.canAsk(Faction.ROW, 1 + Factions.EVERY))
        // the Wardens stand at the gate for three nights
        f.move(Faction.WARDENS, 40); assertNotNull(f.ask(g, Faction.WARDENS, low)); assertEquals(Factions.GUARD, f.guard)
        repeat(Factions.GUARD - 1) { f.night(g) }; assertEquals(1, f.guard); assertTrue(f.night(g).any { "gate" in it }); assertEquals(0, f.guard)
        // the Tally call off their own scout
        f.move(Faction.TALLY, 100); bands.cased = 2; assertNotNull(f.ask(g, Faction.TALLY, low)); assertEquals(0, bands.cased)
        for (x in Faction.values()) assertTrue(f.line(x, 1).startsWith(x.label))
    }

    @Test fun theMapIsDealtOutInQuartersAndTheHomeStreetsAreNobodys() {
        val n = hood(); val base = n.base!!
        assertNull(Factions.ground(n, base))
        val held = n.houses.groupBy { Factions.ground(n, it) }
        for (f in listOf(Faction.TALLY, Faction.ROW, Faction.WARDENS)) assertTrue(held[f].orEmpty().isNotEmpty(), f.label)
        assertNull(held[Faction.CARRIERS])
        assertTrue(n.houses.filter { Math.hypot((it.cx - base.cx).toDouble(), (it.cy - base.cy).toDouble()) < Factions.HOME }.all { Factions.ground(n, it) == null })
        // every house has a way through somebody's ground, its own or the nearest
        assertTrue(n.houses.filter { !it.base }.all { Roads.toward(n, it) != null })
    }

    @Test fun theBackStreetsAreQuietAndSlow() {
        val g = game().also { it.neighborhood = hood() }; val r = g.roads; val house = on(g, Faction.WARDENS)
        assertEquals(listOf(Way.DIRECT, Way.BACK, Way.GROUND), r.ways(g, house)); for (w in Way.values()) assertTrue(r.brief(g, w, house).isNotEmpty())
        r.begin(g, Way.DIRECT, trip(house), high); assertEquals(1f, r.crowd(g)); assertEquals(0, r.owed); assertTrue(r.stops.isEmpty())
        // by day in the dry the delay is a roll
        assertFalse(Roads.bad(g))
        r.begin(g, Way.BACK, trip(house), high); assertEquals(Roads.BACK_DEAD, r.crowd(g)); assertFalse(r.delayed)
        r.begin(g, Way.BACK, trip(house), low); assertTrue(r.delayed); assertEquals(1, r.owed)
        // and it is paid in a section of the day on coming home, and said
        assertEquals(Hour.MORNING, g.camp.hour); assertEquals(1, r.settle(g).size); assertEquals(Hour.AFTERNOON, g.camp.hour); assertEquals(0, r.owed)
        // after dark it is certain
        g.spend(); assertEquals(Hour.NIGHT, g.camp.hour); assertTrue(Roads.bad(g))
        r.begin(g, Way.BACK, trip(house), high); assertTrue(r.delayed)
    }

    @Test fun meetingsOnTheRoadComeOnlyWithTheExtremesOn() {
        val g = game().also { it.neighborhood = hood() }; val r = g.roads; val house = on(g, Faction.WARDENS)
        r.begin(g, Way.DIRECT, trip(house), low); assertTrue(r.stops.isEmpty())
        g.extremes = true; r.begin(g, Way.DIRECT, trip(house), low)
        val stop = r.stops.single(); assertEquals(Meeting.FIGURE, stop.meeting); assertEquals(1, stop.at); assertTrue(stop === r.due(1))
    }

    @Test fun aCheckpointCanBePaidTalkedRoundLeftOrForced() {
        fun at(): Triple<Game, Stop, MapHouse> { val g = game().also { it.neighborhood = hood() }; val house = on(g, Faction.WARDENS)
            g.roads.begin(g, Way.GROUND, trip(house), high); return Triple(g, g.roads.stops.single(), house) }
        var (g, stop) = at(); var r = g.roads; val f = g.factions
        assertEquals(Meeting.CHECKPOINT, stop.meeting); assertEquals(Faction.WARDENS, stop.faction); assertTrue(stop === r.due(stop.at)); assertEquals(1f, r.crowd(g))
        assertEquals(listOf(Choice.PAY, Choice.TALK, Choice.BACK, Choice.FORCE), r.choices(g, stop))
        // talk that fails cannot be tried again; the toll still stands
        assertTrue(r.choose(g, stop, Choice.TALK, high, ids).again); assertFalse(stop.done); assertFalse(Choice.TALK in r.choices(g, stop))
        // the toll is one thing they have a use for, the least of them, and it is remembered
        val had = g.inventory.count; val paid = r.choose(g, stop, Choice.PAY, low, ids)
        assertFalse(paid.again || paid.back); assertEquals(had - 1, g.inventory.count); assertEquals(Factions.TOLL, f.of(Faction.WARDENS)); assertTrue(stop.done); assertNull(r.due(stop.at))
        // with nothing they want, it cannot be paid
        at().let { (g2, s2) -> for (i in g2.inventory.slots.indices) g2.inventory.remove(i)
            assertTrue(g2.roads.choose(g2, s2, Choice.PAY, low, ids).again); assertTrue("nothing" in g2.roads.label(g2, s2, Choice.PAY)) }
        // talked round, they think a point better of the house
        at().let { (g2, s2) -> val o = g2.roads.choose(g2, s2, Choice.TALK, low, ids); assertFalse(o.again); assertEquals(1, g2.factions.of(Faction.WARDENS)) }
        // turning back calls the trip off
        at().let { (g2, s2) -> assertTrue(g2.roads.choose(g2, s2, Choice.BACK, low, ids).back) }
        // forcing it is a fight with theirs, and winning it is held against the house
        at().let { (g2, s2) -> val o = g2.roads.choose(g2, s2, Choice.FORCE, low, ids); val b = o.foes!!
            assertEquals(2, b.adults.size); assertTrue(o.flee); assertEquals(Faction.WARDENS, g2.factions.sworn[b.id])
            val alarm = g2.neighborhood.bands.alarm; o.won!!(); assertEquals(-Factions.BEATEN, g2.factions.of(Faction.WARDENS)); assertEquals(alarm + Roads.FORCED_ALARM, g2.neighborhood.bands.alarm) }
        // hostile, the price is two and there is no talking; friendly, nobody stops the party and the dead are few
        g = game().also { it.neighborhood = hood() }; r = g.roads; g.factions.move(Faction.WARDENS, -60)
        r.begin(g, Way.GROUND, trip(on(g, Faction.WARDENS)), high); stop = r.stops.single()
        assertFalse(Choice.TALK in r.choices(g, stop)); assertTrue("2 things" in r.label(g, stop, Choice.PAY))
        val bag = g.inventory.count; r.choose(g, stop, Choice.PAY, low, ids); assertEquals(bag - 2, g.inventory.count)
        g.factions.move(Faction.WARDENS, 120); r.begin(g, Way.GROUND, trip(on(g, Faction.WARDENS)), high); assertTrue(r.stops.isEmpty()); assertEquals(Roads.SAFE, r.crowd(g))
    }

    @Test fun aFigureInTheRoadIsACarrierALookoutOrOneOfTheDead() {
        val g = game(); val r = g.roads; val bands = g.neighborhood.bands
        fun figure(twist: Int) = Stop(1, Meeting.FIGURE, twist = twist)
        assertEquals(listOf(Choice.WAIT, Choice.ROUND, Choice.APPROACH), r.choices(g, figure(0)))
        // waiting may cost a section; going round may cost a fall
        r.choose(g, figure(0), Choice.WAIT, high, ids); assertFalse(r.waited); r.choose(g, figure(0), Choice.WAIT, low, ids); assertTrue(r.waited); assertEquals(1, r.owed)
        val hp = g.player.health; r.choose(g, figure(0), Choice.ROUND, high, ids); assertEquals(hp, g.player.health)
        r.choose(g, figure(0), Choice.ROUND, low, ids); assertEquals(hp - Roads.ROUND_HIT, g.player.health); assertTrue(Wound.SPRAIN in g.player.wounds)
        // a carrier trades, and is one of theirs
        val trade = r.choose(g, figure(0), Choice.APPROACH, low, ids).trade!!; assertEquals(Faction.CARRIERS, g.factions.sworn[trade.id]); assertTrue(trade.loot.size >= 2)
        // a lookout reports, unless those he watches for are friends
        assertFalse(bands.watched); val leak = bands.leak
        val o = r.choose(g, figure(Roads.CARRIER), Choice.APPROACH, low, ids); assertNull(o.trade); assertEquals(0, o.dead); assertTrue(bands.watched); assertEquals(leak + Roads.LOOKOUT_LEAK, bands.leak)
        bands.watched = false; g.factions.move(Faction.TALLY, 60); r.choose(g, figure(Roads.CARRIER), Choice.APPROACH, low, ids); assertFalse(bands.watched)
        // and the rest are dead on their feet
        assertEquals(1, r.choose(g, figure(99), Choice.APPROACH, low, ids).dead)
    }

    @Test fun aCarAndACallForHelpAreWhatTheyAreAndNotWhatTheyLook() {
        val g = game(); val r = g.roads; val bands = g.neighborhood.bands; val f = g.factions
        // a quiet search finds nothing or something; a loud one brings the dead first
        val car = { Stop(1, Meeting.CAR) }
        assertEquals(0, r.choose(g, car(), Choice.PASS, low, ids).dead)
        val quiet = r.choose(g, car(), Choice.SEARCH, high, ids); assertEquals(0, quiet.dead); assertNull(quiet.won)
        val bag = g.inventory.count; val loud = r.choose(g, car(), Choice.SEARCH, low, ids); assertEquals(2, loud.dead); assertEquals(bag, g.inventory.count)
        loud.won!!(); assertEquals(bag + 1, g.inventory.count)
        // bait: a blow, and two of the Tally's
        val hp = g.player.health; val bait = r.choose(g, Stop(1, Meeting.CALL, twist = 0), Choice.ANSWER, low, ids)
        assertEquals(hp - Roads.BAIT_HIT, g.player.health); assertEquals(2, bait.foes!!.adults.size); assertFalse(bait.flee)
        val tally = f.of(Faction.TALLY); bait.won!!(); assertEquals(tally - Factions.BEATEN, f.of(Faction.TALLY))
        // real: the dead to put down, and somebody alive to say who came
        val real = r.choose(g, Stop(1, Meeting.CALL, twist = 99), Choice.ANSWER, high, ids); assertEquals(1, real.dead); assertNull(real.foes)
        val row = f.of(Faction.ROW); val rep = bands.reputation; val good = g.morality; real.won!!()
        assertEquals(row + 4, f.of(Faction.ROW)); assertEquals(rep + 2, bands.reputation); assertEquals(good + Deed.HELP.weight, g.morality)
        // walking past is judged, whatever it was
        val was = g.morality; r.choose(g, Stop(1, Meeting.CALL, twist = 0), Choice.IGNORE, low, ids); assertEquals(was + Deed.ABANDON.weight, g.morality)
        // friends of the house do not bait it
        f.move(Faction.TALLY, 100); assertNull(r.choose(g, Stop(1, Meeting.CALL, twist = 0), Choice.ANSWER, high, ids).foes)
    }

    @Test fun stayingFarTooLongInAHouseCostsASectionOfTheDay() {
        val g = Game().also { it.extremes = false; it.neighborhood = hood() }; val n = g.neighborhood
        val v = n.houses.mapNotNull { HouseVisit.of(n, it, dots, listOf("z1", "z2")) }.first { !HouseClock.shuttered(n.seed, it.house.id) }
        val clock = HouseClock(g, v, rnd = high)
        repeat(HouseClock.LIMIT + HouseClock.LATE - 1) { clock.moved() }; assertFalse(g.roads.late)
        assertTrue(clock.moved().any { "one more section" in it }); assertTrue(g.roads.late); assertEquals(1, g.roads.owed)
        assertEquals(Hour.MORNING, g.camp.hour); assertTrue(g.roads.settle(g).single().contains("too long")); assertEquals(Hour.AFTERNOON, g.camp.hour); assertFalse(g.roads.late)
        // the next trip starts clean
        g.roads.late = true; g.roads.begin(g, Way.DIRECT, trip(v.house), high); assertEquals(0, g.roads.owed)
    }

    @Test fun aScoutLiesUntilHeIsOutmatchedAndCanBeTalkedDown() {
        val g = game(); val f = g.factions; val scout = Game.Lurk.SCOUT
        assertEquals(Faction.TALLY, Doorstep.sender(g, scout)); assertEquals(0, Doorstep.presence(g, scout)); assertEquals(3, Doorstep.nerve(g, scout))
        for (a in Ask.values()) Doorstep.answer(g, scout, a).let { assertFalse(it.truth); assertEquals(Motive.HOSTILE, it.motive) }
        assertFalse(f.warned); assertFalse(Doorstep.talkDown(g, scout))
        // a knife in the hand and somebody at the shoulder: he names who sent him, and the raid is expected
        g.inventory.toggleEquip(g.inventory.slots.indexOf(Items.knife)); g.lead(g.party[0], g.party[1]); assertEquals(2, Doorstep.presence(g, scout))
        val named = Doorstep.answer(g, scout, Ask.SENT); assertTrue(named.truth); assertTrue(Faction.TALLY.label in named.text); assertTrue(f.warned)
        assertFalse(Doorstep.canTalkDown(g, scout))
        // a gun settles it: he goes, and says nothing to anybody
        assertTrue(g.inventory.add(Items.pistol)); g.inventory.toggleEquip(g.inventory.slots.indexOf(Items.pistol)); assertEquals(3, Doorstep.presence(g, scout))
        assertTrue(Doorstep.talkDown(g, scout)); assertNull(g.lurker)
        // standing with those who sent him counts as much as a weapon
        val h = game(); h.factions.move(Faction.TALLY, 60); assertEquals(2, Doorstep.presence(h, scout))
        // the Wardens' own take more moving
        val w = game(); w.factions.move(Faction.WARDENS, -60); assertEquals(Faction.WARDENS, Doorstep.sender(w, scout)); assertEquals(4, Doorstep.nerve(w, scout))
    }

    @Test fun aTailIsNamedMoreEasilyAndIsSometimesOnlyACarrier() {
        val g = game(); val tail = Game.Lurk.TAIL
        assertEquals(Faction.TALLY, Doorstep.sender(g, tail)); assertFalse(Doorstep.answer(g, tail, Ask.SENT).truth)
        g.inventory.toggleEquip(g.inventory.slots.indexOf(Items.knife))
        val named = Doorstep.answer(g, tail, Ask.SENT); assertTrue(named.truth); assertTrue(Faction.TALLY.label in named.text); assertTrue(g.factions.warned)
        assertFalse(Doorstep.talkDown(g, tail)); g.lead(g.party[0], g.party[1]); assertTrue(Doorstep.talkDown(g, tail))
        // on day 1 the afternoon's tail is a Carrier: no lies, nothing to fear, and he goes when told
        g.spend(); assertEquals(Hour.AFTERNOON, g.camp.hour); assertEquals(Faction.CARRIERS, Doorstep.sender(g, tail)); assertNull(Doorstep.motive(g, tail))
        for (a in Ask.values()) assertTrue(Doorstep.answer(g, tail, a).truth)
        val had = g.factions.of(Faction.CARRIERS); assertTrue(Doorstep.talkDown(g, tail)); assertEquals(had + 1, g.factions.of(Faction.CARRIERS))
    }

    @Test fun theWoundedTellTheTruthAndRefugeesAnswerByWhatTheyAreAfter() {
        val g = game(); val bands = g.neighborhood.bands
        val hurt = bands.wanderers(low, ids, 1)
        for (a in Ask.values()) Doorstep.answer(g, Game.Lurk.WOUNDED, a, hurt).let { assertTrue(it.truth); assertNull(it.motive) }
        // being asked warms them, so far and no further
        assertEquals(Doorstep.WARMEST, hurt.disposition); Doorstep.answer(g, Game.Lurk.WOUNDED, Ask.WHO, hurt); assertEquals(Doorstep.WARMEST, hurt.disposition)
        // honest people with nothing to eat say so, and can be given it at the door
        val honest = Band(800, listOf(Survivor("a", true, Arms.FISTS, 0), Survivor("b", true, Arms.FISTS, 4)), ArrayList())
        assertEquals(Intent.HONEST, honest.intent); val want = Doorstep.want(g, honest)!!; assertEquals(Want.FOOD, want.want)
        val said = Doorstep.answer(g, Game.Lurk.REFUGEES, Ask.WANT, honest); assertTrue(said.truth); assertEquals(want.line, said.text); assertEquals(Doorstep.WARMED, honest.disposition)
        assertTrue(Doorstep.answer(g, Game.Lurk.REFUGEES, Ask.SENT, honest).truth)
        // predators lie about all of it, ask for nothing, and are not warmed by being asked
        val wolves = Band(801, listOf(Survivor("a", true, Arms.KNIFE, 2), Survivor("b", true, Arms.BAT, 6)), arrayListOf(Items.herb))
        assertEquals(Intent.PREDATOR, wolves.intent); assertNull(Doorstep.want(g, wolves))
        for (a in Ask.values()) Doorstep.answer(g, Game.Lurk.REFUGEES, a, wolves).let { assertFalse(it.truth); assertEquals(Motive.HOSTILE, it.motive) }
        assertEquals(0, wolves.disposition)
    }
}
