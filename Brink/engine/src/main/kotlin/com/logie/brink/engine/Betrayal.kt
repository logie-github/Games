package com.logie.brink.engine

import kotlin.random.Random

/**
 * Who turns on the base, and why. Nobody does it at random. Somebody of the party turns only when they think very
 * little of how they are led ([TURNS] or under) and are out for themselves ([SELFISH] or under), and never one of the
 * six who are there under their own name: Jill, Ben, Claire, Brad and Vera may walk out, but they do not sell the
 * house. A household living at the base turns only when it came with a predator's intent and there is something worth
 * taking (a planted household), or is an opportunist's and the base has gone hungry. Each gives [SIGNS] warning signs
 * on the nights before, which show on the People screen and in talk at the base; warned off or turned out in time,
 * it does not happen.
 */
object Betrayal {
    const val TURNS = 20
    const val SELFISH = -15
    const val SIGNS = 2
    /** Things in the stash that make it worth a planted household's while, and what the street must think the base holds otherwise. */
    const val WORTH = 8
    const val RICH = 20
    /** What somebody who sells the house adds to what is known of it. */
    const val SOLD = 15f
    /** Nights somebody warned off keeps their head down. */
    const val WARNED_OFF = 4

    /** One of the six by name: they never betray. */
    fun loyal(p: Player) = Company.named(p)

    /** Whether [p] has reason to turn. */
    fun reason(game: Game, p: Player) = p !== game.player && !loyal(p) && p.approval <= TURNS && p.align <= SELFISH
    /** Whether the household [b], living at the base by choice, has reason to turn. */
    fun reason(game: Game, b: Band): Boolean { val bands = game.neighborhood.bands
        return b in bands.residents && when (b.intent) {
            Intent.PREDATOR -> game.stash.size >= WORTH || bands.wealth >= RICH || b.disposition < 40
            Intent.OPPORTUNIST -> game.camp.hungry && b.disposition < 60
            else -> false
        } }

    fun signs(game: Game, p: Player) = game.neighborhood.bands.dealings.signs[Dealings.key(p)] ?: 0
    fun signs(game: Game, b: Band) = game.neighborhood.bands.dealings.signs[Dealings.key(b)] ?: 0

    /** What has been noticed about [p], for the People screen. */
    fun note(game: Game, p: Player): String? = when (signs(game, p)) {
        1 -> "Was counting the stash when nobody else was in the room."
        2 -> "Seen at the end of the drive at dusk, talking to somebody who walked off."
        else -> null
    }
    /** What has been noticed about the household [b]. */
    fun note(game: Game, b: Band): String? = when (signs(game, b)) {
        1 -> "Asked which nights the door is barred, and who has the key."
        2 -> "One of them was at the back fence after dark, and came in saying nothing."
        else -> null
    }

    /** The household [b] is put out of the base. With signs showing nobody thinks the worse of it; without, it is
     *  abandoning people, and they go knowing the house and resenting it. */
    fun expel(game: Game, b: Band) {
        val bands = game.neighborhood.bands; if (b !in bands.residents) return
        val suspected = signs(game, b) > 0
        bands.dealings.signs.remove(Dealings.key(b)); bands.evict(b); b.knows = 3
        if (suspected) b.mood = Mood.WARY else { game.deed(Deed.ABANDON); b.sour(-50); b.mood = if (b.intent == Intent.HONEST || b.intent == Intent.DESPERATE) Mood.WARY else Mood.HOSTILE }
    }

    /**
     * A night passes. Whoever has reason to turn gives the next sign, and after [SIGNS] of them acts: one of the
     * party goes with four things from the stash and tells somebody where the house is; a planted household goes
     * with three and leaves the way open for whoever sent it; an opportunist household goes with one. Without a
     * reason any signs are forgotten. Those of the six close to walking out are seen getting ready. Returns what
     * there is to tell in the morning (the signs themselves are not told: they are there to be noticed).
     */
    fun night(game: Game): List<String> {
        val bands = game.neighborhood.bands; val d = bands.dealings; val out = ArrayList<String>()
        fun step(key: Any, reason: Boolean): Boolean {
            if (!reason) { d.signs.remove(key); return false }
            val n = (d.signs[key] ?: 0) + 1; d.signs[key] = n
            return n > SIGNS
        }
        fun take(n: Int): String { val took = game.stash.take(n); repeat(took.size) { game.stash.removeAt(0) }
            return if (took.isEmpty()) "nothing, because there was nothing" else took.joinToString(", ") { "the ${it.name}" } }
        for (p in game.party.toList()) {
            if (p === game.player) continue
            if (step(Dealings.key(p), reason(game, p))) {
                d.signs.remove(Dealings.key(p)); game.party.remove(p); game.lead(game.player, game.companion)
                bands.noise(SOLD); bands.cased = maxOf(bands.cased, 2)
                out += "${p.name} went in the night with ${take(4)}. There are two sets of prints at the back door. Whoever they have been talking to knows the house now."
            } else if (loyal(p) && Reactions.stage(p.approval) == 3 && p.approval > Morals.LEAVES)
                out += "${p.growth.name} slept in their coat, with the bag for a pillow."
        }
        for (b in bands.residents.toList()) {
            if (!step(Dealings.key(b), reason(game, b))) continue
            d.signs.remove(Dealings.key(b)); bands.evict(b); b.knows = 3
            if (b.intent == Intent.PREDATOR) {
                b.mood = Mood.HOSTILE; b.sour(-100); bands.cased = maxOf(bands.cased, 2)
                out += "${b.title} went out through the back in the night with ${take(3)}, and left the door unbarred behind them. They were never here for the walls."
            } else { b.mood = Mood.WARY; out += "${b.title} has gone to wherever there is food, with ${take(1)} for the road." }
        }
        return out
    }
}

