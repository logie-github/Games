package com.logie.brink.engine

enum class ItemKind { WEAPON, HEAL, TOOL, KEY, PART, AMMO, MISC }

class ItemType(val id: String, val name: String, val description: String, val kind: ItemKind, val heal: Int = 0,
               /** Asset name under assets/items/ (without .png); null draws a vector icon. */
               val sprite: String? = null,
               /** Damage of a weapon in a fight (bare hands do 3). */
               val power: Int = 0) {
    val equippable get() = kind == ItemKind.WEAPON || kind == ItemKind.TOOL
}

object Items {
    val knife = ItemType("knife", "Knife", "A sturdy knife. Better than bare hands.", ItemKind.WEAPON, sprite = "knife", power = 10)
    val flashlight = ItemType("flashlight", "Flashlight", "A flashlight. The batteries are dead.", ItemKind.PART, sprite = "blue_flashlight")
    val batteries = ItemType("batteries", "Batteries", "Two fresh AA batteries.", ItemKind.PART)
    val litFlashlight = ItemType("flashlight_lit", "Flashlight (working)", "A flashlight with fresh batteries. Equip it to light the way.", ItemKind.TOOL, sprite = "blue_flashlight")
    val bandage = ItemType("bandage", "Bandage", "A roll of gauze. Treats minor wounds.", ItemKind.HEAL, heal = 30)
    val antiseptic = ItemType("antiseptic", "Antiseptic", "A bottle of antiseptic. Not much use on its own.", ItemKind.PART, sprite = "green_vial")
    val firstAid = ItemType("first_aid", "First Aid Kit", "Cleaned and dressed properly. Restores full health.", ItemKind.HEAL, heal = 100, sprite = "first_aid_spray")
    val painkillers = ItemType("painkillers", "Painkillers", "Takes the edge off. Restores a little health.", ItemKind.HEAL, heal = 15, sprite = "red_vial")
    val cannedFood = ItemType("canned_food", "Canned Food", "A tin of beans, still sealed. Restores some health.", ItemKind.HEAL, heal = 25)
    val houseKey = ItemType("house_key", "House Key", "The key to the front door.", ItemKind.KEY, sprite = "brass_key")

    /** Unordered pairs that combine into something new. */
    private val recipes: Map<Set<String>, ItemType> = mapOf(
        setOf(flashlight.id, batteries.id) to litFlashlight,
        setOf(bandage.id, antiseptic.id) to firstAid,
    )
    fun combine(a: ItemType, b: ItemType): ItemType? = recipes[setOf(a.id, b.id)]
}

enum class Condition { FINE, CAUTION, DANGER }

/**
 * How a playable character grows, after the manner of Final Fantasy VII: everybody levels on the same shape of curve
 * (the experience for a level rises with its square) but each at their own [rate], and each level adds to health,
 * strength, vitality, dexterity and luck by that character's own amounts. Level 20 is the top.
 */
class Growth(val id: String, val rate: Float, val hp: Int, val strength: Float, val vitality: Float, val dexterity: Float, val luck: Float) {
    /** Experience in all needed to be at [level]. */
    fun total(level: Int): Int { val n = (level - 1).coerceIn(0, MAX_LEVEL - 1); return (rate * (6 * n * n + 10 * n)).toInt() }

    companion object {
        const val MAX_LEVEL = 20
        /** The playable characters (the humans set). Quick learners are frailer; the sturdy ones learn slowly. */
        val all = listOf(
            Growth("leon", 1.00f, 6, 0.50f, 0.20f, 0.25f, 0.005f),            // the all-rounder
            Growth("jill", 0.95f, 5, 0.40f, 0.15f, 0.40f, 0.008f),            // quick and lucky
            Growth("claire", 0.90f, 5, 0.45f, 0.15f, 0.35f, 0.006f),          // learns fastest
            Growth("brad", 1.05f, 7, 0.45f, 0.25f, 0.20f, 0.004f),            // steady
            Growth("ben", 1.15f, 8, 0.60f, 0.30f, 0.10f, 0.003f),             // the heavy hitter, slow to level
            Growth("briefcase_woman", 1.00f, 5, 0.35f, 0.20f, 0.30f, 0.010f), // the luckiest
        )
        fun of(id: String) = all.firstOrNull { it.id == id } ?: all[0]
    }
}

class Player(val name: String, val growth: Growth = Growth.of("leon")) {
    var level = 1
        private set
    /** Experience earned in all. */
    var xp = 0
        private set
    val maxHealth get() = MAX_HEALTH + growth.hp * (level - 1)
    /** Added to every blow. */
    val strength get() = (growth.strength * (level - 1)).toInt()
    /** Taken off every blow received. */
    val vitality get() = (growth.vitality * (level - 1)).toInt()
    /** Added to the turn-order speed. */
    val dexterity get() = (growth.dexterity * (level - 1)).toInt()
    val critChance get() = 0.10f + growth.luck * (level - 1)
    /** Experience still needed for the next level; 0 at the top. */
    val toNext get() = if (level >= Growth.MAX_LEVEL) 0 else growth.total(level + 1) - xp

