package com.logie.brink.engine

import kotlin.random.Random

/**
 * What is found in the things searched in other houses. Each kind of furniture has its own mix: medicine in bathroom
 * cabinets, bullets and pills in drawers, a bit of everything in boxes and closets. What a given dot holds follows
 * from the neighbourhood's seed, so it is the same each visit until it is taken.
 */
object Loot {
    private val bullets = ItemCatalog.get("hand_gun_bullets")!!
    private val shells = ItemCatalog.get("shotgun_shells")!!
    private val spray = ItemCatalog.get("first_aid_spray")!!

    private val medical = listOf(Items.herb to 5, Items.painkillers to 5, Items.antiseptic to 4, spray to 1)
    private val pick = ItemCatalog.get("lockpick")!!
    // Ammunition is rare: about one find in twelve from a drawer, one in eight from a wardrobe, one in sixteen elsewhere.
    private val drawer = listOf(pick to 2, Items.painkillers to 3, bullets to 1, Items.flashlight to 1, Items.herb to 2, Supplies.batteries to 3)
    private val wardrobe = listOf(bullets to 1, shells to 1, Items.pistol to 1, Items.herb to 4, Items.flashlight to 2, Supplies.batteries to 3, Supplies.dried to 4)
    private val general = listOf(Items.herb to 3, bullets to 1, Items.antiseptic to 2, Items.painkillers to 2, Items.flashlight to 1, pick to 1, Supplies.tin to 3, Supplies.dried to 2, Supplies.batteries to 1)
    /** Where food was kept: mostly food, and now and then what else gets left in a kitchen. */
    private val larder = listOf(Supplies.tin to 6, Supplies.dried to 4, Items.herb to 1, Supplies.batteries to 1)
    /** Where tools were kept: batteries and lockpicks, the odd light, seldom a round. */
    private val tools = listOf(Supplies.batteries to 5, pick to 3, Items.flashlight to 2, Items.antiseptic to 2, Supplies.tin to 2, shells to 1)

    /** The mix for a piece of furniture, by its name on the dot. */
    fun table(name: String): List<Pair<ItemType, Int>> {
        val n = name.lowercase()
        return when {
            "medicine" in n || "vanity" in n || "linen" in n -> medical
            FOOD.any { it in n } -> larder
            TOOLS.any { it in n } -> tools
            "drawer" in n || "nightstand" in n -> drawer
            "closet" in n || "wardrobe" in n || "dresser" in n -> wardrobe
            else -> general
        }
    }

    /** The best of it, whatever the furniture: what is left in the bloodstained rooms nobody came back from. */
    private val epic = listOf(spray to 5, Items.firstAid to 3, shells to 2, bullets to 2, Items.flashlight to 1, Items.herb to 2, Items.pistol to 2, Items.pumpgun to 1, Supplies.tin to 4, Supplies.batteries to 2)

    /**
     * What a thing named [name] holds. In an untouched room: often nothing, usually one or two items. A turned-over
     * room is more dangerous and pays better (more of it, with sprays and shells in the mix); a bloodstained room
     * always holds two to four things from the best list.
     */
    fun roll(rnd: Random, name: String, state: RoomState = RoomState.TIDY): List<ItemType> {
        val v = rnd.nextFloat()
        val count = when (state) {
            RoomState.TIDY -> when { v < EMPTY -> 0; v < 0.75f -> 1; v < 0.95f -> 2; else -> 3 }
            RoomState.RANSACKED -> when { v < RANSACKED_EMPTY -> 0; v < 0.55f -> 1; v < 0.85f -> 2; else -> 3 }
            RoomState.BLOODY -> when { v < 0.5f -> 2; v < 0.85f -> 3; else -> 4 }
        }
        val t = when (state) { RoomState.TIDY -> table(name); RoomState.RANSACKED -> table(name) + listOf(spray to 2, shells to 1, bullets to 1); RoomState.BLOODY -> epic }
        val total = t.sumOf { it.second }
        return List(count) { var k = rnd.nextInt(total); t.first { k -= it.second; k < 0 }.first }
    }

    /** One good thing: behind a lock, for an objective, or dropped on the road. */
    fun bonus(rnd: Random): ItemType { var k = rnd.nextInt(epic.sumOf { it.second }); return epic.first { k -= it.second; k < 0 }.first }

    private val FOOD = listOf("fridge", "oven", "pantry", "freezer", "cooler", "cupboard", "grocery", "lunch", "bread", "food", "grill", "island", "peninsula")
    private val TOOLS = listOf("tool", "workbench", "parts", "glove box", "tackle", "utility")
    const val EMPTY = 0.35f
    const val RANSACKED_EMPTY = 0.2f
}