/**
 * What the households out there do from day to day, each by its [Intent] and by how things stand with the player.
 * Only households that have been met act, and each acts on its own days ([due]), so nothing here is a roll.
 *
 * - Anybody friendly who owes two favours and knows the way warns off whoever has looked the base over.
 * - Honest and friendly, knowing the way: sends word of something true about the area.
 * - Desperate, knowing the way: comes to the door asking ([Dealings.caller]); turned away twice and thinking little
 *   of the player, takes one thing to eat through the window instead.
 * - Opportunist, knowing the way, thinking under 40 of the player, with the base looking worth it: sells what it knows.
 * - Predator, knowing the way, with something worth taking: looks the base over one night (the watch sees it) and
 *   the next has it marked for a raid ([Bands.cased]).
 * - Opportunists and predators who were refused, know the way and think under 25 of the player turn on them.
 * - Anybody not friendly who thinks under 25 of the player shuts the door for two days while the street is alarmed
 *   or after two insults at the trade table.
 */
object Households {
    const val EVERY = 3
    /** What an opportunist's talk adds to what is known of the base. */
    const val TALK = 5f

    /** Whether [day] is one of [b]'s days to act. */
    fun due(b: Band, day: Int, every: Int = EVERY) = Math.floorMod(day + b.id, every) == 0

    fun day(game: Game, rnd: Random): List<String> {
        val n = game.neighborhood; val bands = n.bands; val day = game.camp.day; val out = ArrayList<String>()
        for (b in bands.abroad) {
            if (b.met == 0) continue
            val t = b.ties; val knows = b.knows > 0
            t.request?.let { r -> if (Requests.settle(r, n)) out += "Word has got to ${Talk.name(b)} that number ${r.house?.number} is quiet. They will not forget who did it."
                else Requests.lapse(r, bands, day) }
            if (t.refused > 0 && knows && b.mood != Mood.HOSTILE && b.disposition < 25 && (b.intent == Intent.OPPORTUNIST || b.intent == Intent.PREDATOR)) {
                bands.evict(b); b.mood = Mood.HOSTILE; Survivors.prepare(b, rnd); continue }
            if (b.mood == Mood.FRIENDLY && b.intent != Intent.PREDATOR && knows && t.owed >= 2 && bands.cased > 0) {
                bands.cased = 0; t.owed -= 2
                out += "${Talk.name(b).replaceFirstChar { it.uppercase() }} came by before light. Whoever looked the house over has been told it is watched, and by how many. That was owed, and it is paid."
                continue
            }
            when (b.intent) {
                Intent.HONEST -> if (b.mood == Mood.FRIENDLY && knows && due(b, day)) { val all = Talk.facts(n, b)
                    out += "Word from ${Talk.name(b)}: " + all[t.told++ % all.size].text }
                Intent.DESPERATE -> if (knows && t.request == null && bands.dealings.caller == null && due(b, day)) {
                    if (t.refused >= 2 && b.disposition < 25) {
                        game.stash.filter { it.kind == ItemKind.FOOD || it.kind == ItemKind.HEAL }.minByOrNull { it.heal }?.let { item -> game.stash.remove(item); b.loot.add(item); b.knows = 3
                            out += "A pane was lifted out of the kitchen window in the night and a ${item.name} is gone. Whoever it was knew where to look, and took nothing else." }
                    } else bands.dealings.caller = Request(if (b.adults.any { it.broken > 0 } && b.loot.any { Requests.food(it) }) Want.MEDICINE else Want.FOOD, b, null, day)
                }
                Intent.OPPORTUNIST -> if (knows && b.disposition < 40 && bands.wealth >= 15 && due(b, day)) bands.noise(TALK)
                Intent.PREDATOR -> if (knows && day >= t.rested && (game.stash.size >= Betrayal.WORTH || bands.wealth >= 10)) {
                    if (t.casing == 0) { t.casing = 1
                        if (game.watched) out += "From the monitors: ${if (b.members.size == 1) Talk.name(b) else "one of " + Talk.name(b)} walked the length of the fence twice in the night, slowly, and did not come to the door." }
                    else { t.casing = 0; t.rested = day + 4; bands.cased = maxOf(bands.cased, 2); b.knows = 3 }
                }
            }
            if (b.mood != Mood.FRIENDLY && b.disposition < 25 && t.shut <= day && (bands.alarm >= 50 || t.slights >= 2)) { t.shut = day + 2; if (t.slights >= 2) t.slights = 0 }
        }
        return out
    }
}
