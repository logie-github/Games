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
    val flashlight = ItemType("flashlight", "Flashlight", "A flashlight. Equip it to light the way.", ItemKind.TOOL, sprite = "blue_flashlight")
    /** The everyday medicine and food of the houses. */
    val herb = ItemCatalog.get("green_herb")!!
    val antiseptic = ItemType("antiseptic", "Antiseptic", "A bottle of antiseptic. Not much use on its own.", ItemKind.PART, sprite = "green_vial")
    val firstAid = ItemType("first_aid", "First Aid Kit", "Cleaned and dressed properly. Restores full health.", ItemKind.HEAL, heal = 100, sprite = "first_aid_spray")
    val painkillers = ItemType("painkillers", "Painkillers", "Takes the edge off. Restores a little health.", ItemKind.HEAL, heal = 15, sprite = "red_vial")
    val houseKey = ItemType("house_key", "House Key", "The key to the front door.", ItemKind.KEY, sprite = "brass_key")

    /** Unordered pairs that combine into something new. */
    private val recipes: Map<Set<String>, ItemType> = mapOf(
        setOf(herb.id, antiseptic.id) to firstAid,
    )
    fun combine(a: ItemType, b: ItemType): ItemType? = recipes[setOf(a.id, b.id)]
}

enum class Condition { FINE, CAUTION, DANGER }

/** The four things a character is made of. Each starts low and is raised with the points every level brings. */
enum class Stat(val label: String, val effect: String) {
    INTELLECT("Intellect", "Critical hits, healing, experience"),
    AGILITY("Agility", "Turn order, dodging, running"),
    STRENGTH("Strength", "Damage of every blow"),
    STAMINA("Stamina", "Health, and blows shrugged off"),
}

/**
 * How a playable character grows, after the manner of Final Fantasy VII: everybody levels on the same shape of curve
 * (the experience for a level rises with its square) but each at their own [rate], and each starts from their own
 * [base] stats (intellect, agility, strength, stamina). Level 20 is the top.
 */
class Growth(val id: String, val rate: Float, val base: List<Int>, val name: String = id.replaceFirstChar { it.uppercase() }) {
    /** Experience in all needed to be at [level]. */
    fun total(level: Int): Int { val n = (level - 1).coerceIn(0, MAX_LEVEL - 1); return (rate * (6 * n * n + 10 * n)).toInt() }

