package com.logie.brink.engine

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertSame
import kotlin.test.assertTrue

class GameTest {
    @Test fun healingItemsAreConsumedOnlyWhenHurt() {
        val g = Game(); val slot = g.inventory.slots.indexOf(Items.bandage)
        g.use(slot); assertSame(Items.bandage, g.inventory.slots[slot])      // full health: kept
        g.player.health = 40; assertEquals(Condition.CAUTION, g.player.condition)
        g.use(slot); assertEquals(70, g.player.health); assertNull(g.inventory.slots[slot])
        assertEquals(Condition.FINE, g.player.condition)
        g.player.health = 10; assertEquals(Condition.DANGER, g.player.condition)
    }

    @Test fun combiningFollowsRecipesInEitherOrder() {
        val g = Game(); val inv = g.inventory
        val f = inv.slots.indexOf(Items.flashlight); val b = inv.slots.indexOf(Items.batteries)
        assertNull(inv.combine(f, inv.slots.indexOf(Items.knife)))
        assertSame(Items.litFlashlight, inv.combine(b, f))
        assertSame(Items.litFlashlight, inv.slots[b]); assertNull(inv.slots[f])
        val made = inv.combine(inv.slots.indexOf(Items.bandage), inv.slots.indexOf(Items.antiseptic))
        assertSame(Items.firstAid, made)
        g.player.health = 5; g.use(inv.slots.indexOf(Items.firstAid)); assertEquals(100, g.player.health)
    }

    @Test fun equipTogglesAndFollowsTheItem() {
        val inv = Game().inventory; val k = inv.slots.indexOf(Items.knife)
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
        for (i in ItemCatalog.all + listOf(Items.knife, Items.flashlight, Items.litFlashlight, Items.antiseptic, Items.firstAid, Items.painkillers, Items.houseKey)) kotlin.test.assertTrue(java.io.File(dir, "${i.sprite}.png").exists(), i.id)
    }

    @Test fun aFallOnTheRoadEndsTheTripAndLeavesYouHurt() {
        val g = Game()
        val house = MapHouse(2, 100f, 100f, 60f, 60f, Vec2(0f, 1f), false)
        g.neighborhood = Neighborhood(listOf(MapHouse(1, 10f, 10f, 60f, 60f, Vec2(0f, 1f), true), house), null, 1L)
        g.player.health = 90
        g.collapse()
        assertEquals(Game.COLLAPSE_HEALTH, g.player.health)
        assertTrue(g.trip == null)
    }
}
