package com.logie.brink.engine

import kotlin.random.Random

/**
 * What is found in the things searched in other houses. Each kind of furniture has its own mix: medicine in bathroom
 * cabinets, batteries and bullets in drawers, a bit of everything in boxes and closets. What a given dot holds follows
 * from the neighbourhood's seed, so it is the same each visit until it is taken.
 */
object Loot {
    private val bullets = ItemCatalog.get("hand_gun_bullets")!!
    private val shells = ItemCatalog.get("shotgun_shells")!!
    private val spray = ItemCatalog.get("first_aid_spray")!!

    private val medical = listOf(Items.bandage to 5, Items.painkillers to 5, Items.antiseptic to 4, spray to 1)
    private val drawer = listOf(Items.batteries to 5, Items.painkillers to 3, bullets to 3, Items.flashlight to 2, Items.bandage to 2)
    private val wardrobe = listOf(bullets to 4, shells to 3, Items.batteries to 3, Items.bandage to 2, Items.flashlight to 1)
    private val general = listOf(Items.batteries to 4, Items.bandage to 3, bullets to 3, Items.antiseptic to 2, Items.painkillers to 2, shells to 2, Items.flashlight to 1)

    /** The mix for a piece of furniture, by its name on the dot. */
    fun table(name: String): List<Pair<ItemType, Int>> {
        val n = name.lowercase()
        return when {
            "medicine" in n || "vanity" in n || "linen" in n -> medical
            "drawer" in n || "nightstand" in n -> drawer
            "closet" in n || "wardrobe" in n || "dresser" in n -> wardrobe
            else -> general
        }
    }

    /** What a thing named [name] holds: often nothing, usually one or two items; a [ransacked] room has been picked over. */
    fun roll(rnd: Random, name: String, ransacked: Boolean = false): List<ItemType> {
        val v = rnd.nextFloat()
        val count = if (ransacked) (if (v < RANSACKED_EMPTY) 0 else 1) else when { v < EMPTY -> 0; v < 0.75f -> 1; v < 0.95f -> 2; else -> 3 }
        val t = table(name); val total = t.sumOf { it.second }
        return List(count) { var k = rnd.nextInt(total); t.first { k -= it.second; k < 0 }.first }
    }

    const val EMPTY = 0.35f
    const val RANSACKED_EMPTY = 0.7f
}
