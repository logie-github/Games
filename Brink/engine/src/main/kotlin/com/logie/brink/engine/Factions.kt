package com.logie.brink.engine

import kotlin.math.abs
import kotlin.math.hypot
import kotlin.random.Random

/**
 * The organised groups of the neighbourhood. [start] is where each stands toward the player on the first day.
 *
 * - [TALLY]: the armed people who pass on the cameras, send the scouts and come for the stash. They count windows.
 * - [ROW]: the households that still keep their own doors, and talk to one another over the fences.
 * - [CARRIERS]: people who walk alone with a pack and trade what they find. They hold no ground.
 * - [WARDENS]: a hard-line armed group that clears streets of the dead and of anybody it calls a danger.
 */
enum class Faction(val label: String, val about: String, val start: Int) {
    TALLY("The Tally", "The gang that works the street with guns, sends scouts ahead and comes for the stash.", -25),
    ROW("The Row", "Households that keep their own doors and look out for one another.", 0),
    CARRIERS("The Carriers", "People who walk alone with a pack and trade what they find.", 5),
    WARDENS("The Wardens", "Armed, drilled, and sure they are the law. They clear streets, of the dead and of people.", 0);

    /** How [who] is named in the middle of a sentence. */
    val named get() = label.replaceFirstChar { it.lowercase() }
    /** The same, as the owner of something. */
    val owns get() = named + if (named.endsWith("s")) "'" else "'s"
}

/** Where a faction stands toward the player, from its number (-100..100). */
enum class Stance(val label: String, val from: Int) {
    HOSTILE("Hostile", -100), COLD("Cold", -49), NEUTRAL("Neutral", -14), FRIENDLY("Friendly", 25), ALLIED("Allied", 60);
    companion object { fun of(standing: Int) = values().last { standing >= it.from } }
}

/**
 * Where the player stands with each [Faction], and what follows from it.
 *
 * **What moves it.** Only what somebody lived to tell: a deed done to people who walked away ([deed]), a deal at the
 * trade table ([deal]), a fight with a faction's own ([fought]), a toll or tribute paid ([paid], [tribute]), and each
 * night the alarm the street has taken since the night before and the dead put down ([night]). A household killed to
 * the last member moves nothing here until the bodies are found and the alarm rises.
 *
 * **Relations.** A change with one faction spills over to the others by [REL]: what pleases the Row or the Wardens
 * angers the Tally and the other way about, the Row and the Carriers rise and fall together.
 *
 * **What it changes.** Who raids ([raid]: the Tally unless they are friendly, the Wardens once they are hostile), who
 * warns of a raid ([night]: the Row or the Carriers when friendly), who can be asked for help ([ask]), who trades on
 * the road and who gives safe passage over their ground (see [Roads]).
 *
 * State, all of it plain and kept here: [standing] (one number a faction, by ordinal), [sworn] (band id to the
 * faction it came for), [asked] (the day each faction last gave help), [warned], [guard], [seenAlarm], [seenKills].
 */
class Factions {
    /** -100..100 for each faction, by ordinal. */
    val standing = IntArray(Faction.values().size) { Faction.values()[it].start }
    /** Raiding parties and others sent by a faction, by band id. */
    val sworn = HashMap<Int, Faction>()
    /** The day each faction last gave help when asked, by ordinal. */
    val asked = IntArray(Faction.values().size) { NEVER }
    /** Word came that a raid is on its way: whoever comes next finds the house ready. */
    var warned = false
    /** Nights the Wardens' people still stand at the gate. */
    var guard = 0
    /** The street's alarm and the count of things put down as they stood last night. */
    var seenAlarm = 0
    var seenKills = 0

    fun reset() { for (f in Faction.values()) { standing[f.ordinal] = f.start; asked[f.ordinal] = NEVER }; sworn.clear(); warned = false; guard = 0; seenAlarm = 0; seenKills = 0 }

