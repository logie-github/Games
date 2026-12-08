package com.logie.brink.engine

import kotlin.random.Random

/** What a survivor fights with. */
enum class Arms(val label: String, val atk: Int, val verb: String) {
    FISTS("bare hands", 3, "punches"),
    BAT("a bat", 4, "clubs"),
    KNIFE("a knife", 5, "slashes"),
    PISTOL("a pistol", 7, "shoots"),
    SHOTGUN("a shotgun", 9, "blasts");

    fun up(by: Int) = values()[(ordinal + by).coerceAtMost(values().size - 1)]
}

/** How a group of survivors takes the player: unsure, well disposed, or out to get even. */
enum class Mood { WARY, FRIENDLY, HOSTILE }

/** One living person met in the houses: a baked figure from the npcs set in a look rolled from [lookSeed]. Children
 *  stay out of fights. */
class Survivor(val modelId: String, val adult: Boolean, var arms: Arms, val lookSeed: Int)

/** A family (or what is left of one) and what they carry. */
class Band(val id: Int, val members: List<Survivor>, val loot: MutableList<ItemType>) {
    var mood = Mood.WARY
    /** How many times they have come back better prepared. */
    var returns = 0
    /** The house and room they are at home in; null once they have left it. */
    var houseId: Int? = null
    var roomId: Int? = null
    val adults get() = members.filter { it.adult }

    /** The adults as opponents; each return makes them a little tougher. */
    fun enemies(): List<Enemy> = adults.map {
        Enemy(it.modelId, "survivor", Survivors.HP + 6 * returns, it.arms.atk, Survivors.SPEED, 0, human = true, lookSeed = it.lookSeed, verb = it.arms.verb,
            xp = 4 + 2 * it.arms.ordinal + 3 * returns)
    }
    /** Whether they come up to the player on sight: the ones with a score to settle or a friend to greet always, the
     *  unsure ones about half the time. */
    val approaches get() = mood != Mood.WARY || (members.firstOrNull()?.lookSeed ?: 0) and 1 == 0
    /** The one who does the talking. */
    val speaker get() = adults.firstOrNull() ?: members.first()
    val armed: String get() = adults.maxByOrNull { it.arms.ordinal }?.arms?.label ?: Arms.FISTS.label
}

/** What happened when a band was let go: what they handed over, and what would not fit in the bag. */
class Parting(val given: List<ItemType>, val left: List<ItemType>)

/**
 * The living are the reverse of the dead. Zombies gather where things went wrong; people hold out where they did not.
 * Every member of a house's household is its own roll, likelier the more of the house is untouched (50% in an
 * untouched house, 25% in a turned-over one, 10% in a bloodstained one, blended by the share of rooms in each state),
 * and what they hold grows with their number and with how untouched the house is.
 */
object Survivors {
    const val HP = 30
    const val SPEED = 7
    const val TIDY = 0.5f
    const val RANSACKED = 0.25f
    const val BLOODY = 0.10f
    /** Let go: the chance they come back armed, and the chance they turn friendly; the rest stay unsure. */
    const val GRUDGE = 0.25f
    const val FRIEND = 0.35f
    /** The chance of a parting gift when let go. */
    const val GIFT = 0.4f
    /** The chance a band on the move is in a house being entered. */
    const val APPEAR = 0.3f
    /** The chance, on each return to the base, that a hostile band tries the door, or a friendly one left something. */
    const val RAID = 0.25f
    const val VISIT = 0.25f
    /** The chance, on each later visit, that a house whose people are gone has been moved into by others. */
    const val SETTLE = 0.15f

    /** People from elsewhere who took over an emptied house: one or two adults, sometimes a child or two. */
    fun newcomers(rnd: Random, ids: List<String>): List<Survivor> =
        family(rnd, Household(1 + rnd.nextInt(2), rnd.nextInt(3)), 2f, 0f, 0f, ids).ifEmpty { family(rnd, Household(1, 0), 2f, 0f, 0f, ids) }

    private val bullets = ItemCatalog.get("hand_gun_bullets")!!
    private val shells = ItemCatalog.get("shotgun_shells")!!
    private val spray = ItemCatalog.get("first_aid_spray")!!
    private val home = listOf(Items.cannedFood to 6, Items.bandage to 3, Items.painkillers to 3, Items.batteries to 2, bullets to 2, Items.antiseptic to 2, spray to 1, shells to 1)
    private val better = listOf(spray to 3, Items.firstAid to 2, shells to 3, bullets to 3, Items.cannedFood to 3)

    private fun pick(rnd: Random, t: List<Pair<ItemType, Int>>): ItemType { var k = rnd.nextInt(t.sumOf { it.second }); return t.first { k -= it.second; k < 0 }.first }

    /** The chance each member of the household is still there, from the shares of the house's rooms in each state. */
    fun presence(tidy: Float, ransacked: Float, bloody: Float) = TIDY * tidy + RANSACKED * ransacked + BLOODY * bloody

    /** Who of [household] is still at home. Nobody when no adult is: children alone are not met. */
    fun family(rnd: Random, household: Household, tidy: Float, ransacked: Float, bloody: Float, ids: List<String>): List<Survivor> {
        val p = presence(tidy, ransacked, bloody)
        val adults = (0 until household.adults).count { rnd.nextFloat() < p }
        val kids = (0 until household.kids).count { rnd.nextFloat() < p }
        if (adults == 0 || ids.isEmpty()) return emptyList()
        val models = ids.shuffled(rnd)
        return (0 until adults + kids).map { i ->
            val v = rnd.nextFloat()
            val arms = when { i >= adults -> Arms.FISTS; v < 0.45f -> Arms.FISTS; v < 0.75f -> Arms.BAT; v < 0.95f -> Arms.KNIFE; else -> Arms.PISTOL }
            Survivor(models[i % models.size], i < adults, arms, rnd.nextInt())
        }
    }