    /** Adds experience; returns how many levels it made. Each level's extra health is there at once. */
    fun gain(amount: Int): Int {
        if (level >= Growth.MAX_LEVEL) return 0
        xp += amount.coerceAtLeast(0)
        var ups = 0
        while (level < Growth.MAX_LEVEL && xp >= growth.total(level + 1)) { level++; ups++; health += growth.hp }
        if (level >= Growth.MAX_LEVEL) xp = growth.total(Growth.MAX_LEVEL)
        return ups
    }

    var health = MAX_HEALTH
        set(v) { field = v.coerceIn(0, maxHealth) }
    val condition get() = when {
        health >= 67 -> Condition.FINE
        health >= 34 -> Condition.CAUTION
        else -> Condition.DANGER
    }
    companion object { const val MAX_HEALTH = 100 }
}

/** A fixed number of slots; the equipped item stays in its slot and is only marked. */
class Inventory(val capacity: Int = 8) {
    val slots = arrayOfNulls<ItemType>(capacity)
    /** Slot index of the equipped item, or -1. */
    var equippedSlot = -1
        private set
    val equipped get() = slots.getOrNull(equippedSlot)

    fun add(item: ItemType): Boolean {
        val i = slots.indexOfFirst { it == null }
        if (i < 0) return false
        slots[i] = item; return true
    }

    fun remove(slot: Int) {
        slots[slot] = null
        if (equippedSlot == slot) equippedSlot = -1
    }

    /** Equips the item in [slot], or unequips it when it is already equipped. */
    fun toggleEquip(slot: Int): Boolean {
        val item = slots.getOrNull(slot) ?: return false
        if (!item.equippable) return false
        equippedSlot = if (equippedSlot == slot) -1 else slot
        return true
    }

    fun unequip() { equippedSlot = -1 }

    /** Merges two slots into the first when a recipe exists; returns the new item. */
    fun combine(a: Int, b: Int): ItemType? {
        if (a == b) return null
        val made = Items.combine(slots[a] ?: return null, slots[b] ?: return null) ?: return null
        remove(a); remove(b); slots[a] = made
        return made
    }
}

class GameFile(val title: String, val text: String)

/** The overhead picture of the neighbourhood and where the base sits on it (image pixels). */
object AreaMap {
    const val IMAGE = "map/neighborhood.jpg"
    const val WIDTH = 1113
    const val HEIGHT = 834
    /** The base's lot: back fence to the pavement, between the side fences. */
    val baseLot: Polygon = listOf(Vec2(533f, 348f), Vec2(611f, 348f), Vec2(611f, 552f), Vec2(533f, 552f))
}

/** Everything the player carries between screens. */
class Game {
    val house = House()
    /** The houses on the map: generated from a seed, kept until [newGame]. */
    var neighborhood: Neighborhood = Neighborhood.empty()
    /** The walk planned on the map, if any. */
    var trip: Trip? = null
        private set

    /** Plans a walk from the base to [house]; false if there is no way there. */
    fun planTrip(house: MapHouse): Boolean { trip = neighborhood.tripTo(house); return trip != null }
    fun cancelTrip() { trip = null }
    /** The walk ended at the house's door. */
    fun finishTrip() { trip = null }
    /** Knocked out on the road: dragged back to the base, hurt, with the trip called off. */
    fun collapse() { trip = null; player.health = COLLAPSE_HEALTH }
    /** Starts over: every house on the map is generated afresh. */
    fun newGame(seed: Long = kotlin.random.Random.nextLong()) { neighborhood.reroll(seed); trip = null }
    val walk = Walkthrough(house)
    val player = Player("SURVIVOR")
    val inventory = Inventory().apply {
        add(Items.knife); add(Items.flashlight); add(Items.batteries)
        add(Items.bandage); add(Items.antiseptic); add(Items.painkillers); add(Items.houseKey)
    }
    val files = listOf(
        GameFile("Camera System", "Six cameras cover the property: front door, side yard, porch, driveway, front yard and backyard.\n\nThe monitor is in the office. Tap the left or right edge of the screen to switch feeds. A red lamp means something is moving on that feed."),
        GameFile("House Rules", "The living room connects to almost everything. The bedroom is the only way to the master bath and the closet.\n\nKeep the doors shut. Check the cameras before going anywhere near a window."),
        GameFile("Supplies", "A bandage alone treats a minor wound. Cleaned with antiseptic first, it does far more.\n\nThe flashlight is useless without batteries."),
    )

    companion object { const val COLLAPSE_HEALTH = 25 }

    /** Uses the item in [slot] on the player. Returns the line to show. */
    fun use(slot: Int): String {
        val item = inventory.slots.getOrNull(slot) ?: return ""
        return when {
            item.kind != ItemKind.HEAL -> "There is no use for the ${item.name} here."
            player.health >= player.maxHealth -> "No need to use the ${item.name} right now."
            else -> { player.health += item.heal; inventory.remove(slot); "Used the ${item.name}." }
        }
    }
}
