package com.logie.brink.engine

import kotlin.random.Random

/** What a household keeps in mind about the player beyond how much it likes them. None of it is shown. */
class Ties {
    /** Insulting offers made at the trade table. */
    var slights = 0
    /** Favours they consider themselves to owe: paid back as a thing handed over, or as a warning sent to the base. */
    var owed = 0
    /** Times they asked for something and were turned away, or were promised it and never got it. */
    var refused = 0
    /** What they have asked for and not yet had an answer to, or been promised. */
    var request: Request? = null
    /** The day until which they will not talk at all. */
    var shut = 0
    /** How many things they have already said about the area, so the next answer is a new one. */
    var told = 0
    /** The day they were last frightened into straight answers, and the day they last handed over help. */
    var cowed = -1
    var helped = -1
    /** How far along they are in looking the base over (0 not at it), and the day they may start again. */
    var casing = 0
    var rested = 0
}

/** What is remembered across households and the party: the deeds of the last days, warning signs, the caller at the door. */
class Dealings {
    /** The last things done to people, newest last, each with its day. */
    val deeds = ArrayList<Pair<Deed, Int>>()
    /** Warning signs given so far, by who gave them ([key]: the person or household itself): two come before anybody turns. */
    val signs = HashMap<Any, Int>()
    /** Somebody at the base's door this morning asking for something, until answered. */
    var caller: Request? = null
    fun note(d: Deed, day: Int) { deeds.add(d to day); while (deeds.size > KEPT) deeds.removeAt(0) }
    fun clear() { deeds.clear(); signs.clear(); caller = null }
    companion object {
        const val KEPT = 12
        fun key(p: Player): Any = p
        fun key(b: Band): Any = b
    }
}

/** What somebody can ask of the player. */
enum class Want(val label: String) { FOOD("Food"), MEDICINE("Medicine"), ESCORT("An escort"), THREAT("A threat dealt with") }

/** Something [band] asks for on [day]: a thing to eat, medicine, to be walked to [house], or to have [house] made safe. */
class Request(val want: Want, val band: Band, val house: MapHouse?, val day: Int) {
    /** The player said yes and has not done it yet (an escort is done at once; a threat takes a trip). */
    var accepted = false
    /** What they say when they ask. */
    val line: String get() = when (want) {
        Want.FOOD -> if (band.kids.isNotEmpty()) "The children have not eaten since yesterday. Anything. Please." else if (band.members.size > 1) "We are out of food. Anything you can spare." else "I am out of food. Anything you can spare."
        Want.MEDICINE -> if (band.members.size > 1) "One of us is hurt and it is not closing. Have you anything for it?" else "This is not closing. Have you anything for it?"
        Want.ESCORT -> "We cannot stay here. Walk us as far as number ${house?.number}. Two streets, with somebody who can fight."
        Want.THREAT -> "Number ${house?.number}. The dead in there come to our fence every night. Clear it and we can sleep."
    }
    /** How it is put in a list of answers. */
    val ask: String get() = when (want) {
        Want.FOOD -> "something to eat"; Want.MEDICINE -> "medicine"
        Want.ESCORT -> "an escort to number ${house?.number}"; Want.THREAT -> "number ${house?.number} cleared of the dead"
    }
}

/**
 * People met can ask for something. What they ask follows from how they really are (no food in their bags, somebody
 * hurt, a bad house, the dead next door). Giving or helping is a deed the party judges, makes a friend of the
 * household and leaves it owing; refusing is a deed too, and is held against the player by those inclined to.
 */
object Requests {
    /** Days an accepted request may wait before it counts as a broken promise. */
    const val DAYS = 3
    const val THANKS = 40
    const val HELPED = 50
    const val TURNED_AWAY = -20
    const val BROKEN = -30
    /** The chance of a scrape while walking people through the streets, before the day's luck. */
    const val SCRAPE = 0.3f
    const val SCRAPE_HURT = 10

    fun food(item: ItemType) = item.kind == ItemKind.FOOD || item.kind == ItemKind.HEAL
    fun medicine(item: ItemType) = item === Items.painkillers || item === Items.antiseptic || (item.kind == ItemKind.HEAL && item.heal >= 100)
    private fun fits(want: Want, item: ItemType) = if (want == Want.MEDICINE) medicine(item) else food(item)