    /** What [members] people hold: two things each in an untouched house, one in a turned-over one, less than half
     *  of one in a bloodstained one. */
    fun loot(rnd: Random, members: Int, tidy: Float, ransacked: Float, bloody: Float): List<ItemType> {
        val per = 2f * tidy + 1f * ransacked + 0.4f * bloody
        val n = (members * per + rnd.nextFloat()).toInt()
        return List(n) { pick(rnd, home) }
    }

    /** They come back prepared: every adult's weapon a step or two up, and two or three good things more in the bags. */
    fun prepare(b: Band, rnd: Random) {
        b.returns++
        for (m in b.adults) m.arms = m.arms.up(1 + rnd.nextInt(2))
        repeat(2 + rnd.nextInt(2)) { b.loot.add(pick(rnd, better)) }
    }
}

/** Every band of survivors in the neighbourhood: the families still at home, and the ones met and on the move. */
class Bands {
    /** By house id; null once the family has left or was never there. */
    internal val home = HashMap<Int, Band?>()
    val roaming = ArrayList<Band>()
    private var nextId = 1
    fun clear() { home.clear(); roaming.clear() }

    internal fun family(houseId: Int, roll: () -> Triple<List<Survivor>, List<ItemType>, Int>?): Band? {
        if (!home.containsKey(houseId)) home[houseId] = roll()?.let { (m, l, room) -> Band(nextId++, m, l.toMutableList()).also { it.houseId = houseId; it.roomId = room } }
        return home[houseId]
    }

    /** Forgets that [houseId]'s people are gone when [rnd] says others have moved in, so [family] rolls again. */
    internal fun resettle(houseId: Int, rnd: Random): Boolean {
        if (!home.containsKey(houseId) || home[houseId] != null || rnd.nextFloat() >= Survivors.SETTLE) return false
        home.remove(houseId); return true
    }

    private fun leave(b: Band) { b.houseId?.let { home[it] = null }; b.houseId = null; b.roomId = null }

    /** Beaten in a fight: they are not met again. */
    fun beaten(b: Band) { leave(b); roaming.remove(b) }

    /** A fight was started and not finished: they hold it against the player. */
    fun provoked(b: Band) { b.mood = Mood.HOSTILE }

    /**
     * Let go. They may hand something over on the way out (food first), and from then on they are on the move: some
     * come to think well of the player, some come back armed (see [Survivors.prepare]), the rest stay unsure.
     */
    fun release(b: Band, rnd: Random, bag: Inventory): Parting {
        leave(b)
        if (b !in roaming) roaming.add(b)
        val given = ArrayList<ItemType>(); val left = ArrayList<ItemType>()
        if (b.mood != Mood.HOSTILE && rnd.nextFloat() < Survivors.GIFT) repeat(1 + rnd.nextInt(2)) { hand(b, bag, given, left) }
        if (b.mood == Mood.WARY) {
            val v = rnd.nextFloat()
            if (v < Survivors.GRUDGE) { b.mood = Mood.HOSTILE; Survivors.prepare(b, rnd) }
            else if (v < Survivors.GRUDGE + Survivors.FRIEND) b.mood = Mood.FRIENDLY
        }
        return Parting(given, left)
    }

    private fun hand(b: Band, bag: Inventory, given: MutableList<ItemType>, left: MutableList<ItemType>) {
        val item = b.loot.firstOrNull { it === Items.cannedFood } ?: b.loot.firstOrNull() ?: return
        if (bag.add(item)) { b.loot.remove(item); given.add(item) } else left.add(item)
    }

    /** Kindness: the player gives them the least of the healing things in the bag. They are friendly from then on, and
     *  on the move. Null (and nothing changes) when there is nothing to give. */
    fun give(b: Band, bag: Inventory): ItemType? {
        val slot = bag.slots.indices.filter { bag.slots[it]?.kind == ItemKind.HEAL }.minByOrNull { bag.slots[it]!!.heal } ?: return null
        val item = bag.slots[slot]!!
        bag.remove(slot); b.loot.add(item); b.mood = Mood.FRIENDLY
        leave(b); if (b !in roaming) roaming.add(b)
        return item
    }

    /** A friendly band met again shares something. */
    fun greet(b: Band, bag: Inventory): Parting {
        val given = ArrayList<ItemType>(); val left = ArrayList<ItemType>()
        hand(b, bag, given, left)
        return Parting(given, left)
    }

    /** The hostile band that tries the base's door on this return, if any. */
    fun raid(rnd: Random): Band? = roaming.filter { it.mood == Mood.HOSTILE }.firstOrNull { rnd.nextFloat() < Survivors.RAID }

    /** They got in: up to two things from the bag go with them (never keys or what is in hand). */
    fun plunder(b: Band, bag: Inventory, rnd: Random): List<ItemType> {
        val slots = bag.slots.indices.filter { bag.slots[it] != null && bag.slots[it]!!.kind != ItemKind.KEY && it != bag.equippedSlot }.shuffled(rnd).take(2)
        return slots.map { s -> bag.slots[s]!!.also { b.loot.add(it); bag.remove(s) } }
    }

    /** What a friendly band left at the base on this return, if anything: in the bag when it fits ([Parting.given]). */
    fun visit(rnd: Random, bag: Inventory): Parting? {
        val b = roaming.filter { it.mood == Mood.FRIENDLY && it.loot.isNotEmpty() }.firstOrNull { rnd.nextFloat() < Survivors.VISIT } ?: return null
        return greet(b, bag)
    }
}