    companion object {
        const val MAX_LEVEL = 20
        /** Points to spend on stats for each level gained, and the most any stat can reach. */
        const val POINTS = 5
        const val MAX_STAT = 75
        /** The playable characters (the humans set): 20 points each to begin with, laid out differently. */
        val all = listOf(
            Growth("leon", 1.00f, listOf(5, 5, 5, 5)),               // the all-rounder
            Growth("jill", 0.95f, listOf(5, 7, 4, 4)),               // quick
            Growth("claire", 0.90f, listOf(6, 6, 4, 4)),             // learns fastest
            Growth("brad", 1.05f, listOf(4, 5, 5, 6)),               // steady
            Growth("ben", 1.15f, listOf(3, 3, 7, 7)),                // the heavy hitter, slow to level
            Growth("briefcase_woman", 1.00f, listOf(8, 5, 3, 4), "Vera"),    // the sharpest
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
    private val stats = growth.base.toIntArray()
    /** Points not yet spent. */
    var points = 0
        private set
    fun stat(s: Stat) = stats[s.ordinal]
    fun canRaise(s: Stat) = points > 0 && stats[s.ordinal] < Growth.MAX_STAT
    /** Puts one point into [s]; false when there is none to spend or the stat is at its top. Stamina's extra health
     *  is there at once. */
    fun raise(s: Stat): Boolean {
        if (!canRaise(s)) return false
        val before = maxHealth
        stats[s.ordinal]++; points--
        health += maxHealth - before
        return true
    }

    // What the stats come to. Every stat counts from 5, an ordinary person's.
    val maxHealth get() = MAX_HEALTH + 2 * (stat(Stat.STAMINA) - 5)
    /** Added to every blow. */
    val damageBonus get() = Math.floorDiv(stat(Stat.STRENGTH) - 5, 5)
    /** Taken off every blow received. */
    val armour get() = (stat(Stat.STAMINA) - 5).coerceAtLeast(0) / 15
    /** Added to the turn-order speed. */
    val speedBonus get() = Math.floorDiv(stat(Stat.AGILITY) - 5, 5)
    /** The chance a blow aimed at the player misses. */
    val dodge get() = (0.12f + 0.003f * (stat(Stat.AGILITY) - 5)).coerceAtLeast(0.05f)
    val critChance get() = (0.10f + 0.004f * (stat(Stat.INTELLECT) - 5)).coerceAtLeast(0.02f)
    /** How much a healing item restores, and how much experience a fight pays, against the plain amounts. */
    val healing get() = 1f + 0.01f * (stat(Stat.INTELLECT) - 5)
    /** How many of the bag's slots this one can fill: four, and one more for every two points of strength, up to eight. */
    val carry get() = (4 + stat(Stat.STRENGTH) / 2).coerceIn(4, 8)
    val learning get() = 1f + 0.005f * (stat(Stat.INTELLECT) - 5)
    fun heals(item: ItemType) = (item.heal * healing).toInt()
    /** Experience still needed for the next level; 0 at the top. */
    val toNext get() = if (level >= Growth.MAX_LEVEL) 0 else growth.total(level + 1) - xp

    /** Adds experience; returns how many levels it made. Each level brings [Growth.POINTS] points to spend. */
    fun gain(amount: Int): Int {
        if (level >= Growth.MAX_LEVEL) return 0
        xp += amount.coerceAtLeast(0)
        var ups = 0
        while (level < Growth.MAX_LEVEL && xp >= growth.total(level + 1)) { level++; ups++; points += Growth.POINTS }
        if (level >= Growth.MAX_LEVEL) xp = growth.total(Growth.MAX_LEVEL)
        return ups
    }

    var health = maxHealth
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

    /** How many slots may be filled just now (whoever carries the bag may not manage all of it). */
    var limit: () -> Int = { capacity }
    val count get() = slots.count { it != null }

    fun add(item: ItemType): Boolean {
        val i = slots.indexOfFirst { it == null }
        if (i < 0 || count >= limit()) return false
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
    /** Everybody who can go out, each with a level, stats and health of their own. */
    val party = Growth.all.map { Player(it.name.uppercase(), it) }
    /** The one the player controls: whoever was picked for the trip. */
    var player = party[0]
        private set
    /** Whoever was picked to go along: fights beside the leader, is not seen while exploring, and carries a little. */
    var companion: Player? = null
        private set
    /** Sets who goes: [p] in front and, if anybody, [second] with them. What the bag can no longer hold goes to the stash. */
    fun lead(p: Player, second: Player? = null) {
        if (p !in party) return
        player = p; companion = second?.takeIf { it in party && it !== p }
        while (inventory.count > carry) unpack(inventory.slots.indices.lastOrNull { inventory.slots[it] != null && it != inventory.equippedSlot } ?: inventory.slots.indexOfLast { it != null })
    }
    /** How much of the bag can be filled: by the leader's strength, and one slot more with somebody along. */
    val carry: Int get() = minOf(inventory.capacity, player.carry + if (companion != null) 1 else 0)
    /** The ones who stayed at the base get some of their health back; called on every return. */
    fun rest() { for (p in party) if (p !== player && p !== companion) p.health += REST }
    /** A fight for whoever is out: the leader, and the companion while they are on their feet. */
    fun fight(enemies: List<Enemy>, spoils: List<ItemType>? = null): Battle = Battle(player, inventory, enemies, spoils = spoils, ally = companion?.takeIf { it.health > 0 })
    val inventory = Inventory().apply {
        add(Items.knife); add(Items.flashlight); add(Items.herb); add(Items.antiseptic); add(Items.painkillers); add(Items.houseKey)
        limit = { carry }
    }
    /** What is kept at the base: anything not packed for a trip. */
    val stash = ArrayList<ItemType>().apply { add(Items.herb); add(Items.herb); add(Items.painkillers); add(Items.antiseptic) }
    /** Packs the stash's item at [index] into the bag; false when the bag is full. */
    fun pack(index: Int): Boolean { val item = stash.getOrNull(index) ?: return false; if (!inventory.add(item)) return false; stash.removeAt(index); return true }
    /** Leaves what is in the bag's [slot] at the base. */
    fun unpack(slot: Int) { val item = inventory.slots.getOrNull(slot) ?: return; inventory.remove(slot); stash.add(item) }
    val files = listOf(
        GameFile("Camera System", "Six cameras cover the property: front door, side yard, porch, driveway, front yard and backyard.\n\nThe monitor is in the office. Tap the left or right edge of the screen to switch feeds. A red lamp means something is moving on that feed."),
        GameFile("House Rules", "The living room connects to almost everything. The bedroom is the only way to the master bath and the closet.\n\nKeep the doors shut. Check the cameras before going anywhere near a window."),
        GameFile("Supplies", "A green herb alone treats a wound. Combined with antiseptic, it does far more.\n\nWhat is not packed for a trip stays in the stash at the base."),
    )

    companion object { const val COLLAPSE_HEALTH = 25; const val REST = 20 }

    /** Uses the item in [slot] on the player. Returns the line to show. */
    fun use(slot: Int): String {
        val item = inventory.slots.getOrNull(slot) ?: return ""
        return when {
            item.kind != ItemKind.HEAL -> "There is no use for the ${item.name} here."
            player.health >= player.maxHealth -> "No need to use the ${item.name} right now."
            else -> { player.health += player.heals(item); inventory.remove(slot); "Used the ${item.name}." }
        }
    }
}
