package com.logie.brink.engine

/** The base's numbers: what is kept in the stash adds to them, and so does what is built (see [Holdings]). */
enum class BaseStat(val label: String, val short: String, val effect: String) {
    DEFENCE("Defence", "DEF", "Every 4 points from the stash: one more defender while you are out, raids 5% less likely (30% at most)"),
    FOOD("Food", "FOOD", "Portions in the stash: one a person a night"),
    MEDICINE("Medicine", "MED", "Every 3 points from the stash: a night's rest heals 2 more (10 at most)"),
    POWER("Power", "PWR", "Each point from the stash puts 2 ticks back in the flashlight overnight"),
    TOOLS("Tools", "TLS", "From the stash: a part off every build at 3, two at 6; scavengers 5% better a point (20% at most)"),
    COMFORT("Comfort", "CMF", "Each point from the stash: morale settles 1 higher (6 at most)"),
    WATCH("Watch", "WCH", "Each point from the stash: 10% likelier that somebody unwatched outside reaches the morning log (90% at most)"),
}

/**
 * What the base gets from what it holds. Every thing kept in the stash adds to one or more [BaseStat]s ([adds]): guns,
 * blades and ammunition to defence, food to food, dressings to medicine, batteries, fuel and generator parts to power,
 * tools to tools, books, clothes and a radio to comfort, binoculars, a radio and a map to the watch. What is built adds
 * too ([fitted]): barricades to defence, the infirmary to medicine, the workshop to tools, the optics and scanner to the
 * watch. The numbers shown are the two together ([of]); each rule below reads the stash's part, since what is built
 * already has rules of its own. Things in the bag are out with whoever carries it and count for nothing here.
 */
object Holdings {
    private val defence = mapOf(Gear.handgun.id to 2, Gear.shotgun.id to 3, Gear.rifle.id to 3, Gear.boards.id to 1)
    private val medicine = mapOf(Items.firstAid.id to 3, "first_aid_spray" to 2, Gear.bandages.id to 1, Items.antiseptic.id to 1, Items.painkillers.id to 1)
    private val power = mapOf(Supplies.batteries.id to 1, Gear.fuel.id to 2, Gear.generatorPart.id to 3, "lantern" to 1, Gear.matches.id to 1)
    private val tools = mapOf(Gear.toolKit.id to 3, "power_drill" to 2, "folding_multitool" to 1, "manhole_opener" to 1, Gear.crowbar.id to 1, Gear.axe.id to 1,
        Gear.ductTape.id to 1, Gear.rope.id to 1)
    private val comfort = mapOf(Gear.books.id to 1, Gear.radio.id to 1, Gear.clothes.id to 1, Gear.razor.id to 1)
    private val watch = mapOf(Gear.binoculars.id to 2, Gear.radio.id to 1, Gear.roadMap.id to 1, Cameras.ITEM.id to 1)

    /** What one [item] in the stash adds, stat by stat (nothing for most keys and curios). */
    fun adds(item: ItemType): Map<BaseStat, Int> {
        val out = LinkedHashMap<BaseStat, Int>()
        val d = defence[item.id] ?: when { Items.gun(item) != null -> 2; item.kind == ItemKind.WEAPON -> 1; item.kind == ItemKind.AMMO -> 1; else -> 0 }
        if (d > 0) out[BaseStat.DEFENCE] = d
        if (item.kind == ItemKind.FOOD) out[BaseStat.FOOD] = Supplies.PORTIONS
        medicine[item.id]?.let { out[BaseStat.MEDICINE] = it }
        power[item.id]?.let { out[BaseStat.POWER] = it }
        tools[item.id]?.let { out[BaseStat.TOOLS] = it }
        comfort[item.id]?.let { out[BaseStat.COMFORT] = it }
        watch[item.id]?.let { out[BaseStat.WATCH] = it }
        return out
    }
    /** "DEF+2 TLS+1": what [item] adds, short, for the stash screen; empty when it adds nothing. */
    fun tag(item: ItemType): String = adds(item).entries.joinToString(" ") { "${it.key.short}+${it.value}" }

    /** What [item] is and, when it adds anything, what it adds kept at the base: for CHECK on the status screen. */
    fun check(item: ItemType): String = item.description + adds(item).entries.joinToString(", ") { "${it.key.label} +${it.value}" }
        .let { if (it.isEmpty()) "" else " Kept at the base: $it." }

