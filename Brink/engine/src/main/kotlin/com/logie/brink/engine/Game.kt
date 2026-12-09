package com.logie.brink.engine

enum class ItemKind { WEAPON, HEAL, TOOL, KEY, PART, AMMO, MISC, FOOD }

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

    /** A firearm: what a shot does, the ammunition it takes, and what sort of gun it is (handgun, shotgun, rifle...). */
    class Gun(val power: Int, val ammo: Set<String>, val type: String = "")
    private val handgun = Gun(16, setOf("hand_gun_bullets"), "handgun")
    private val shotgun = Gun(26, setOf("shotgun_shells", "shotgun_shells_loose", "shotgun_shells_long", "shotgun_shells_short"), "shotgun")
    private val rifle = Gun(30, setOf("rifle_rounds"), "rifle")
    private val magnum = Gun(34, setOf("magnum_bullets"), "magnum")
    private val smg = Gun(20, setOf("machine_gun_bullets", "machine_gun_bullets_alt", "long_magazine"), "submachine gun")
    private val guns: Map<String, Gun> = listOf("browning_hp", "browning_hp_alt", "browning_hp_silver", "h_k_vp70", "handgun").associateWith { handgun } +
        listOf("remington_m1100", "remington_m1100_p", "pump_shotgun").associateWith { shotgun } +
        listOf("hunting_rifle", "compact_rifle").associateWith { rifle } +
        listOf("desert_eagle_50a_e", "desert_eagle_50a_e_alt", "desert_eagle_50a_e_custom", "colt_s_a_a").associateWith { magnum } +
        listOf("mac11_sub_machine_gun", "tactical_smg", "h_k_vp70_burst", "h_k_vp70_burst_alt").associateWith { smg }
    fun gun(item: ItemType?): Gun? = item?.let { guns[it.id] }
    /** How many shots one ammunition item is good for. */
    fun shots(item: ItemType): Int = if (item.kind != ItemKind.AMMO) 0 else when (item.id) {
        "hand_gun_bullets" -> 10; "shotgun_shells" -> 6; "magnum_bullets" -> 3; "rifle_rounds" -> 5
        "machine_gun_bullets", "machine_gun_bullets_alt" -> 15; "long_magazine" -> 20
        else -> 1
    }
    val pistol = ItemCatalog.get("browning_hp")!!
    val pumpgun = ItemCatalog.get("remington_m1100")!!

    /** Unordered pairs that combine into something new. */
    private val recipes: Map<Set<String>, ItemType> = mapOf(
        setOf(herb.id, antiseptic.id) to firstAid,
    )
    fun combine(a: ItemType, b: ItemType): ItemType? = recipes[setOf(a.id, b.id)]
}

enum class Condition { FINE, CAUTION, DANGER }

/** The four things a character is made of. Each starts low and is raised with the points every level brings. */
/** Something that does not heal overnight: [by] off [stat] until it has had its days, or been treated. */
enum class Wound(val label: String, val stat: Stat, val by: Int) {
    SPRAIN("a sprained ankle", Stat.AGILITY, 2), TORN_ARM("a torn arm", Stat.STRENGTH, 2),
    CRACKED_RIB("a cracked rib", Stat.STAMINA, 2), CONCUSSION("a knock to the head", Stat.INTELLECT, 2);
    companion object { const val DAYS = 5 }
}

enum class Stat(val label: String, val effect: String) {
    INTELLECT("Intellect", "Wider green and gold on every meter, critical hits, healing"),
    AGILITY("Agility", "A slower marker on every meter, turn order, dodging"),
    STRENGTH("Strength", "Damage of every blow"),
    STAMINA("Stamina", "Health (4 a point), and blows shrugged off"),
    SPIRIT("Spirit", "People warm to you faster, and hold less against you"),
}

/**
 * How a playable character grows, after the manner of Final Fantasy VII: everybody levels on the same shape of curve
 * (the experience for a level rises with its square) but each at their own [rate], and each starts from their own
 * [base] stats (intellect, agility, strength, stamina, spirit). Level 20 is the top.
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
            Growth("leon", 1.00f, listOf(5, 5, 5, 5, 5)),            // the all-rounder
            Growth("jill", 0.95f, listOf(5, 7, 4, 4, 5)),               // quick
            Growth("claire", 0.90f, listOf(6, 6, 4, 4, 6)),             // learns fastest
            Growth("brad", 1.05f, listOf(4, 5, 5, 6, 6)),               // steady
            Growth("ben", 1.15f, listOf(3, 3, 7, 7, 3)),                // the heavy hitter, slow to level
            Growth("briefcase_woman", 1.00f, listOf(8, 5, 3, 4, 7), "Vera"),    // the sharpest
        )
        fun of(id: String) = all.firstOrNull { it.id == id } ?: all[0]
    }
}

/** What each character learns, at levels 5, 10, 15 and 20. */
enum class Perk(val owner: String, val level: Int, val label: String, val effect: String) {
    STEADY("leon", 5, "Steady", "+10% critical hits"),
    SECOND_WIND("leon", 10, "Second Wind", "Once a fight, a killing blow leaves 1 health"),
    MARKSMAN("leon", 15, "Marksman", "Guns do a quarter more"),
    LEADER("leon", 20, "Leader", "Whoever is along hits half as hard again"),
    FIRST_STRIKE("jill", 5, "First Strike", "Every fight starts with a full gauge"),
    LIGHT_FINGERS("jill", 10, "Light Fingers", "A wider zone on the timing bar"),
    EVASIVE("jill", 15, "Evasive", "+10% dodge"),
    DOUBLE_TAP("jill", 20, "Double Tap", "One time in four, the gauge is half full after acting"),
    QUICK_STUDY("claire", 5, "Quick Study", "+15% experience"),
    MEDIC("claire", 10, "Medic", "Healing items restore 30% more"),
    SCAVENGER("claire", 15, "Scavenger", "The fallen drop things twice as often"),
    INSPIRE("claire", 20, "Inspire", "Whoever is along earns full experience"),
    THICK_SKIN("brad", 5, "Thick Skin", "+1 armour"),
    PACK_MULE("brad", 10, "Pack Mule", "Three more bag slots"),
    GUARD("brad", 15, "Guard", "Defend takes three quarters off a blow"),
    UNBREAKABLE("brad", 20, "Unbreakable", "+30 health"),
    HEAVY_HANDS("ben", 5, "Heavy Hands", "+2 damage"),
    CLEAVE("ben", 10, "Cleave", "A blow by hand carries half into another"),
    INTIMIDATE("ben", 15, "Intimidate", "A much wider zone on the timing bar"),
    RAGE("ben", 20, "Rage", "Half as hard again under a third health"),
    SILVER_TONGUE("briefcase_woman", 5, "Silver Tongue", "Talk wins 10 more disposition"),
    KEEN_EYE("briefcase_woman", 10, "Keen Eye", "Half the timing zone is gold"),
    HAGGLER("briefcase_woman", 15, "Haggler", "Share always comes your way when they have anything"),
    MASTERMIND("briefcase_woman", 20, "Mastermind", "Critical hits do triple");
    companion object { fun of(id: String) = values().filter { it.owner == id } }
}