    fun of(f: Faction) = standing[f.ordinal]
    fun stance(f: Faction) = Stance.of(of(f))
    fun hostile(f: Faction) = stance(f) == Stance.HOSTILE
    fun friendly(f: Faction) = of(f) >= Stance.FRIENDLY.from
    private fun set(f: Faction, v: Int) { standing[f.ordinal] = v.coerceIn(-100, 100) }

    /** Moves the standing with [f] by [by], and with every other faction by its share of that ([REL]). */
    fun move(f: Faction, by: Int) {
        if (by == 0) return
        set(f, of(f) + by)
        for (g in Faction.values()) if (g != f) set(g, of(g) + Math.round(by * REL[f.ordinal][g.ordinal]))
    }

    /** Something was done to people who are alive to speak of it. A killing is not counted here: it is counted when
     *  the street takes alarm at it ([night]). */
    fun deed(d: Deed) = when (d) {
        Deed.GIVE, Deed.SHELTER -> move(Faction.ROW, 3)
        Deed.HELP -> move(Faction.ROW, 4)
        Deed.RELEASE -> move(Faction.ROW, 1)
        Deed.ROB -> move(Faction.ROW, -5)
        Deed.DEGRADE, Deed.CAPTURE -> move(Faction.ROW, -6)
        Deed.THREATEN, Deed.ABANDON -> move(Faction.ROW, -1)
        Deed.KILL, Deed.KILL_HOSTILE -> {}
    }

    /** A deal was struck with [band]: with one of a faction's own it counts with them, with a household it counts
     *  with the Row and is heard of by the Carriers. A generous one counts double. */
    fun deal(band: Band, deal: Deal) {
        val by = when (deal) { Deal.ACCEPTED -> 1; Deal.GENEROUS -> 2; else -> return }
        val f = sworn[band.id]
        if (f != null) move(f, 2 * by) else { set(Faction.ROW, of(Faction.ROW) + by); set(Faction.CARRIERS, of(Faction.CARRIERS) + by) }
    }

    /** A fight with [f]'s own was won, or one of theirs did not come back. */
    fun fought(f: Faction, by: Int = BEATEN) = move(f, -by)
    /** A fight with [band] was won: it counts when they came for a faction. */
    fun beat(band: Band) { sworn.remove(band.id)?.let { fought(it) } }
    /** A toll was paid on [f]'s ground. */
    fun paid(f: Faction) = move(f, TOLL)
    /** Raiders were bought off ([surrender]: or simply let in): the house is one that pays. */
    fun tribute(band: Band, surrender: Boolean = false) { sworn[band.id]?.let { move(it, if (surrender) YIELDED else TRIBUTE) } }

    /** Whose turn it is to come for the house: the Tally, unless the Wardens are hostile (then turn about by the
     *  day, or the Wardens alone while the Tally are not). */
    fun raider(day: Int) = if (hostile(Faction.WARDENS) && (!hostile(Faction.TALLY) || day % 2 == 0)) Faction.WARDENS else Faction.TALLY

    /**
     * The raid on the base this night, if any, in place of [Bands.raid]. A household with a grudge of its own comes
     * as before. Strangers come for a faction ([raider]): the Tally do not come while they are friendly (nor do they
     * follow whoever they saw go out), the Wardens come a weapon step better armed, and nobody gets past the
     * Wardens' people while they stand [guard]. A raid that was [warned] of finds the house ready: each of them is
     * weaker in the fight (8 health and 1 damage, as people whose nerve was broken).
     */
    fun raid(game: Game, rnd: Random, ease: Float, ids: List<String>): Band? {
        val bands = game.neighborhood.bands; val known = bands.roaming.toList()
        if (friendly(Faction.TALLY)) bands.watched = false
        val b = bands.raid(rnd, ease, ids) ?: return null
        // a household with a grudge of its own comes whatever anybody else has decided; a party that came before comes for whoever sent it
        val back = known.any { it === b }
        val who = sworn[b.id] ?: if (back) return b else raider(game.camp.day)
        if (guard > 0) { bands.roaming.remove(b); game.notices += "The Wardens' two at the gate turned somebody back in the night. They did not say who."; return null }
        if (who == Faction.TALLY && friendly(who)) { bands.roaming.remove(b); game.notices += "The Tally's people came as far as the corner in the night, and went on. The house is one they leave be, for now."; return null }
        sworn[b.id] = who
        if (who == Faction.WARDENS && !back) for (m in b.adults) m.arms = m.arms.up(1)
        if (warned) { warned = false; for (m in b.adults) m.broken++; game.notices += "They were expected. The door is barred and everybody is up: they will find it harder than they thought." }
        return b
    }