    /** The stash's part of every stat. */
    fun stock(stash: List<ItemType>): Map<BaseStat, Int> {
        val out = BaseStat.values().associateWith { 0 }.toMutableMap()
        for (item in stash) for ((s, v) in adds(item)) out[s] = out.getValue(s) + v
        return out
    }
    fun stock(stash: List<ItemType>, s: BaseStat): Int = stash.sumOf { adds(it)[s] ?: 0 }
    /** What is built adds: 2 a level of sound barricades, of the infirmary and of the workshop, 1 a level of the optics and scanner. */
    fun fitted(camp: Camp): Map<BaseStat, Int> = BaseStat.values().associateWith { s -> when (s) {
        BaseStat.DEFENCE -> 2 * camp.barricades; BaseStat.MEDICINE -> 2 * camp.level(Upgrade.INFIRMARY); BaseStat.TOOLS -> 2 * camp.level(Upgrade.WORKSHOP)
        BaseStat.WATCH -> camp.level(Upgrade.OPTICS) + camp.level(Upgrade.SCANNER); else -> 0 } }
    /** The base's numbers as shown: the stash and what is built, and the portions left of a food item already opened. */
    fun of(game: Game): Map<BaseStat, Int> { val a = stock(game.stash); val b = fitted(game.camp)
        return BaseStat.values().associateWith { a.getValue(it) + b.getValue(it) + if (it == BaseStat.FOOD) game.supplies.open else 0 } }

    // ---- the rules each stat changes, read from the stash

    /** Defenders the stash's arms are worth while the party is out ([Raids.defence]): one every [DEF_STEP] points, [GUARD_MAX] at most. */
    fun guard(stash: List<ItemType>): Float = (stock(stash, BaseStat.DEFENCE) / DEF_STEP).coerceAtMost(GUARD_MAX).toFloat()
    /** How much likelier a raid is for the arms kept ([Game.raidEase]): [DETER] less every [DEF_STEP] points, down to [DETER_FLOOR]. */
    fun deterrence(stash: List<ItemType>): Float = (1f - DETER * (stock(stash, BaseStat.DEFENCE) / DEF_STEP)).coerceAtLeast(DETER_FLOOR)
    /** Health a night's rest gives on top ([Game.newDay]): [MEND] every [MED_STEP] points, [MEND_MAX] at most. */
    fun mending(stash: List<ItemType>): Int = (MEND * (stock(stash, BaseStat.MEDICINE) / MED_STEP)).coerceAtMost(MEND_MAX)
    /** Ticks put back in the flashlight overnight ([Game.newDay]). */
    fun charge(stash: List<ItemType>): Int = CHARGE * stock(stash, BaseStat.POWER)
    /** Parts off the cost of a build ([Camp.cost]). */
    fun saving(stash: List<ItemType>): Int = stock(stash, BaseStat.TOOLS).let { when { it >= 6 -> 2; it >= 3 -> 1; else -> 0 } }
    /** Scavengers' luck against the usual ([Game.newDay]). */
    fun work(stash: List<ItemType>): Float = 1f + WORK * stock(stash, BaseStat.TOOLS).coerceAtMost(WORK_MAX)
    /** Points added to where morale settles ([Supplies.night]). */
    fun ease(stash: List<ItemType>): Int = stock(stash, BaseStat.COMFORT).coerceAtMost(EASE_MAX)
    /** The chance that somebody outside nobody was watching for still reaches the morning log ([Game] at each section). */
    fun notice(stash: List<ItemType>): Float = (NOTICE + NOTICE_STEP * stock(stash, BaseStat.WATCH)).coerceAtMost(NOTICE_MAX)

    const val DEF_STEP = 4
    const val GUARD_MAX = 3
    const val DETER = 0.05f
    const val DETER_FLOOR = 0.7f
    const val MED_STEP = 3
    const val MEND = 2
    const val MEND_MAX = 10
    const val CHARGE = 2
    const val WORK = 0.05f
    const val WORK_MAX = 4
    const val EASE_MAX = 6
    const val NOTICE = 0.5f
    const val NOTICE_STEP = 0.1f
    const val NOTICE_MAX = 0.9f
}
