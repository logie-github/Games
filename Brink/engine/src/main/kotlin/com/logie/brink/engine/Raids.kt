package com.logie.brink.engine

import kotlin.random.Random

/**
 * What a raid on the base is for, and how it can end. Raiders come for the stash: food and ammunition first, then
 * medicine, then the rest (never keys). There are four answers at the door:
 *
 * - **Fight** ([won], [lost]): driven off, they are finished and morale rises. Lost or run from, they take [LOST] of
 *   the stash, force the barricades, hurt one of those at home ([HURT] health), and may take people with them.
 * - **Hide** ([hide]): unfound ([hideChance]) they go through the front rooms for [SKIMMED] of the stash and force the
 *   barricades on the way. Found, it is as a lost fight with nobody ready: [LOST], somebody hurt ([FOUND] health),
 *   people taken.
 * - **Surrender** ([surrender]): the door is opened. They take [SURRENDER] of the stash; nobody is hurt, nothing is
 *   forced, and the base looks poorer afterwards. Captives go free with them.
 * - **Pay off** ([pay]): [price] things are handed out through the door (it takes at least [MIN_PRICE] of food,
 *   ammunition or medicine). They leave at once, and the base looks richer for having paid.
 *
 * A raid that comes while the party is out ([away]) is settled by the barricades and by who stayed home, and is told
 * on the return.
 */
object Raids {
    const val LOST = 0.6f
    const val SKIMMED = 0.25f
    const val SURRENDER = 0.5f
    const val PAID = 0.3f
    const val MIN_PRICE = 2
    const val HURT = 20
    const val FOUND = 25
    /** The chance a household living at the base is marched off when raiders get in, and that captives go with them. */
    const val TAKEN = 0.25f
    const val FREED = 0.5f
    /** While the party is out: a trip's chance of a raid against a night's, what an empty house loses (less
     *  [SHUT] for each level of barricades, never under [LEAST]), and what a defended one loses when it falls. */
    const val AWAY = 0.5f
    const val EMPTY = 0.6f
    const val SHUT = 0.12f
    const val LEAST = 0.2f
    const val OVERRUN = 0.4f
    const val GRAZED = 15

    /** How a raid ended: what there is to say, what went, who was hurt, which household was marched off, and whether
     *  the raiders were kept out. */
    class Result(val title: String, val lines: List<String>, val taken: List<ItemType> = emptyList(), val hurt: List<Player> = emptyList(),
                 val seized: Band? = null, val held: Boolean = false) {
        /** Hiding did not work: they found the party (for the scene that shows it; the rest is in the lines). */
        val found get() = title == FOUND_TITLE
    }
    /** The title of a raid in which those hiding were found. */
    const val FOUND_TITLE = "They found you"

    private fun rank(i: ItemType) = when (i.kind) { ItemKind.FOOD, ItemKind.AMMO -> 0; ItemKind.HEAL -> 1; ItemKind.WEAPON -> 2; else -> 3 }
    /** Takes [share] of what is in [stash] (rounded up; keys are left), food and ammunition before anything else. */
    fun seize(stash: MutableList<ItemType>, share: Float, rnd: Random): List<ItemType> {
        val wanted = stash.filter { it.kind != ItemKind.KEY }.shuffled(rnd).sortedBy { rank(it) }
        val took = wanted.take(Math.ceil((wanted.size * share).toDouble()).toInt().coerceIn(0, wanted.size))
        for (t in took) stash.remove(t)
        return took
    }
    private fun list(items: List<ItemType>) = items.groupingBy { it.name }.eachCount().entries.joinToString(", ") { if (it.value > 1) "${it.value} ${it.key}" else it.key }
    private fun gone(items: List<ItemType>) = if (items.isEmpty()) "There was nothing in the stash for them." else "Gone from the stash: ${list(items)}."

    /** What is at stake, for the choice at the door. */
    fun stakes(game: Game, band: Band): List<String> {
        val n = game.stash.count { it.kind != ItemKind.KEY }; val b = game.neighborhood.bands
        fun of(share: Float) = Math.ceil((n * share).toDouble()).toInt()
        return listOf(
            "${band.adults.size} of them, with ${band.armed}. They want what is in the stash: $n things, food and ammunition first.",
            "Fight: lose, and they take ${of(LOST)} things, force the barricades and hurt somebody. " +
                "Hide: ${Math.round(hideChance(game) * 100)}% they miss you and take ${of(SKIMMED)}; found, it goes as a lost fight. " +
                "Surrender: they take ${of(SURRENDER)} and nobody is hurt. " +
                (if (canPay(game)) "Pay them off: ${price(game)} things, and they will think the house is worth coming back to." else "There is not enough to pay them off with.") +
                if (b.residents.isNotEmpty() || b.captives.isNotEmpty()) " If they get in, the people living here may be taken." else "")
    }

