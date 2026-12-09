package com.logie.brink.engine

/** How an offer at the trade table was taken. */
enum class Deal { ACCEPTED, GENEROUS, REFUSED, INSULTED, FULL, EMPTY }

/**
 * Barter with a household: things from the bag against things they carry. Every item has a plain [value]; what it is
 * worth to them ([worth]) is more when it is what they lack. They take an offer when what they get, over what they
 * give, reaches what they ask ([needed]), which falls with how they feel about the player and rises with every
 * insult. Far too little is an insult and is remembered; more than enough is remembered too.
 */
object Trade {
    /** Under this share of what they ask, an offer is an insult; over this multiple of it, a kindness. */
    const val INSULT = 0.5f
    const val KIND = 1.5f
    /** What a cash box is worth across the table: money still buys things from some. */
    const val CASH = 8

    /** What [item] is worth to anybody. Keys are not for trading. */
    fun value(item: ItemType): Int = when (item.kind) {
        ItemKind.HEAL -> 4 + item.heal / 10
        ItemKind.FOOD -> 6
        ItemKind.AMMO -> 5 + Items.shots(item) / 2
        ItemKind.WEAPON -> 10 + (Items.gun(item)?.power ?: item.power)
        ItemKind.TOOL -> 6
        ItemKind.PART -> 5
        ItemKind.MISC -> if (item.id == Gear.cashBox.id) CASH else 3
        ItemKind.KEY -> 0
    }

    /** What [item] is worth to [band]: half as much again for food and medicine when they are desperate or have
     *  none, and three tenths more for a weapon when none of them has one. */
    fun worth(item: ItemType, band: Band): Int {
        var v = value(item)
        if ((item.kind == ItemKind.HEAL || item.kind == ItemKind.FOOD) && (band.intent == Intent.DESPERATE || band.loot.none { it.kind == item.kind })) v = v * 3 / 2
        if (item.kind == ItemKind.WEAPON && band.adults.all { it.arms == Arms.FISTS }) v = v * 13 / 10
        return v
    }

    /** Whether the thing in [slot] of [bag] can be put on the table: not a key, and not what is in the hand. */
    fun offerable(bag: Inventory, slot: Int) = bag.slots.getOrNull(slot)?.let { it.kind != ItemKind.KEY } == true && slot != bag.equippedSlot

    /** Where the fairness meter stands for [give] against [take] by plain value, 0 (all their way) to 1 (all the
     *  player's way); 0.5 is even. It does not know what they will settle for. */
    fun meter(give: List<ItemType>, take: List<ItemType>): Float {
        val g = give.sumOf { value(it) }; val t = take.sumOf { value(it) }
        return if (g + t == 0) 0.5f else t / (g + t).toFloat()
    }

    /** What [band] gets for what it gives, as it sees it. */
    fun ratio(give: List<ItemType>, take: List<ItemType>, band: Band): Float {
        val g = give.sumOf { worth(it, band) }; val t = take.sumOf { value(it) }
        return if (t == 0) (if (g == 0) 1f else 9f) else g / t.toFloat()
    }

    /** The ratio [band] asks before it says yes: friends take a little under even, the unsure a little over, people
     *  with a grudge far over; a quarter off at the best they can think of the player; opportunists always want an
     *  edge, and every insult so far adds a tenth. */
    fun needed(band: Band, bands: Bands): Float =
        ((when (band.mood) { Mood.FRIENDLY -> 0.9f; Mood.WARY -> 1.05f; Mood.HOSTILE -> 1.4f }) - band.disposition / 400f +
            (if (band.intent == Intent.OPPORTUNIST) 0.15f else 0f) + 0.1f * band.ties.slights - (if (bands.reputation >= Dialogue.HEARD_GOOD) 0.05f else 0f)).coerceIn(0.7f, 1.8f)

    /**
     * Puts the things in the bag's [give] slots against the things at [take] in what [band] carries. Accepted, they
     * change hands, the household thinks a little better of the player and the neighbourhood hears of fair dealing;
     * a generous deal leaves them owing. Refused, nothing happens. An insult costs their good opinion and makes every
     * later deal dearer.
     */
    fun offer(band: Band, bands: Bands, bag: Inventory, give: List<Int>, take: List<Int>): Deal {
        val mine = give.distinct().filter { offerable(bag, it) }; val theirs = take.distinct().filter { it in band.loot.indices }
        if (mine.isEmpty() && theirs.isEmpty()) return Deal.EMPTY
        if (bag.count - mine.size + theirs.size > bag.limit()) return Deal.FULL
        val giving = mine.map { bag.slots[it]!! }; val taking = theirs.map { band.loot[it] }
        val r = ratio(giving, taking, band); val need = needed(band, bands)
        if (r < need * INSULT) { band.ties.slights++; band.sour(Math.round(-10 * bands.grudge())); return Deal.INSULTED }
        if (r < need) return Deal.REFUSED
        for (s in mine) bag.remove(s)
        for (i in theirs.sortedDescending()) band.loot.removeAt(i)
        for (item in taking) bag.add(item)
        band.loot.addAll(giving)
        bands.reputation += 1
        val kind = r >= need * KIND && giving.isNotEmpty()
        band.sour(Math.round((if (kind) 15 else 5) * bands.warmth()))
        if (kind) { band.ties.owed++; bands.wealth += 2 }
        bands.onDeal?.invoke(band, if (kind) Deal.GENEROUS else Deal.ACCEPTED)
        return if (kind) Deal.GENEROUS else Deal.ACCEPTED
    }

    /** What they say to it. */
    fun reply(deal: Deal, band: Band): String = when (deal) {
        Deal.ACCEPTED -> "Done."
        Deal.GENEROUS -> if (band.members.size > 1) "That is more than fair. We will remember it." else "That is more than fair. I will remember it."
        Deal.REFUSED -> "No. Not for that."
        Deal.INSULTED -> if (band.members.size > 1) "Is that what you think we are worth? We will remember that too." else "Is that what you think I am worth? I will remember that too."
        Deal.FULL -> "You cannot carry it."
        Deal.EMPTY -> "Put something on the table."
    }
}