    /**
     * A night passes. The alarm the street has taken since last night is held against the player by the Wardens (a
     * point for every [ALARM] of it); every [KILLS] things put down since then is a point with them. The guard at
     * the gate stands one night less. When somebody has looked the base over and the Row or the Carriers are
     * friendly, word of it comes. Returns what there is to tell.
     */
    fun night(game: Game): List<String> {
        val bands = game.neighborhood.bands; val out = ArrayList<String>()
        val rise = bands.alarm - seenAlarm; seenAlarm = bands.alarm
        if (rise >= ALARM) move(Faction.WARDENS, -(rise / ALARM))
        val put = game.record.kills - seenKills
        if (put >= KILLS) { seenKills = game.record.kills; move(Faction.WARDENS, (put / KILLS).coerceAtMost(2)) } else if (put < 0) seenKills = game.record.kills
        if (guard > 0 && --guard == 0) out += "The Wardens' people at the gate have gone back to their own."
        sworn.keys.retainAll(bands.roaming.map { it.id }.toSet())
        if (bands.cased > 0 && !warned) (listOf(Faction.ROW, Faction.CARRIERS).firstOrNull { friendly(it) })?.let { f ->
            warned = true
            out += if (f == Faction.ROW) "A note under the door, in a hand from the Row: ${raider(game.camp.day).named} have this house on their list. Tonight or tomorrow. Be ready."
                else "A carrier stopped at the fence before light: ${raider(game.camp.day).named} are asking about this house. Tonight or tomorrow. Be ready."
        }
        return out
    }

    /** Whether [f] will hear a request for help on [day]: friendly, and not asked in the last [EVERY] days. */
    fun canAsk(f: Faction, day: Int) = friendly(f) && day - asked[f.ordinal] >= EVERY
    /** What [f] would do if asked. */
    fun offer(f: Faction) = when (f) {
        Faction.TALLY -> "Call off whoever is looking the house over"
        Faction.ROW -> "Food for the stash"
        Faction.CARRIERS -> "Something good, and what they know"
        Faction.WARDENS -> "Two of theirs at the gate for $GUARD nights"
    }
    /**
     * Asks [f] for help. It costs [FAVOUR] of their good opinion. The Tally call off whoever looked the base over;
     * the Row send two things to eat; a Carrier leaves one good thing and says something true about the streets; the
     * Wardens stand [GUARD] nights at the gate, and no strangers raid while they do. Null when they will not hear it.
     */
    fun ask(game: Game, f: Faction, rnd: Random): String? {
        if (!canAsk(f, game.camp.day)) return null
        asked[f.ordinal] = game.camp.day; set(f, of(f) - FAVOUR)
        val bands = game.neighborhood.bands
        return when (f) {
            Faction.TALLY -> { bands.cased = 0; bands.watched = false; warned = false; "Word goes up the street. Whoever was counting your windows has been told to count somebody else's." }
            Faction.ROW -> { game.stash.add(Supplies.tin); game.stash.add(Supplies.dried); "A box is left on the step before dark: ${Supplies.tin.name} and ${Supplies.dried.name}. No note." }
            Faction.CARRIERS -> { val item = Survivors.prize(rnd); game.stash.add(item)
                "A carrier comes to the fence with a ${item.name} and does not name a price. “" + Talk.facts(game.neighborhood, null).first().text + "”" }
            Faction.WARDENS -> { guard = GUARD; "Two of them take the gate at dusk, and will for $GUARD nights. They do not come in, and they do not talk." }
        }
    }