    /** What getting in costs the people living at the base: a household marched off, captives gone with the raiders. */
    private fun carryOff(game: Game, rnd: Random, lines: MutableList<String>): Band? {
        val b = game.neighborhood.bands
        for (c in b.captives.toList()) if (rnd.nextFloat() < FREED) { b.escaped(c, rnd); lines += "${c.title}, held here, went out of the door with them." }
        val seized = b.residents.firstOrNull { rnd.nextFloat() < TAKEN } ?: return null
        b.residents.remove(seized); lines += "${seized.title} were marched off with them."
        return seized
    }
    private fun knock(p: Player, by: Int): Player { p.health = (p.health - by).coerceAtLeast(1); return p }

    /** The raiders were beaten at the door. */
    fun won(game: Game, band: Band): Result {
        game.neighborhood.bands.beaten(band); game.supplies.cheer(Supplies.DEFENDED); game.factions.beat(band)
        return Result("Driven off", listOf("They will not be back."), held = true)
    }

    /** The fight at the door was lost or run from: they are in. */
    fun lost(game: Game, band: Band, rnd: Random): Result = sacked(game, band, rnd, "They got in", HURT, game.party.filter { it !== game.player }.ifEmpty { game.party })

    private fun sacked(game: Game, band: Band, rnd: Random, title: String, hurt: Int, victims: List<Player>): Result {
        val lines = ArrayList<String>()
        val took = seize(game.stash, LOST, rnd); band.loot.addAll(took); lines += gone(took)
        val forcedNow = game.camp.level(Upgrade.BARRICADES) > 0 && !game.camp.breached; game.breach()
        if (forcedNow) lines += "The barricades are forced and count a level lower until mended."
        val who = victims.filter { it.health > 0 }.randomOrNull(rnd)?.let { knock(it, hurt) }
        if (who != null) lines += "${who.growth.name} was beaten: $hurt health."
        val seized = carryOff(game, rnd, lines); game.supplies.blow(Supplies.RAIDED)
        return Result(title, lines, took, listOfNotNull(who), seized)
    }

    /** The chance of going unfound: [barricades] buy time and dark windows help; every other person in the house is one more to keep quiet. */
    fun hideChance(game: Game): Float { val b = game.neighborhood.bands
        val others = game.party.size - 1 + (b.residents + b.captives).sumOf { it.members.size }
        return (0.5f + 0.1f * game.camp.barricades + (if (game.camp.lights) 0f else 0.1f) - 0.05f * others).coerceIn(0.15f, 0.85f) }

    /** Nobody answers the door. */
    fun hide(game: Game, band: Band, rnd: Random): Result {
        if (rnd.nextFloat() >= hideChance(game)) return sacked(game, band, rnd, FOUND_TITLE, FOUND, game.party)
        val took = seize(game.stash, SKIMMED, rnd); band.loot.addAll(took); game.breach()
        return Result("They did not find you", listOf("They went through the front rooms and left by the way they forced.", gone(took)), took)
    }

    /** The door is opened to them. */
    fun surrender(game: Game, band: Band, rnd: Random): Result {
        val b = game.neighborhood.bands; val lines = ArrayList<String>()
        val took = seize(game.stash, SURRENDER, rnd); band.loot.addAll(took); lines += "They took their time over it, and nobody was touched."; lines += gone(took)
        for (c in b.captives.toList()) { b.escaped(c, rnd); lines += "${c.title}, held here, went out of the door with them." }
        b.wealth -= 10; game.supplies.blow(Supplies.RAIDED - 2); game.factions.tribute(band, surrender = true)
        return Result("Surrendered", lines, took)
    }

