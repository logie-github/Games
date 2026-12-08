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

    private fun band(bands: Bands, house: Int, loot: List<ItemType> = listOf(Items.cannedFood, Items.bandage, Items.batteries)) =
        bands.family(house) { Triple(listOf(Survivor("a", true, Arms.BAT, 1), Survivor("b", true, Arms.FISTS, 2), Survivor("c", false, Arms.FISTS, 3)), loot, 0) }!!

    @Test fun releasedBandsRoamAndSomeComeBackArmed() {
        var hostile = 0; var friendly = 0; var gifts = 0
        for (s in 0 until 2000) {
            val bands = Bands(); val b = band(bands, 5); val bag = Inventory()
            val before = b.loot.size
            val p = bands.release(b, Random(s), bag)
            assertTrue(b in bands.roaming); assertNull(bands.home[5]); assertNull(b.houseId)
            if (p.given.isNotEmpty()) { gifts++; assertEquals(Items.cannedFood, p.given[0]) }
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
        assertEquals(listOf<ItemType>(Items.cannedFood), bands.greet(b, bag).given)
        val got = (0 until 200).mapNotNull { bands.visit(Random(it), Inventory()) }
        assertTrue(got.isNotEmpty())
        assertNull(Bands().give(band(Bands(), 2), Inventory()))
    }

    @Test fun hostileBandsRaidAndPlunder() {
        val bands = Bands(); val b = band(bands, 1)
        bands.release(b, Random(1), Inventory()); b.mood = Mood.HOSTILE
        val raids = (0 until 1000).count { bands.raid(Random(it)) === b }
        assertTrue(raids in 180..320, "raids $raids")
        val bag = Inventory().apply { add(Items.knife); add(Items.houseKey); add(Items.bandage); add(Items.batteries); add(Items.painkillers); toggleEquip(0) }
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
            if (fight.state == BattleState.WON) { won++; assertEquals(b.loot.toList(), fight.loot.toList()); assertTrue(Items.cannedFood in inv.slots); assertTrue(turns in 4..9, "turns $turns") }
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
}