class Player(val name: String, val growth: Growth = Growth.of("leon")) {
    fun has(p: Perk) = p.owner == growth.id && level >= p.level
    private fun perk(p: Perk, v: Float) = if (has(p)) v else 0f
    var level = 1
        private set
    /** Experience earned in all. */
    var xp = 0
        private set
    private val stats = growth.base.toIntArray()
    /** Points not yet spent. */
    var points = 0
        private set
    /** What is wrong that a night's sleep does not mend, and the days each has left. */
    val wounds = HashMap<Wound, Int>()
    /** Points off strength and agility for going hungry; a full supper clears it. */
    var weak = 0
    /** Stamina points added until the next morning; after Exploit it is three quarters of the stamina held. */
    var flush = 0
    fun stat(s: Stat) = (stats[s.ordinal] + (if (s == Stat.STAMINA) flush else 0) - wounds.keys.filter { it.stat == s }.sumOf { it.by } - lost.sumOf { it.costs[s] ?: 0 } - (if (s == Stat.STRENGTH || s == Stat.AGILITY) weak else 0)).coerceAtLeast(1)
    /** Where this one stands (-100..100) and what they think of how they are led (0..100). */
    var align = Morals.start[growth.id] ?: 0
    var approval = Morals.APPROVAL
    /** Days left to live with a bite, and where it is; null when not bitten. */
    var bitten: Pair<Limb, Int>? = null
    /** What has been cut off; it shows as a bandaged stump from then on. */
    val lost = HashSet<Limb>()
    /** Takes [w], if not already carrying it. */
    fun wound(w: Wound) { wounds[w] = Wound.DAYS; health = health }
    /** A day gone: returns what has mended. */
    fun mend(days: Int = 1): List<Wound> {
        val done = wounds.keys.filter { (wounds[it] ?: 0) <= days }
        for (w in wounds.keys.toList()) if (w in done) wounds.remove(w) else wounds[w] = wounds[w]!! - days
        return done
    }
    fun canRaise(s: Stat) = points > 0 && stats[s.ordinal] < Growth.MAX_STAT
    /** Level, experience, unspent points and the raw stats in [Stat] order, for [Save]; and back in, as far as [v] goes. */
    internal fun save(): List<Int> = listOf(level, xp, points) + stats.toList()
    internal fun load(v: List<Int>) { if (v.size < 3) return; level = v[0].coerceIn(1, Growth.MAX_LEVEL); xp = v[1].coerceAtLeast(0); points = v[2].coerceAtLeast(0)
        for (i in stats.indices) v.getOrNull(3 + i)?.let { stats[i] = it.coerceIn(1, Growth.MAX_STAT) } }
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
    val maxHealth get() = MAX_HEALTH + STAMINA_HEALTH * (stat(Stat.STAMINA) - 5) + perk(Perk.UNBREAKABLE, 30f).toInt()
    /** Added to every blow. */
    val damageBonus get() = Math.floorDiv(stat(Stat.STRENGTH) - 5, 5) + perk(Perk.HEAVY_HANDS, 2f).toInt()
    /** Taken off every blow received. */
    val armour get() = (stat(Stat.STAMINA) - 5).coerceAtLeast(0) / 15 + perk(Perk.THICK_SKIN, 1f).toInt()
    /** Added to the turn-order speed. */
    val speedBonus get() = Math.floorDiv(stat(Stat.AGILITY) - 5, 5)
    /** The chance a blow aimed at the player misses. */
    val dodge get() = (0.12f + 0.003f * (stat(Stat.AGILITY) - 5)).coerceAtLeast(0.05f) + perk(Perk.EVASIVE, 0.10f)
    val critChance get() = (0.10f + 0.004f * (stat(Stat.INTELLECT) - 5)).coerceAtLeast(0.02f) + perk(Perk.STEADY, 0.10f)
    /** How much a healing item restores, and how much experience a fight pays, against the plain amounts. */
    val healing get() = 1f + 0.01f * (stat(Stat.INTELLECT) - 5) + perk(Perk.MEDIC, 0.30f)
    /** How many of the bag's slots this one can fill: twelve, and three more for every two points of strength, up to twenty-four. */
    val carry get() = (12 + 3 * (stat(Stat.STRENGTH) / 2) + perk(Perk.PACK_MULE, 3f).toInt()).coerceIn(12, 24)
    val learning get() = 1f + 0.005f * (stat(Stat.INTELLECT) - 5) + perk(Perk.QUICK_STUDY, 0.15f)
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
        health * 3 >= maxHealth * 2 -> Condition.FINE
        health * 3 >= maxHealth -> Condition.CAUTION
        else -> Condition.DANGER
    }
    companion object { const val MAX_HEALTH = 100; const val STAMINA_HEALTH = 4 }
}

/** A fixed number of slots; the equipped item stays in its slot and is only marked. */
class Inventory(val capacity: Int = 24) {
    val slots = arrayOfNulls<ItemType>(capacity)
    /** Slot index of the equipped item, or -1. */
    var equippedSlot = -1
        private set
    val equipped get() = slots.getOrNull(equippedSlot)

    /** Shots left in each slot's ammunition. */
    val charges = IntArray(capacity)
    /** Shots in the bag for [gun]. */
    fun rounds(gun: Items.Gun) = slots.indices.sumOf { if (slots[it]?.id in gun.ammo) charges[it] else 0 }
    /** Spends one shot for [gun]; false when there is none. A box that is empty is thrown away. */
    fun spend(gun: Items.Gun): Boolean {
        val i = slots.indices.firstOrNull { slots[it]?.id in gun.ammo && charges[it] > 0 } ?: return false
        if (--charges[i] <= 0) remove(i)
        return true
    }
    /** The level of the workshop at the base, for what can be put together. */
    var bench: () -> Int = { 0 }
    /** Called when something was made at the bench (a workshop recipe, not an everyday mix). */
    var worked: () -> Unit = {}
    /** How many slots may be filled just now (whoever carries the bag may not manage all of it). */
    var limit: () -> Int = { capacity }
    val count get() = slots.count { it != null }

