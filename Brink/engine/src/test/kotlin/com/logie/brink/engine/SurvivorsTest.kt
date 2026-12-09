package com.logie.brink.engine

import kotlin.random.Random
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class SurvivorsTest {
    private val ids = (1..23).map { "n$it" }
    private val big = Household(2, 3)
    private val small = Household(1, 0)

    private fun avgFamily(h: Household, t: Float, r: Float, b: Float) =
        (0 until 4000).map { Survivors.family(Random(it), h, t, r, b, ids).size }.average()
    private fun avgLoot(n: Int, t: Float, r: Float, b: Float) = (0 until 4000).map { Survivors.loot(Random(it), n, t, r, b).size }.average()

    @Test fun cleanHomesAndBigHouseholdsHoldMorePeople() {
        assertTrue(avgFamily(big, 1f, 0f, 0f) > avgFamily(big, 0f, 1f, 0f))
        assertTrue(avgFamily(big, 0f, 1f, 0f) > avgFamily(big, 0f, 0f, 1f))
        assertTrue(avgFamily(big, 1f, 0f, 0f) > avgFamily(small, 1f, 0f, 0f))
    }

    @Test fun lootGrowsWithTheFamilyAndFallsWithTheBlood() {
        assertTrue(avgLoot(4, 1f, 0f, 0f) > avgLoot(2, 1f, 0f, 0f))
        assertTrue(avgLoot(4, 1f, 0f, 0f) > avgLoot(4, 0f, 1f, 0f))
        assertTrue(avgLoot(4, 0f, 1f, 0f) > avgLoot(4, 0f, 0f, 1f))
    }

    @Test fun aFamilyAlwaysHasAnAdultAndDistinctFaces() {
        for (s in 0 until 500) {
            val f = Survivors.family(Random(s), big, 1f, 0f, 0f, ids)
            if (f.isEmpty()) continue
            assertTrue(f.any { it.adult }); assertEquals(f.size, f.map { it.modelId }.toSet().size)
            assertTrue(f.filter { !it.adult }.all { it.arms == Arms.FISTS })
        }
    }

    private fun band(bands: Bands, house: Int, loot: List<ItemType> = listOf(Items.herb, Items.painkillers, Items.antiseptic)) =
        bands.family(house) { Triple(listOf(Survivor("a", true, Arms.BAT, 1), Survivor("b", true, Arms.FISTS, 2), Survivor("c", false, Arms.FISTS, 3)), loot, 0) }!!

    @Test fun releasedBandsRoamAndSomeComeBackArmed() {
        var hostile = 0; var friendly = 0; var gifts = 0
        for (s in 0 until 2000) {
            val bands = Bands(); val b = band(bands, 5); val bag = Inventory()
            val before = b.loot.size
            val p = bands.release(b, Random(s), bag)
            assertTrue(b in bands.roaming); assertNull(bands.home[5]); assertNull(b.houseId)
            if (p.given.isNotEmpty()) { gifts++; assertEquals(Items.herb, p.given[0]) }
            when (b.mood) {
                Mood.HOSTILE -> { hostile++; assertEquals(1, b.returns); assertTrue(b.adults[0].arms.ordinal > Arms.BAT.ordinal); assertTrue(b.loot.size >= before - p.given.size + 2) }
                Mood.FRIENDLY -> friendly++
                else -> {}
            }
        }
        assertTrue(hostile in 400..600, "hostile $hostile"); assertTrue(friendly in 600..800, "friendly $friendly"); assertTrue(gifts in 700..900, "gifts $gifts")
    }

    @Test fun kindnessMakesFriendsWhoShare() {
        val bands = Bands(); val b = band(bands, 1); val bag = Inventory().apply { add(Items.firstAid); add(Items.painkillers) }
        assertEquals(Items.painkillers, bands.give(b, bag))
        assertEquals(Mood.FRIENDLY, b.mood); assertTrue(b in bands.roaming)
        assertEquals(listOf<ItemType>(Items.herb), bands.greet(b, bag).given)
        val got = (0 until 200).mapNotNull { bands.visit(Random(it), Inventory()) }
        assertTrue(got.isNotEmpty())
        assertNull(Bands().give(band(Bands(), 2), Inventory()))
    }

    @Test fun whatIsKnownOfTheBaseBringsPeopleToIt() {
        val bands = Bands(); val ids = listOf("m1", "m2")
        // unknown, strangers hardly ever come; known to several households, they come often
        assertEquals(0, bands.exposure)
        val quiet = (0 until 1000).count { Bands().raid(Random(it), 1f, ids) != null }
        assertTrue(quiet in 5..45, "quiet $quiet")
        val kind = List(4) { band(bands, it + 1).also { b -> bands.share(b, Random(it), Inventory().apply { add(Items.herb) }) } }
        assertTrue(bands.exposure >= 4 * Survivors.KNOWS && bands.wealth > 0)
        val known = (0 until 1000).count { val b = bands.raid(Random(it), 1f, ids); if (b != null) bands.roaming.remove(b); b != null }
        assertTrue(known > quiet * 2, "known $known")
        // a household wiped out tells nobody: what they knew goes with them, and nothing is thought the worse of the player
        val before = bands.exposure; val rep = bands.reputation
        bands.felled(kind[0], kind[0].adults)
        assertTrue(bands.exposure < before); assertEquals(rep, bands.reputation)
        // one left alive is a witness
        val two = band(bands, 9); bands.felled(two, listOf(two.adults[0])); assertTrue(bands.reputation < rep && bands.alarm > 0)
        // a solo start, and the rest to be met
        val g = Game(); assertEquals(1, g.party.size); assertEquals(5, g.strangers.size); assertTrue(g.permadeath)
        assertNotNull(g.join(g.strangers[0])); assertEquals(2, g.party.size)
    }

    @Test fun hostileBandsRaidAndPlunder() {
        val bands = Bands(); val b = band(bands, 1)
        bands.release(b, Random(1), Inventory()); b.mood = Mood.HOSTILE; b.knows = 1
        val raids = (0 until 1000).count { bands.raid(Random(it)) === b }
        assertTrue(raids in 180..320, "raids $raids")
        val bag = Inventory().apply { add(Items.knife); add(Items.houseKey); add(Items.herb); add(Items.antiseptic); add(Items.painkillers); toggleEquip(0) }
        val taken = bands.plunder(b, bag, Random(3))
        assertEquals(2, taken.size); assertTrue(Items.knife in bag.slots && Items.houseKey in bag.slots)
        bands.beaten(b); assertTrue(bands.roaming.isEmpty()); assertNull(bands.raid(Random(1)))
    }

    @Test fun aFightWithSurvivorsPaysWhatTheyCarried() {
        val bands = Bands(); val b = band(bands, 1)
        assertEquals(2, b.enemies().size)
        var won = 0
        for (s in 0 until 200) {
            val p = Player("t"); val inv = Inventory().apply { add(Items.knife); toggleEquip(0) }
            val fight = Battle(p, inv, b.enemies(), Random(s), b.loot); fight.start()
            var turns = 0
            while (fight.state == BattleState.COMMAND && turns++ < 60) fight.attack(fight.living.first())
            if (fight.state == BattleState.WON) { won++; assertEquals(b.loot.toList(), fight.loot.toList()); assertTrue(Items.herb in inv.slots); assertTrue(turns in 4..9, "turns $turns") }
        }
        assertTrue(won > 150, "won $won")
    }

    @Test fun familiesLiveInRoomsWithoutZombiesAndStayUntilMet() {
        val n = Neighborhood.parse(java.io.File("../app/src/main/assets/map/houses.json").readText(), null, 4242L)
        val dots = HouseVisit.parseDots(java.io.File("../app/src/main/assets/house_rooms/dots.json").readText())
        val z = (1..36).map { "z$it" }
        val never = object : Random() { override fun nextBits(bitCount: Int) = -1 ushr (32 - bitCount) }
        var families = 0; var people = 0
        for (h in n.houses) {
            val v = HouseVisit.of(n, h, dots, z, ids, never) ?: continue
            val b = v.bands.firstOrNull() ?: continue
            families++; people += b.members.size
            val room = v.rooms.first { it.roomId == v.roomOf(b) }
            assertTrue(n.zombies(h, room.roomId, room.art.condition, z).isEmpty())
            val again = HouseVisit.of(n, h, dots, z, ids, never)!!
            assertEquals(v.roomOf(b), again.roomOf(b)); assertTrue(again.bands.first() === b)
            n.bands.release(b, Random(h.id), Inventory())
            assertTrue(HouseVisit.of(n, h, dots, z, ids, never)!!.bands.isEmpty())
        }
        assertTrue(families >= 3, "families $families"); assertTrue(people > families)
        // a band on the move turns up in other houses
        val seen = n.houses.count { h -> HouseVisit.of(n, h, dots, z, ids, Random(h.id))?.bands?.any { it in n.bands.roaming } == true }
        assertTrue(seen > 0)
        assertNotNull(n.bands.roaming.firstOrNull())
        n.reroll(1L); assertTrue(n.bands.roaming.isEmpty())
    }

    private fun solo(bands: Bands) = bands.family(9) { Triple(listOf(Survivor("a", true, Arms.BAT, 4)), listOf(Items.herb), 0) }!!

    @Test fun nobodyMentionsChildrenWhoAreNotThere() {
        val alone = solo(Bands()); val family = band(Bands(), 1)
        assertTrue(alone.kids.isEmpty() && family.kids.size == 1)
        for (mood in Mood.values()) for (s in 0 until 300) {
            alone.mood = mood
            for (list in listOf(Dialogue.wary, Dialogue.friendly, Dialogue.hostile, Dialogue.thanks, Dialogue.parting, Dialogue.broken, Dialogue.joining, Dialogue.refusing)) {
                val line = Dialogue.pick(list, alone, false, Random(s)).lowercase()
                assertTrue("kid" !in line && "child" !in line && "knife down" !in line, line)
                assertTrue(" we " !in " $line" && " us" !in line.replace("use", "") && "we'" !in line, line)
            }
        }
        assertTrue((0 until 300).any { "kids" in Dialogue.pick(Dialogue.wary, family, false, Random(it)) })
        assertTrue(Dialogue.all.size >= 50)
        assertEquals("The ${family.surname} family", family.title); assertEquals("2 adults, 1 child", family.summary); assertEquals(alone.surname, alone.title)
    }

    @Test fun hostileChoices() {
        var fights = 0
        for (s in 0 until 1000) {
            val bands = Bands(); val b = band(bands, 1); val bag = Inventory(); val p = Player("t"); p.health = 20; b.sour(90)
            val got = bands.exploit(b, Random(s), bag, p)
            if (got == null) { fights++; assertEquals(Mood.HOSTILE, b.mood); assertEquals(20, p.health); continue }
            assertEquals(3, got.given.size); assertEquals(70, p.health); assertTrue(b.adults.all { it.disposition == 15 } && b.kids.all { it.disposition == 90 }); assertTrue(b in bands.roaming)
        }
        assertTrue(fights in 200..300, "fights $fights")
        val bands = Bands(); val b = band(bands, 1); val hp = b.enemies()[0].maxHp; b.sour(60)
        run { val k = band(Bands(), 1); k.sour(90); val p = Player("t"); p.health = 20; var i = 0; var got: Parting? = null
            while (got == null) got = Bands().exploit(k, Random(i++), Inventory(), p, k.kids)
            assertTrue(got.given.isEmpty()); assertTrue(k.loot.size >= 3); assertEquals(20, p.health); assertEquals(15, k.kids[0].disposition); assertTrue(k.adults.all { it.disposition == 90 }) }
        run { val k = band(Bands(), 1); val e = k.enemies(k.kids)[0]; assertEquals(1, e.maxHp); assertEquals(1, e.atk); assertEquals(0, e.xp); assertEquals(3, k.enemies(k.members).size)
            assertTrue(k.shareOf(emptyList()).isEmpty()); assertTrue(!Bands().felled(k, k.kids)); assertEquals(2, k.members.size) }
        // a child can be the one insulted: it costs their good opinion and nothing else
        run { val k = band(Bands(), 1); k.sour(60); var i = 0; while (Bands().degrade(k, Random(i), Inventory(), k.kids) == null) i++
            assertEquals(20, k.kids[0].disposition); assertTrue(k.adults.all { it.disposition == 60 && it.broken == 0 }); assertEquals(2, k.enemies().size) }
        // one of the two adults is picked out
        val one = listOf(b.adults[0])
        var s = 0; while (bands.degrade(b, Random(s), Inventory(), one) == null) s++
        assertEquals(1, b.adults[0].broken); assertEquals(0, b.adults[1].broken); assertEquals(20, b.adults[0].disposition); assertEquals(60, b.adults[1].disposition)
        assertTrue(b.enemies(one)[0].maxHp < hp || b.returns > 0); assertEquals(1, b.enemies(one).size)
        assertTrue(!bands.capture(b, one)); assertEquals(1, b.adults.size); assertEquals(1, bands.captives.size); assertEquals(0, bands.captives[0].disposition)
        assertTrue(bands.felled(b, b.adults)); assertTrue(b !in bands.roaming)
        assertTrue((0 until 50).any { bands.produce(Random(it), Inventory()) != null })
        val rebel = (0 until 200).firstNotNullOf { bands.revolt(Random(it)) }
        bands.escaped(rebel, Random(1)); assertTrue(bands.captives.isEmpty() && rebel in bands.roaming && rebel.mood == Mood.HOSTILE)
        // a share of the loot for a share of the adults
        val c = band(Bands(), 1); assertEquals(2, c.shareOf(listOf(c.adults[0])).size); assertEquals(3, c.shareOf(c.adults).size)
        val d = band(Bands(), 1); assertTrue(!Bands().felled(d, listOf(d.adults[0]))); assertEquals(2, d.members.size); assertEquals(Mood.HOSTILE, d.mood)
    }

    @Test fun friendlyChoices() {
        val bands = Bands(); val b = band(bands, 1)
        assertTrue(!bands.recruit(b)); b.sour(-500); assertEquals(0, b.disposition); b.sour(500); assertEquals(100, b.disposition); b.sour(-100)
        bands.talk(b, Random(1)); assertEquals(25, b.disposition)
        var gave = 0; var got = 0
        for (s in 0 until 400) {
            val x = band(Bands(), 1); val bag = Inventory().apply { add(Items.painkillers) }
            val r = Bands().share(x, Random(s), bag)
            if (r.gave != null) { gave++; assertEquals(Items.painkillers, r.gave); assertTrue(Items.painkillers in x.loot) } else { got++; assertEquals(Items.herb, r.got) }
            assertEquals(50, x.disposition); assertEquals(Mood.FRIENDLY, x.mood)
        }
        assertTrue(gave in 150..250 && got in 150..250, "$gave $got")
        assertEquals(Items.herb, bands.share(b, Random(1), Inventory()).got); assertEquals(75, b.disposition)
        assertTrue(!bands.recruitable(b))
        bands.talk(b, Random(1)); assertTrue(bands.recruit(b)); assertTrue(b in bands.residents && bands.home[1] == null)
        val c = solo(bands)
        val left = (0 until 400).count { val x = solo(Bands()); val bs = Bands(); bs.flee(x, Random(it)).also { gone -> assertEquals(0, x.disposition); assertEquals(gone, x in bs.roaming) } }
        assertTrue(left in 150..250, "left $left")
        val calmed = (0 until 1000).count { c.mood = Mood.HOSTILE; bands.calm(c, Random(it)) }
        assertTrue(calmed in 240..360, "calmed $calmed")
    }
}