    private fun currency(game: Game) = game.stash.filter { it.kind == ItemKind.FOOD || it.kind == ItemKind.AMMO || it.kind == ItemKind.HEAL }
    /** How many things buy them off. */
    fun price(game: Game) = Math.ceil((currency(game).size * PAID).toDouble()).toInt().coerceAtLeast(MIN_PRICE)
    fun canPay(game: Game) = currency(game).size >= MIN_PRICE
    /** Food, ammunition and medicine handed out through the door; null when there is not enough to offer. */
    fun pay(game: Game, band: Band, rnd: Random): Result? {
        if (!canPay(game)) return null
        val took = currency(game).shuffled(rnd).sortedBy { rank(it) }.take(price(game))
        for (t in took) game.stash.remove(t)
        band.loot.addAll(took); game.neighborhood.bands.wealth += 10; game.supplies.blow(3); game.factions.tribute(band)
        return Result("Paid off", listOf("It goes out through the gap in the door, and they go with it.", gone(took), "They know now that this house pays."), took, held = true)
    }

    /** How hard the base is to take with the party out: each of the party at home 1, each adult of a household living
     *  there by choice a half, each household on guard 1 more, each level of barricades 1, and the arms kept in the
     *  stash 1 for every 4 points of defence they add, 3 at most ([Holdings.guard]). */
    fun defence(game: Game): Float { val b = game.neighborhood.bands
        return home(game).size + 0.5f * b.residents.sumOf { it.adults.size } + (b.residents + b.captives).count { game.camp.job(it) == Job.GUARD } + game.camp.barricades.toFloat() + Holdings.guard(game.stash) }
    /** How hard [band] comes: a point an adult, and half a point for each step of their best weapon. */
    fun force(band: Band) = band.adults.size + 0.5f * (band.adults.maxOfOrNull { it.arms.ordinal } ?: 0)
    /** Those of the party who stayed at the base and are on their feet. */
    fun home(game: Game) = game.party.filter { it !== game.player && it !== game.companion && it.health > 0 }

    /**
     * Called on the way home from a trip: raiders may have come while the party was out ([AWAY] of a night's chance).
     * With nobody at home they take [EMPTY] of the stash, less [SHUT] for each level of barricades, and force them.
     * With somebody there it is held at `0.5 + 0.15 * (defence - force)` (10% to 90%): held, nothing is lost and one
     * defender may be grazed ([GRAZED]); not held, [OVERRUN] of the stash goes, everybody of the party at home is hurt
     * ([HURT]), the barricades are forced and a household may be marched off. Null when nobody came.
     */
    fun away(game: Game, rnd: Random, ids: List<String>): Result? {
        val b = game.neighborhood.bands
        val band = game.factions.raid(game, rnd, game.raidEase * AWAY, ids) ?: return null
        return settle(game, band, rnd)
    }
    /** The raid by [band] on the base with the party out. */
    fun settle(game: Game, band: Band, rnd: Random): Result {
        val b = game.neighborhood.bands; val home = home(game); val lines = ArrayList<String>()
        fun force() { if (game.camp.level(Upgrade.BARRICADES) > 0 && !game.camp.breached) lines += "The barricades are forced and count a level lower until mended."; game.breach() }
        if (home.isEmpty() && b.residents.isEmpty()) {
            val took = seize(game.stash, (EMPTY - SHUT * game.camp.barricades).coerceAtLeast(LEAST), rnd); band.loot.addAll(took)
            lines += "The door has been forced while you were out. Nobody was here to stop them."; lines += gone(took); force()
            if (took.isNotEmpty()) game.supplies.blow(Supplies.RAIDED / 2)
            return Result("While you were out", lines, took)
        }
        val names = (home.map { it.growth.name } + b.residents.map { it.title }).joinToString(", ")
        if (rnd.nextFloat() < (0.5f + 0.15f * (defence(game) - force(band))).coerceIn(0.1f, 0.9f)) {
            lines += "People came for the house while you were out. $names kept them out."
            val who = home.randomOrNull(rnd)?.takeIf { rnd.nextBoolean() }?.let { knock(it, GRAZED) }
            if (who != null) lines += "${who.growth.name} was hurt doing it: $GRAZED health."
            game.supplies.cheer(Supplies.DEFENDED / 2)
            return Result("While you were out", lines, hurt = listOfNotNull(who), held = true)
        }
        lines += "People came for the house while you were out. $names could not keep them out."
        val took = seize(game.stash, OVERRUN, rnd); band.loot.addAll(took); lines += gone(took); force()
        val hurt = home.map { knock(it, HURT) }
        if (hurt.isNotEmpty()) lines += hurt.joinToString(", ") { it.growth.name } + (if (hurt.size == 1) " was" else " were") + " beaten: $HURT health each."
        val seized = carryOff(game, rnd, lines); game.supplies.blow(Supplies.RAIDED)
        return Result("While you were out", lines, took, hurt, seized)
    }
}