    fun add(item: ItemType): Boolean {
        val i = slots.indexOfFirst { it == null }
        if (i < 0 || count >= limit()) return false
        slots[i] = item; charges[i] = Items.shots(item); return true
    }

    fun remove(slot: Int) {
        slots[slot] = null; charges[slot] = 0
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
        val made = Items.combine(slots[a] ?: return null, slots[b] ?: return null) ?: Camp.make(slots[a]!!, slots[b]!!, bench())?.also { worked() } ?: return null
        remove(a); remove(b); slots[a] = made; charges[a] = Items.shots(made)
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
/** A game. It starts with one person, Leon; with [full] all six are there from the first day. */
class Game(private var full: Boolean = false) {
    val house = House()
    /** The houses on the map: generated from a seed, kept until [newGame]. */
    var neighborhood: Neighborhood = Neighborhood.empty()
        set(v) { field = v; v.bands.onDeed = { deed(it) }; v.bands.onDeal = { b, d -> factions.deal(b, d) } }
    /** The walk planned on the map, if any. */
    var trip: Trip? = null
        private set

    /** Plans a walk from the base to [house]; false if there is no way there. */
    fun planTrip(house: MapHouse): Boolean { trip = neighborhood.tripTo(house); return trip != null }
    fun cancelTrip() { trip = null }
    /** The walk ended at the house's door. */
    fun finishTrip() { trip = null }
    /** Knocked out on the road: dragged back to the base, hurt, with the trip called off. */
    fun collapse() { val at = trip?.house; trip = null; if (permadeath) { aftermath(); lose(player, at) } else player.health = COLLAPSE_HEALTH }
    /** After a fight that went badly (under a third of health left), the one in front may carry something away from it. */
    fun scarred(rnd: kotlin.random.Random): Wound? {
        val p = player
        if (p.health * 3 >= p.maxHealth || rnd.nextFloat() >= SCAR - 0.08f * (left ?: outlook).luck) return null
        val w = Wound.values().filter { it !in p.wounds }.randomOrNull(rnd) ?: return null
        p.wound(w); notices.add("${p.growth.name} came out of that with ${w.label}: ${w.stat.label} is down until it mends."); return w
    }
    /** Getting out of a room with [threats] still on their feet. There is no safe way: quick feet make it likelier, more
     *  of them and a bad ankle less, and snow on the ground slows whatever comes after. Returns the health lost, 0 for a clean break; a bad one may leave a [Wound]. */
    fun escape(threats: Int, rnd: kotlin.random.Random): Int {
        if (threats <= 0) return 0
        val p = player
        val clean = (ESCAPE + 0.03f * (p.stat(Stat.AGILITY) - 5) - 0.08f * (threats - 1) + 0.08f * (left ?: outlook).luck + (if (outlook.cover != Cover.NONE) Seasons.SLOWED else 0f)).coerceIn(0.2f, 0.95f)
        if (rnd.nextFloat() < clean) return 0
        val hit = 10 + 5 * threats.coerceAtMost(4)
        p.health -= hit
        if (p.health > 0 && rnd.nextFloat() < SCAR) { val w = if (Wound.SPRAIN in p.wounds) Wound.TORN_ARM else Wound.SPRAIN
            if (w !in p.wounds) { p.wound(w); notices.add("${p.growth.name} got out with ${w.label}: ${w.stat.label} is down until it mends.") } }
        return hit
    }
    /** What the one who fell was carrying, and the house it lies in, until somebody goes back for it. */
    var dropped: Pair<Int, List<ItemType>>? = null
        private set
    /** Back in [house]: whatever was dropped there goes into the bag, as far as it fits. Returns what was picked up. */
    fun reclaim(house: MapHouse): List<ItemType> {
        val d = dropped?.takeIf { it.first == house.id } ?: return emptyList()
        val got = d.second.filter { inventory.add(it) }; val rest = d.second - got.toSet()
        dropped = if (rest.isEmpty()) null else d.first to rest
        return got
    }
    /** Starts over: every house on the map is generated afresh. */
    fun newGame(seed: Long = kotlin.random.Random.nextLong()) { neighborhood.reroll(seed); trip = null }
    val walk = Walkthrough(house)
    /** Everybody who can go out, each with a level, stats and health of their own. */
    val party: MutableList<Player> = (if (full) Growth.all else Growth.all.take(1)).map { Player(it.name.uppercase(), it) }.toMutableList()
    /** The ones not met yet: they join through what happens out there. */
    val strangers: MutableList<Growth> = (if (full) emptyList() else Growth.all.drop(1)).toMutableList()
    /** [who] of the [strangers] joins the party. */
    fun join(who: Growth): Player? { if (!strangers.remove(who)) return null; return Player(who.name.uppercase(), who).also { party.add(it) } }
    val camp = Camp()
    /** Food, batteries and morale: what the household lives on and how it is bearing up. */
    val supplies = Supplies(!full)
    /** The cameras: the base's own going dark, the ones put up elsewhere, and what is seen on them. */
    val cams = Cameras(this)
    /** Where things stand with the neighbourhood's organised groups, and the road of the trip under way. */
    val factions = Factions()
    val roads = Roads()
    /** How the one who leads has behaved, -100..100. */
    var morality = 0
        private set
    /** Something was done that the others will judge: those it sits well with think better of whoever leads, the rest
     *  worse, and all but the two who never change drift a little toward it. Giving things away while the base is
     *  hungry pleases nobody. */
    fun deed(d: Deed) {
        morality = (morality + d.weight).coerceIn(-100, 100)
        val said = neighborhood.bands.dealings
        for (p in party) {
            if (p === player) continue
            var by = Math.round(d.weight * p.align / 100f * Morals.FELT)
            if (d.weight > 0 && camp.hungry) by -= 2
            val was = p.approval; p.approval = (p.approval + by).coerceIn(0, 100)
            if (p.growth.id !in Morals.fixed) p.align = (p.align + Math.round(d.weight * Morals.DRIFT)).coerceIn(-100, 100)
            // those who saw it say what they think; the rest only hear of it. Somebody on the way out says so by steps
            Reactions.said(p, d, by, left == null || p === companion, said.deeds.size)?.let { notices.add(it) }
            notices.addAll(Reactions.crossed(p, was, p.approval))
        }
        said.note(d, camp.day); factions.deed(d)
    }
    init { neighborhood.bands.onDeed = { deed(it) }; neighborhood.bands.onDeal = { b, d -> factions.deal(b, d) } }
    /** After a fight with the dead that drew blood: seldom, and far more seldom with a weapon in the hand, teeth got through. */
    fun bite(hurt: Boolean, rnd: kotlin.random.Random): Limb? {
        val p = player
        if (!hurt || p.bitten != null) return null
        if (rnd.nextFloat() >= (if (inventory.equipped?.kind == ItemKind.WEAPON) Morals.BITE_ARMED else Morals.BITE_BARE)) return null
        val limb = Limb.values().filter { it !in p.lost }.randomOrNull(rnd) ?: return null
        p.bitten = limb to Morals.BITE_DAYS
        notices.add("${p.growth.name} is bitten, on the ${limb.label}. It comes off within ${Morals.BITE_DAYS} days or the fever takes them.")
        return limb
    }
    /** Whoever is bitten, first of all. */
    val bitten get() = party.firstOrNull { it.bitten != null }
    /** Takes the limb off to save the rest: a section of the day and something from the stash to dress it with. */
    fun amputate(): Player? {
        val p = bitten ?: return null
        if (!canAct) return null
        val i = stash.indices.filter { stash[it].kind == ItemKind.HEAL }.minByOrNull { stash[it].heal } ?: return null
        stash.removeAt(i)
        val limb = p.bitten!!.first; p.bitten = null; p.lost.add(limb); p.health = (p.health - Morals.CUT).coerceAtLeast(1)
        for (o in party) o.approval = (o.approval - Morals.SHOCK).coerceAtLeast(0)
        notices.add("${p.growth.name}'s ${limb.label} is gone, and the stump is bound. " + limb.costs.entries.joinToString(", ") { "${it.key.label} -${it.value}" } + ", for good.")
        spend(); return p
    }
    /** The day from which each stranger who was met and left where they were can be met again. */
    private val waits = HashMap<String, Int>()
    /** Whoever of the [strangers] turns up [where] today, if anybody does. */
    /** The first day [r] can be met, or met again. */
    internal fun due(r: Recruit) = maxOf(r.from, waits[r.who] ?: 0)
    fun recruit(where: Where, rnd: kotlin.random.Random): Recruit? = strangers.mapNotNull { Recruits.of(it.id) }
        .firstOrNull { it.where == where && camp.day >= maxOf(it.from, waits[it.who] ?: 0) && rnd.nextFloat() < it.chance }
    /** Whether [offer] can be made: what it needs is in the bag or, at the base's door, in the stash. */
    fun affords(r: Recruit, offer: Offer): Boolean = offer.needs == null || inventory.slots.any { it?.kind == offer.needs } ||
        (r.where == Where.DOOR && stash.any { it.kind == offer.needs })
    /** The answer given to [r]: pays for it, takes the knock, and brings them in or loses them. Null when it cannot be paid. */
    fun answer(r: Recruit, offer: Offer): Player? {
        offer.needs?.let { kind ->
            val at = inventory.slots.indexOfFirst { it?.kind == kind }
            if (at >= 0) inventory.slots[at] = null else stash.remove(stash.first { it.kind == kind })
        }
        if (offer.hurt > 0) player.health = (player.health - offer.hurt).coerceAtLeast(1)
        if (offer.leak > 0f) neighborhood.bands.noise(offer.leak)
        val who = strangers.firstOrNull { it.id == r.who } ?: return null
        if (offer.gone) { strangers.remove(who); deed(Deed.ABANDON) } else if (offer.joins) deed(Deed.HELP)
        waits[r.who] = camp.day + Recruits.WAIT
        return if (offer.joins) join(who) else null
    }
    /** Anybody who falls is gone for good. */
    var permadeath = true
    /** Things that happened and have not been told yet. */
    val notices = ArrayList<String>()
    /** What has been done so far, and the marks earned for it. */
    val record = Record()
    /** Announces any mark newly earned. */
    fun feats() {
        record.days = camp.day
        for (f in Feat.values()) if (f !in record.feats && f.test(record)) { record.feats += f; notices += "Feat: ${f.label} (${f.what})." }
    }
    /** How much likelier or not a raid is for the barricades and the guards. */
    val raidEase: Float get() { val b = neighborhood.bands
        return Math.pow(0.8, camp.barricades.toDouble()).toFloat() * Math.pow(0.7, (b.residents + b.captives).count { camp.job(it) == Job.GUARD }.toDouble()).toFloat() * Holdings.deterrence(stash) }
    val revoltHeat get() = if (camp.hungry) 2f else 1f

    /**
     * A night's sleep ends the day: everybody rests (half as well when it was put off until midnight), the household
     * eats from the stash, scavengers bring things in, and now and then something happens. Returns what there is to tell.
     */
    fun newDay(rnd: kotlin.random.Random = kotlin.random.Random.Default): List<String> {
        aftermath()
        val late = camp.hour == Hour.MIDNIGHT; val meal = camp.cooked
        val out = ArrayList<String>(); camp.day++; camp.hour = Hour.MORNING; camp.cooked = false
        for (p in party) if (p.flush > 0) { p.flush = 0; p.health = p.health.coerceAtMost(p.maxHealth) }
        if (late) out.add("It was a short night. Nobody is properly rested.")
        neighborhood.dawn(camp.day); neighborhood.bands.dusk(rnd)
        // what the cameras caught in the night, told as it happened
        val night = outlook; log.clear()
        if (!night.fog) {
            if (night.raiders) log.add("Three people carrying guns walk up the street, putting down what they meet.")
            log.add(when (night.dead) { Dead.QUIET -> "Nothing crosses the front of the house all night."; Dead.FEW -> "A few of the dead drift past the front of the house."
                Dead.MANY -> "The dead go by the front of the house in numbers, most of the night."; Dead.SWARM -> "The street in front of the house is full of the dead until first light." })
        } else log.add("Fog sits on the street all night. The cameras show nothing.")
        if (night.rain.ordinal >= Rain.RAIN.ordinal) log.add("Rain falls until first light.")
        if (night.snow != Snow.NONE) log.add(if (night.snow == Snow.HEAVY) "Snow comes down thick until first light." else "A little snow falls in the night.")
        if (camp.lights) neighborhood.bands.noise(LIT)
        // a night that wants a fire: lit, the smoke stands over the house; unlit, nobody mends and nobody is pleased
        val unheated = night.chill && !camp.fire
        if (night.chill && camp.fire) { neighborhood.bands.noise(Seasons.SMOKE); log.add("Smoke stands over the chimney all night.") }
        if (unheated) { for (p in party) if (p !== player) p.approval = (p.approval - Seasons.UNHEATED).coerceAtLeast(0)
            out.add(if (party.size > 1) "No fire was lit. The house was bitterly cold, nobody mended, and the others hold it against you." else "No fire was lit. The house was bitterly cold, and nothing mended.") }
        // blood left on the snow is there for anybody to find, every night it shows
        neighborhood.bands.alarm += Seasons.BLOOD_NIGHT * trails.count { it.kind == Marks.BLOOD }
        // what lies melts a little on a night without snowfall or hard cold
        camp.depth = Seasons.melt(camp.depth, season, night.cold, snowed || night.snow != Snow.NONE); snowed = false
        if (extremes && herd == 0 && sky.nextFloat() < Outlook.HERD) { herd = Outlook.HERD_SECTIONS; log.add("The dead come down the street in a body that takes the whole road, and keep coming.") }
        // the day's weather by the season: rain and fog in the mild parts, cold snaps in the cold ones, and in the snow stretch nothing falls as rain
        val s = season; val rolled = Outlook.weather(sky, night.rain); val cold = extremes && sky.nextFloat() < s.cold
        val wet = if (s.wet && !cold) rolled else Rain.CLEAR
        turn(wet, extremes && wet == Rain.CLEAR && sky.nextFloat() < s.fog, cold)
        log.addAll(0, unseen); unseen.clear(); log.addAll(cams.overnight())
        neighborhood.shelter = outlook.home
        // a bite runs its course, and those who have had enough go in the night with what they can carry
        for (p in party.toList()) {
            p.bitten?.let { (limb, days) -> if (days <= 1) { p.bitten = null; lose(p); out.add("The fever from the bite took ${p.growth.name} in the night.") } else p.bitten = limb to days - 1 }
            if (p in party && p !== player && p.approval <= supplies.leaves) {
                party.remove(p); val took = stash.take(2); stash.removeAll(took.toSet())
                out.add("${p.growth.name} is gone, and did not say goodbye." + if (took.isNotEmpty()) " So is " + took.joinToString(" and ") { "the ${it.name}" } + "." else "")
            }
        }
        if (!unheated) for (p in party) for (w in p.mend()) out.add("${p.growth.name}: ${w.label} has mended.")
        val b = neighborhood.bands; val people = b.residents + b.captives
        val heal = ((REST + 10 * camp.level(Upgrade.INFIRMARY) + 5 * people.count { camp.job(it) == Job.MEDIC }) / (if (late) 2 else 1) / (if (unheated) 2 else 1)).coerceAtLeast(Supplies.REST_FLOOR) + (if (meal) MEAL else 0) + Holdings.mending(stash)
        for (p in party) p.health += heal
        // what the base runs on charges the flashlight overnight
        supplies.charge += Holdings.charge(stash)
        val mouths = party.size + people.sumOf { it.members.size }
        val eaters = if (night.cold) mouths * 3 / 2 else mouths
        // under rationing everybody eats a portion of food; otherwise one thing to eat, food before medicine, feeds six
        if (supplies.rationed) out.addAll(supplies.supper(this, eaters, meal)) else {
        val need = ((eaters + Camp.FED - 1) / Camp.FED - if (meal) 1 else 0).coerceAtLeast(0); var short = 0
        repeat(need) {
            val i = Supplies.edible(stash, false)
            if (i == null) short++ else stash.removeAt(i)
        }
        camp.hungry = short > 0
        if (short > 0) { for (p in party) p.health = (p.health - 10 * short).coerceAtLeast(1); out.add("There was not enough to eat. Everybody is weaker for it.") }
        }
        out.addAll(supplies.night(this, unheated, meal))
        val found = people.filter { camp.job(it) == Job.SCAVENGER && rnd.nextFloat() < Camp.FORAGE * supplies.output * Holdings.work(stash) }.map { Survivors.made(rnd).also { item -> stash.add(item) } }
        if (found.isNotEmpty()) out.add("The scavengers brought in: " + found.joinToString(", ") { it.name } + ".")
        if (rnd.nextFloat() < Camp.EVENT) out.add(when (rnd.nextInt(6)) {
            0 -> { val item = Survivors.made(rnd); stash.add(item); "Somebody passing left a ${item.name} at the door." }
            1 -> { for (p in party) p.health = (p.health + 5).coerceAtMost(p.maxHealth); "A still night. Everybody slept through it." }
            2 -> { val p = party[rnd.nextInt(party.size)]; p.health = (p.health - 15).coerceAtLeast(1); "${p.name} has come down with a fever." }
            3 -> { for (p in party) p.health = (p.health - 5).coerceAtLeast(1); "A horde went by in the night. Nobody slept." }
            4 -> { val item = ItemCatalog.get("hand_gun_bullets")!!; stash.add(item); "A box of handgun bullets turned up behind a loose board." }
            else -> { for (p in party) p.health += 10; "A quiet day. Everybody is the better for it." }
        })
        // those with a reason to turn give a sign or act on it, and the households out there go about their business
        out.addAll(Betrayal.night(this)); out.addAll(Households.day(this, rnd)); out.addAll(factions.night(this))
        return out
    }

    /**
     * Somebody fell. Without [permadeath] the leader is dragged home hurt. With it they are gone: whoever was along
     * leads, or the next of the party; one of the people living at the base by choice steps up in their place; and
     * with nobody left at all it starts over. What happened is put in [notices].
     */
    private fun lose(p: Player, at: MapHouse? = null) {
        party.remove(p); supplies.grief()
        notices.add("${p.name} is dead.")
        // what the leader carried stays where they fell
        if (player === p && at != null) { val had = inventory.slots.filterNotNull(); for (i in inventory.slots.indices) inventory.remove(i)
            if (had.isNotEmpty()) { dropped = at.id to had; notices.add("What ${p.name} was carrying is still in house ${at.number}.") } }
        val b = neighborhood.bands; val band = b.residents.firstOrNull { it.adults.isNotEmpty() }
        if (band != null) {
            val who = band.adults[0]; band.members.remove(who); if (band.members.none { it.adult }) b.residents.remove(band)
            val fresh = Player(band.surname.uppercase(), p.growth); party.add(fresh)
            notices.add("${fresh.name}, one of the people at the base, takes up the bag.")
        }
        if (companion === p) companion = null
        if (player === p) {
            val next = companion?.takeIf { it.health > 0 } ?: party.firstOrNull()
            if (next == null) { notices.add("Nobody is left. It starts again."); restart() }
            else { player = next; if (companion === next) companion = null }
        }
    }
    private fun restart() {
        runs++
        party.clear(); party.addAll((if (full) Growth.all else Growth.all.take(1)).map { Player(it.name.uppercase(), it) }); player = party[0]; companion = null
        strangers.clear(); if (!full) strangers.addAll(Growth.all.drop(1)); dropped = null
        camp.reset(); supplies.reset(); cams.reset(); record.reset(); factions.reset(); roads.reset(); stash.clear(); trails.clear(); snowed = false; for (i in inventory.slots.indices) inventory.remove(i)
        inventory.add(Items.knife); inventory.add(Items.herb); inventory.add(Items.houseKey)
        if (!full) { stash.add(Supplies.tin); stash.add(Supplies.dried) }
        newGame()
    }
    /** After any fight: under [permadeath], a companion who went down in it is dead. */
    fun aftermath() { val c = companion; if (permadeath && c != null && c.health <= 0) lose(c) }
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
    val carry: Int get() = minOf(inventory.capacity, player.carry + if (companion != null) 3 else 0)
    /** The ones who stayed at the base get some of their health back; called on every return. */
    fun rest() { for (p in party) if (p !== player && p !== companion) p.health += REST }
    /** A fight for whoever is out: the leader, and the companion while they are on their feet. While snow lies the
     *  dead in it are slower (the fight is with copies of them). [where] is given for a fight out of doors: won over
     *  snow, it leaves blood there. */
    fun fight(enemies: List<Enemy>, spoils: List<ItemType>? = null, where: Spot? = null): Battle {
        aftermath(); val drag = outlook.cover.drag
        return make(if (drag < 1f) enemies.map { e -> if (e.human) e else Enemy(e.modelId, e.name, e.maxHp, e.atk, (e.speed * drag).toInt().coerceAtLeast(1), e.defense, e.human, e.lookSeed, e.verb, e.xp).also { it.hp = e.hp } } else enemies, spoils, where)
    }
    private fun make(enemies: List<Enemy>, spoils: List<ItemType>?, where: Spot?): Battle = Battle(player, inventory, enemies, spoils = spoils, ally = companion?.takeIf { it.health > 0 })
        .also { it.onWin = { dead, perfect -> supplies.cheer(); record.kills += dead; record.perfect += perfect; feats(); if (where != null) bloodied(where) } }
    /** A fight was won out of doors at [where]: over snow it leaves a red patch until that melts or is snowed over,
     *  and the neighbourhood takes more alarm at it than at a fight nobody can see the marks of. False on bare ground. */
    fun bloodied(where: Spot): Boolean {
        if (outlook.cover == Cover.NONE) return false
        trails.removeAll { it.kind == Marks.BLOOD && it.spot == where }; trails.add(Trail(Marks.BLOOD, where))
        neighborhood.bands.alarm += Seasons.BLOOD
        notices.add("The snow where it happened is red. Until it melts or is snowed over, anybody who comes by will know there was a fight.")
        return true
    }
    val inventory = Inventory().apply {
        add(Items.knife); add(Items.flashlight); add(Items.herb); add(Items.antiseptic); add(Items.painkillers); add(Items.houseKey)
        limit = { carry }; bench = { if (canAct) camp.level(Upgrade.WORKSHOP) else 0 }; worked = { spend() }
    }
    /** What is kept at the base: anything not packed for a trip. */
    val stash = ArrayList<ItemType>().apply { add(Items.herb); add(Items.herb); add(Items.painkillers); add(Items.antiseptic); if (!full) { add(Supplies.tin); add(Supplies.dried); add(Supplies.batteries) } }
    /** Packs the stash's item at [index] into the bag; false when the bag is full. */
    fun pack(index: Int): Boolean { val item = stash.getOrNull(index) ?: return false; if (!inventory.add(item)) return false; stash.removeAt(index); return true }
    /** Leaves what is in the bag's [slot] at the base. */
    fun unpack(slot: Int) { val item = inventory.slots.getOrNull(slot) ?: return; inventory.remove(slot); stash.add(item) }
    val files = listOf(
        GameFile("Camera System", "Six cameras cover the property: front door, side yard, porch, driveway, front yard and backyard.\n\nThe monitor is in the office. Tap the left or right edge of the screen to switch feeds. A red lamp means something is moving on that feed."),
        GameFile("House Rules", "The living room connects to almost everything. The bedroom is the only way to the master bath and the closet.\n\nKeep the doors shut. Check the cameras before going anywhere near a window."),
        GameFile("Supplies", "A green herb alone treats a wound. Combined with antiseptic, it does far more.\n\nWhat is not packed for a trip stays in the stash at the base."),
    )

    /** Whether anything but sleep can still be done today. */
    val canAct get() = camp.hour != Hour.MIDNIGHT
    /** Uses up a section of the day; false at midnight, when there is none left. */
    fun spend(): Boolean { if (!canAct) return false; camp.hour = Hour.values()[camp.hour.ordinal + 1]; turn(outlook.rain, outlook.fog, outlook.cold); return true }
    /** Whether fog, cold snaps, seasons and snow come at all (not in the full-party game the tests use, where it stays mild). */
    var extremes = !full
    /** The part of the year it is. */
    val season get() = if (extremes) Season.of(camp.day) else Season.MILD
    /** Snow fell at some time today, so nothing melts tonight. */
    private var snowed = false
    /** Marks in the snow, at the base and on the road: the cameras report the ones at the base, and they are kept
     *  with kind, age and place so that they can be drawn. */
    val trails = ArrayList<Trail>()
    /** The household's own tracks lead to the door for anybody to follow. */
    val tracked get() = trails.any { it.kind == Marks.OWN }
    /** What the cameras make of the marks about the house. */
    fun tracks(): List<String> = trails.filter { it.spot != Spot.ROAD }.map { it.read() }
    /** Leaves marks of [kind] at [spot], in place of any of the same kind there already; nothing on bare ground. */
    private fun mark(kind: Marks, spot: Spot, up: Boolean = true, noted: Boolean = true): Trail? {
        if (outlook.cover == Cover.NONE) return null
        trails.removeAll { it.kind == kind && it.spot == spot }
        return Trail(kind, spot, up, noted).also { trails.add(it) }
    }
    /** The prints of whoever is out front now. */
    private var prints: Trail? = null
    /** A section's chance of a scout coming to look the house over, and of having been followed home from a trip made under [o]. */
    val scoutChance get() = (SCOUT + SCOUT_KNOWN * neighborhood.bands.exposure / 100f) * outlook.seen * if (tracked) Seasons.TRACKED else 1f
    fun tailChance(o: Outlook) = (TAIL + TAIL_KNOWN * neighborhood.bands.exposure / 100f) * o.seen * (if (o.raiders) 2f else 1f) * if (tracked) Seasons.TRACKED else 1f
    /** Sections a herd still has to pass. */
    private var herd = 0
    /** Braces the fence before it goes: a part and a section, and the dead on it are pushed off. */
    fun brace(): Boolean {
        if (!canAct || camp.pile == 0) return false
        val i = stash.indexOfFirst { it.kind == ItemKind.PART }; if (i < 0) return false
        stash.removeAt(i); val ok = toil(Din.HAMMER); camp.pile = 0; return ok
    }
    /** The ones on the fence have been put down by hand. */
    fun cleared() { camp.pile = 0 }
    /** After dark with the lights out, work goes wrong about one time in three: the section is spent all the same. */
    fun fumbled(rnd: kotlin.random.Random): Boolean = !camp.lights && camp.hour == Hour.NIGHT && rnd.nextFloat() < DARK
    /** Sections of the day the dead stay drawn by a noise, and how many are left of that. */
    private var drawn = 0
    /** Shots, or a fight loud enough to carry: more of the dead on the street for a day. */
    fun loud() { drawn = Hour.values().size }
    /** Somebody outside with an interest in the house: sent ahead of a raid, or come along behind after a trip. */
    enum class Lurk(val seen: String, val missed: String) {
        SCOUT("A man is standing at the end of the drive, looking at the house.", "A man stands at the end of the drive for a long while, looking at the house, and walks off the way he came."),
        WOUNDED("Somebody has gone down on the pavement out front and is not getting up.", "Somebody lies on the pavement out front for an hour, and is gone by the time anybody looks again."),
        REFUGEES("A family is coming up the street with everything they own on their backs.", "A family with bags goes by the front of the house without stopping."),
        TAIL("Somebody has come up the street behind you and stopped where the door can be seen.", "Somebody follows you back as far as the corner, watches which door you use, and goes.")
    }
    /** Whoever is out there this section, if anybody; the cameras show them, and they can be gone out to. */
    var lurker: Lurk? = null
        private set
    /** What the cameras caught overnight, for the morning. */
    val log = ArrayList<String>()
    private val unseen = ArrayList<String>()
    /** Somebody is set to the monitors, so nothing outside is missed: a household living at the base, or one of the party. */
    val watched: Boolean get() { val b = neighborhood.bands; return (b.residents + b.captives).any { camp.job(it) == Job.WATCH } || cams.manned }
    /** Whether the cameras can make out the street: not at night until the optics are built. */
    val vague get() = camp.hour.ordinal >= Hour.NIGHT.ordinal && camp.level(Upgrade.OPTICS) == 0
    /** A section has turned: whoever was out there has gone with what they came for, the street is rolled again, and
     *  somebody new may have come to look. */
    private fun turn(rain: Rain, fog: Boolean, cold: Boolean) {
        val b = neighborhood.bands
        cams.before(sky)
        lurker?.let { l ->
            if (l == Lurk.SCOUT) b.cased = 2 else if (l == Lurk.TAIL) b.noise(TAILED)
            if (watched || sky.nextFloat() < Holdings.notice(stash)) { unseen.add(l.missed); prints?.noted = true }
        }
        lurker = null; prints = null
        // what fell in the section gone has settled, and has gone over every mark that was out there
        val fell = outlook.snow; if (fell != Snow.NONE) snowed = true
        camp.depth = Seasons.settle(camp.depth, fell); val cover = Cover.of(camp.depth)
        Seasons.weather(trails, fell, cover)
        // first light: prints still in the snow that nobody here made, and nobody saw made, go in the morning's log
        if (camp.hour == Hour.MORNING) for (t in trails) if (t.kind == Marks.STRANGER && !t.noted) { t.noted = true
            unseen.add(if (t.spot == Spot.DOOR) "Footprints in the snow come up the drive to the door and go away again. Nobody here made them, and the cameras missed whoever did."
                else "Footprints in the snow along the front of the house. Nobody here made them, and the cameras missed whoever did.") }
        val snow = if (extremes) Seasons.fall(sky, season, rain, fell) else Snow.NONE
        outlook = Outlook.section(sky, rain, camp.hour, fog, cold, drawn > 0, herd > 0, snow, cover, season); if (drawn > 0) drawn--; if (herd > 0) herd--
        // over snow the dead leave drag-marks the way they went, and armed people a line of bootprints
        if (cover != Cover.NONE) {
            if (outlook.herd || outlook.dead.ordinal >= Dead.MANY.ordinal) mark(Marks.DEAD, Spot.STREET, sky.nextBoolean())
            if (outlook.raiders) mark(Marks.STRANGER, Spot.STREET, noted = !fog)
        }
        // the dead lean on the fence when there are enough of them, and drift off it when the street is quiet
        camp.pile = (camp.pile + when { outlook.herd -> 2; outlook.dead.ordinal >= Dead.MANY.ordinal -> 1; outlook.dead == Dead.QUIET -> -1; else -> 0 }).coerceIn(0, Camp.PILE)
        if (camp.pile >= Camp.PILE && !camp.breached) { camp.breached = true; camp.pile = 0; notices.add("The fence has gone over under the weight of them. The yard is open.") }
        else if (camp.pile == Camp.PILE - 1) notices.add("The dead are stacked against the side fence. It will not hold much longer.")
        cams.section(sky)
        if (!canAct || outlook.herd) return
        if (sky.nextFloat() < scoutChance) spot(Lurk.SCOUT)
        else if (extremes && sky.nextFloat() < PASSERS * outlook.road) spot(if (sky.nextFloat() < 0.4f) Lurk.WOUNDED else Lurk.REFUGEES)
    }
    private fun spot(l: Lurk) {
        lurker = l; if (watched) notices.add("From the monitors: " + l.seen)
        // over snow they leave prints, whether or not anybody sees them come: a scout comes right up to the door
        prints = mark(Marks.STRANGER, if (l == Lurk.SCOUT) Spot.DOOR else Spot.STREET, noted = watched)
        cams.bait(l, sky)
    }
    /** Talked to from the step: a steady voice sends them off for good more often than not. False when it did not take. */
    fun warn(rnd: kotlin.random.Random): Boolean {
        if (lurker == null) return false
        val ok = rnd.nextFloat() < (0.45f + 0.04f * (player.stat(Stat.SPIRIT) - 5)).coerceIn(0.2f, 0.9f)
        if (ok) { lurker = null; prints?.noted = true }
        return ok
    }
    /** Whoever was out there is dead or driven off. */
    fun dealt() { lurker = null; prints?.noted = true }
    private val sky = Dice(kotlin.random.Random.nextLong())
    /** What it is like outside this section of the day; the cameras show it. */
    var outlook = Outlook.calm
    /** What it was like when the trip now under way set out. */
    private var left: Outlook? = null
    /** Out of the door: under the eyes of armed people passing, that is remembered tonight. Over snow it leaves
     *  tracks from the door to the street. A trip [to] a house a placed camera covers goes out into that street as the camera has it. */
    fun depart(to: MapHouse? = null) { left = to?.let { cams.over(it) } ?: outlook; if (outlook.raiders && sky.nextFloat() < outlook.seen) neighborhood.bands.watched = true; mark(Marks.OWN, Spot.DOOR) }
    /** Out on a trip with snow on the ground or coming down: coming home there is a choice about the tracks. */
    val snowHome get() = left != null && (outlook.cover != Cover.NONE || outlook.snow != Snow.NONE)
    /** Whether there is a section of the day to spare for the long way round. */
    val canHide get() = snowHome && camp.hour.ordinal + (left?.sections ?: 1) < Hour.MIDNIGHT.ordinal
    /**
     * Back from a trip: it took a section of the day, or two in rain, heavy snowfall or deep snow. Over snow, walking
     * straight in leaves a fresh trail to the door; with [hide] the long way is taken and the tracks brushed out, which
     * takes one section more (when there is one left) and leaves none. Somebody may have come along behind, likelier
     * with tracks to follow.
     */
    fun arrive(hide: Boolean = false) {
        val o = left; left = null; repeat(o?.sections ?: 1) { spend() }
        if (hide && canAct && outlook.cover != Cover.NONE) { trails.removeAll { it.kind == Marks.OWN }; spend() } else mark(Marks.OWN, Spot.DOOR)
        if (o != null && canAct && sky.nextFloat() < tailChance(o)) spot(Lurk.TAIL)
    }

    /** Builds the next level of [u], which takes parts and a section of the day. */
    fun build(u: Upgrade): Boolean = canAct && camp.build(u, stash) && toil(Din.HAMMER)
    /** A section of work at the base: what it sounds and looks like from the street is counted first. */
    private fun toil(d: Din): Boolean { supplies.din(this, d); return spend() }
    /** A hot meal out of one thing to eat from the stash (food; without rationing, medicine will do): a section of the day. */
    fun cook(): Boolean {
        if (!canAct || camp.cooked) return false
        val i = Supplies.edible(stash, supplies.rationed) ?: return false
        stash.removeAt(i); camp.cooked = true; return toil(Din.COOK)
    }
    /** Mends forced barricades with one part: a section of the day. */
    fun repair(): Boolean {
        if (!canAct || !camp.breached) return false
        val i = stash.indexOfFirst { it.kind == ItemKind.PART }; if (i < 0) return false
        stash.removeAt(i); camp.breached = false; return toil(Din.HAMMER)
    }
    /** Somebody got through the barricades. */
    fun breach() { if (camp.level(Upgrade.BARRICADES) > 0) camp.breached = true }
    /** Sees to everybody's wounds with one healing thing from the stash; the infirmary makes more of it. A section. */
    fun treat(): Boolean {
        if (!canAct || party.all { it.health >= it.maxHealth && it.wounds.isEmpty() }) return false
        val i = stash.indices.filter { stash[it].kind == ItemKind.HEAL }.maxByOrNull { stash[it].heal } ?: return false
        val heal = stash.removeAt(i).heal / 2 + TREAT + 10 * camp.level(Upgrade.INFIRMARY)
        for (p in party) { p.mend(TREAT_DAYS); p.health += heal }
        return toil(Din.QUIET)
    }
    /** An hour lying down: a little health back for everybody and a day off every wound, with nothing from the stash, and a section gone. */
    fun nap(): Boolean { if (!canAct) return false; for (p in party) { p.health += NAP; p.mend(Supplies.NAP_MEND) }; return spend() }

    /** How many times it has started over with nobody left: when this moves, the run that was is finished. */
    var runs = 0
        private set
    /** The night is over and what the morning brings to the door is not settled yet. Whoever shows the game sets and
     *  clears it; a run loaded with it set is taken up at that point, so that a morning cannot be dodged by leaving. */
    var waking = false
    /** The private parts of the run for [Save], as plain values: who leads and who is along by their place in the party, the prints out front by their place in [trails]. */
    internal fun save(): Map<String, Any?> = linkedMapOf("full" to full, "waking" to waking, "morality" to morality, "lead" to party.indexOf(player), "second" to (companion?.let { party.indexOf(it) } ?: -1),
        "waits" to waits.toSortedMap(), "snowed" to snowed, "prints" to (prints?.let { trails.indexOf(it) } ?: -1), "herd" to herd, "drawn" to drawn, "lurker" to lurker?.name,
        "unseen" to unseen.toList(), "sky" to sky.state.toString(), "dropped" to dropped?.let { d -> listOf<Any?>(d.first) + d.second.map { it.id } })
    /** Puts back what [save] gave, once the party and the trails are in place. Whatever [m] lacks stays as it is. */
    internal fun load(m: Map<*, *>) {
        full = m.bool("full", full); waking = m.bool("waking"); morality = m.int("morality", morality).coerceIn(-100, 100)
        player = party.getOrNull(m.int("lead", 0)) ?: party[0]; companion = party.getOrNull(m.int("second", -1))?.takeIf { it !== player }
        (m["waits"] as? Map<*, *>)?.let { w -> waits.clear(); for ((k, v) in w) if (k is String && v is Number) waits[k] = v.toInt() }
        snowed = m.bool("snowed", snowed); prints = trails.getOrNull(m.int("prints", -1)); herd = m.int("herd", herd); drawn = m.int("drawn", drawn)
        lurker = m.str("lurker")?.let { n -> Lurk.values().firstOrNull { it.name == n } }
        (m["unseen"] as? List<*>)?.let { unseen.clear(); unseen.addAll(it.filterIsInstance<String>()) }
        sky.state = m.long("sky", sky.state)
        dropped = (m["dropped"] as? List<*>)?.let { d -> (d.firstOrNull() as? Number)?.let { h -> h.toInt() to d.drop(1).mapNotNull { Save.item(it as? String) } } }
    }

    companion object { const val COLLAPSE_HEALTH = 25; const val REST = 20; const val MEAL = 10; const val NAP = 10; const val TREAT = 15; const val TREAT_DAYS = 3; const val SCAR = 0.35f; const val ESCAPE = 0.6f
        const val SCOUT = 0.03f; const val SCOUT_KNOWN = 0.15f; const val TAIL = 0.08f; const val TAIL_KNOWN = 0.2f; const val TAILED = 8f; const val PASSERS = 0.07f; const val LIT = 1.5f; const val DARK = 0.33f }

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
