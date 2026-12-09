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
}