    /** How things stand with [f], for the journal: the word, the number, and what follows from it. */
    fun line(f: Faction, day: Int): String {
        val s = stance(f)
        val does = when (f) {
            Faction.TALLY -> when { s >= Stance.FRIENDLY -> "They leave the house be."; s == Stance.HOSTILE -> "They mean to have the house, and wait for you on their ground."; else -> "They raid when they know the door." }
            Faction.ROW -> if (s >= Stance.FRIENDLY) "They send word when somebody has looked the house over." else if (s == Stance.HOSTILE) "Doors stay shut to you, and their street is closed." else "They watch what you do to people."
            Faction.CARRIERS -> if (s == Stance.HOSTILE) "They keep off the road when you are on it." else if (s >= Stance.FRIENDLY) "They trade on the road, and send word of a raid." else "They trade on the road."
            Faction.WARDENS -> when { s == Stance.HOSTILE -> "They come for the house themselves."; s >= Stance.FRIENDLY -> "Their ground is open to you."; else -> "They ask a toll on their ground." }
        }
        return "${f.label}: ${s.label} (${if (of(f) > 0) "+" else ""}${of(f)}). $does" + if (f == Faction.WARDENS && guard > 0) " Their people are at the gate, $guard more night${if (guard == 1) "" else "s"}." else ""
    }

    companion object {
        const val NEVER = -99
        /** What a won fight with a faction's own costs with them, a toll and a tribute earn, and letting them in earns. */
        const val BEATEN = 10
        const val TOLL = 4
        const val TRIBUTE = 8
        const val YIELDED = 3
        /** Days between two favours from the same faction, what one costs, and how long the Wardens stand guard. */
        const val EVERY = 4
        const val FAVOUR = 6
        const val GUARD = 3
        /** Points of fresh alarm to a point lost with the Wardens, and things put down to a point gained. */
        const val ALARM = 3
        const val KILLS = 5
        /** How far beyond the base (map pixels) anybody's ground begins. */
        const val HOME = 150f
        /** How much of a change with the row's faction reaches the column's, by ordinal: Tally, Row, Carriers, Wardens. */
        val REL = arrayOf(
            floatArrayOf(0f, -0.5f, -0.25f, -0.5f),
            floatArrayOf(-0.5f, 0f, 0.5f, 0.25f),
            floatArrayOf(-0.25f, 0.5f, 0f, 0f),
            floatArrayOf(-0.5f, 0.25f, 0f, 0f))
        /** The three that hold ground, in the order the quarters of the map are dealt to them. */
        private val HOLDERS = listOf(Faction.TALLY, Faction.ROW, Faction.WARDENS, null)

        /**
         * Whose ground [house] stands on, if anybody's. The streets within [HOME] of the base are nobody's. Beyond
         * that the map is in four quarters about the base (west, north, east, south), dealt by the neighbourhood's
         * seed to the Tally, the Row, the Wardens and nobody. The Carriers hold none.
         */
        fun ground(n: Neighborhood, house: MapHouse): Faction? {
            val base = n.base ?: return null
            val dx = house.cx - base.cx; val dy = house.cy - base.cy
            if (house.base || hypot(dx, dy) < HOME) return null
            val quarter = if (abs(dx) >= abs(dy)) (if (dx < 0) 0 else 2) else (if (dy < 0) 1 else 3)
            return HOLDERS[Math.floorMod(quarter + n.seed.toInt(), HOLDERS.size)]
        }
    }
}