    /**
     * What [band] would ask of the player now, or null when they want nothing: predators and people with a grudge
     * do not ask, and nobody asks twice while one request stands. No food in their bags (or desperate) is food; a
     * member whose nerve was broken, or children and no medicine, is medicine; people on the road, or with children
     * in a house that is not untouched, want walking to the nearest untouched empty house; anybody else with a
     * bloodstained house among the [Talk.KNOWN] nearest wants it cleared.
     */
    fun of(band: Band, n: Neighborhood, day: Int): Request? {
        if (band.mood == Mood.HOSTILE || band.intent == Intent.PREDATOR || band.ties.request != null) return null
        val from = Talk.houseOf(band, n)
        return when {
            band.intent == Intent.DESPERATE || band.loot.none { food(it) } -> Request(Want.FOOD, band, null, day)
            band.adults.any { it.broken > 0 } || (band.kids.isNotEmpty() && band.loot.none { medicine(it) }) -> Request(Want.MEDICINE, band, null, day)
            band.houseId == null || (band.kids.isNotEmpty() && from != null && Talk.condition(n, from) != RoomState.TIDY) ->
                Talk.nearby(n, from).take(Talk.KNOWN).firstOrNull { Talk.condition(n, it) == RoomState.TIDY && n.bands.home[it.id] == null }?.let { Request(Want.ESCORT, band, it, day) }
            else -> Talk.nearby(n, from).take(Talk.KNOWN).firstOrNull { Talk.condition(n, it) == RoomState.BLOODY && !cleared(n, it) }?.let { Request(Want.THREAT, band, it, day) }
        }
    }

    /** Whether the bag or, at the base, the stash holds what [r] asks for. */
    fun affords(r: Request, bag: Inventory?, stash: List<ItemType>? = null) =
        r.want.ordinal >= Want.ESCORT.ordinal || bag?.slots?.any { it != null && fits(r.want, it) } == true || stash?.any { fits(r.want, it) } == true

    /** Hands over the least of what fits a request for food or medicine, from [bag] or else [stash]. Null (and
     *  nothing changes) when neither holds any. Counts as giving. */
    fun give(r: Request, bands: Bands, bag: Inventory?, stash: MutableList<ItemType>? = null): ItemType? {
        if (r.want.ordinal >= Want.ESCORT.ordinal) return null
        val slot = bag?.slots?.indices?.filter { i -> bag.slots[i]?.let { fits(r.want, it) } == true && i != bag.equippedSlot }?.minByOrNull { bag.slots[it]!!.heal }
        val item = if (slot != null) bag.slots[slot]!!.also { bag.remove(slot) }
            else stash?.filter { fits(r.want, it) }?.minByOrNull { it.heal }?.also { stash.remove(it) } ?: return null
        r.band.loot.add(item); bands.wealth += 3
        done(r, bands, Deed.GIVE, THANKS); return item
    }

    /** The player says yes to an escort or to dealing with a threat: it stands until done or [DAYS] have gone. */
    fun accept(r: Request) { r.accepted = true; r.band.ties.request = r }

    /**
     * Walks them to the house they named. They are at home there from then on. The streets may cost the one in front
     * a scrape ([SCRAPE], less on a quiet day and more on a bad one); returns the health lost.
     */
    fun escort(r: Request, game: Game, rnd: Random): Int {
        val to = r.house ?: return 0; val n = game.neighborhood
        n.bands.rehome(r.band, to.id, n.plan(to)?.rooms?.firstOrNull()?.id)
        val hurt = if (rnd.nextFloat() < (SCRAPE - 0.1f * game.outlook.luck).coerceIn(0.05f, 0.8f)) SCRAPE_HURT else 0
        if (hurt > 0) game.player.health = (game.player.health - hurt).coerceAtLeast(1)
        done(r, n.bands, Deed.HELP, HELPED); return hurt
    }

    /** Whether the dead in [house] have been dealt with: it has been gone into and nothing is left standing in the rooms seen. */
    fun cleared(n: Neighborhood, house: MapHouse) = n.looked(house) && n.zombiesLeft(house) == 0

    /** An accepted request to clear a house, once that is done: they are told, and it counts as help. True when it was. */
    fun settle(r: Request, n: Neighborhood): Boolean {
        if (r.want != Want.THREAT || !r.accepted || r.house == null || !cleared(n, r.house)) return false
        done(r, n.bands, Deed.HELP, HELPED); return true
    }

    private fun done(r: Request, bands: Bands, deed: Deed, by: Int) {
        val b = r.band
        bands.onDeed?.invoke(deed)
        b.sour(Math.round(by * bands.warmth())); b.mood = Mood.FRIENDLY; b.knows += 1; bands.reputation += 2
        b.ties.owed += if (deed == Deed.HELP) 3 else 2
        if (b.ties.request === r) b.ties.request = null
        if (bands.dealings.caller === r) bands.dealings.caller = null
    }

    /** Turned away. The party judges it, they think the worse of the player, and those inclined to will remember. */
    fun refuse(r: Request, bands: Bands) {
        val b = r.band
        bands.onDeed?.invoke(Deed.ABANDON)
        b.sour(Math.round(TURNED_AWAY * bands.grudge())); b.ties.refused++; bands.reputation -= 1
        if (b.ties.request === r) b.ties.request = null
        if (bands.dealings.caller === r) bands.dealings.caller = null
    }

    /** A promise left longer than [DAYS]: it is taken as a refusal that was lied about. True when it lapsed. */
    fun lapse(r: Request, bands: Bands, day: Int): Boolean {
        if (!r.accepted || day - r.day <= DAYS) return false
        val b = r.band
        b.sour(Math.round(BROKEN * bands.grudge())); b.ties.refused++; bands.reputation -= 2; b.ties.request = null
        if (b.mood == Mood.FRIENDLY) b.mood = Mood.WARY
        return true
    }
}
