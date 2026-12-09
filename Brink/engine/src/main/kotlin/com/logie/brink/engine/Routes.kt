package com.logie.brink.engine

import kotlin.random.Random

/** The way taken to a house, chosen at the door. */
enum class Way(val label: String) { DIRECT("The direct way"), BACK("The back streets"), GROUND("Through their ground") }

/** Something on the road that has to be decided before the walk goes on. */
enum class Meeting(val title: String) { FIGURE("A figure ahead"), CAR("A stalled car"), CALL("A call for help"), CHECKPOINT("A checkpoint") }

/** What can be done about a [Meeting]. */
enum class Choice { WAIT, ROUND, APPROACH, SEARCH, PASS, ANSWER, IGNORE, PAY, TALK, BACK, FORCE }

/** A [meeting] waiting at the end of stretch [at] of the walk. [twist] (0..99) is what it really is, fixed when the
 *  trip was planned and not shown; [faction] is whose checkpoint it is. */
class Stop(val at: Int, val meeting: Meeting, val faction: Faction? = null, val twist: Int = 0) {
    /** Talking was tried here and did not work. */
    var talked = false
    /** Settled: the walk goes on past it. */
    var done = false
}

/**
 * What came of a [Choice]: [lines] to tell; then, in this order, a fight with [dead] of the dead or with [foes]
 * ([won] is what winning it brings; run from, the trip goes on unless [flee] says it is called off), a carrier's
 * pack to [trade] from, the trip called off ([back]), or the same choice put again ([again]).
 */
class Outcome(val lines: List<String>, val dead: Int = 0, val foes: Band? = null, val trade: Band? = null, val back: Boolean = false,
              val again: Boolean = false, val flee: Boolean = false, val won: (() -> List<String>)? = null)

/**
 * The road to a house: the way chosen at set-out, what waits on it, and what the trip still owes in time.
 *
 * **Ways** ([begin]). The direct way is the road as planned: the dead as the street has them, and a meeting [EVENT]
 * of the time. The back streets halve the dead ([crowd]) and bring a meeting [BACK_EVENTS] as often, but cost one
 * more section of the day in bad conditions ([bad]: any rain, fog, snow falling or lying, or after dark) and
 * [DELAY] of the time otherwise. Through a faction's ground ([Factions.ground] of the house, or of the nearest house
 * that stands on anybody's) depends on the standing: friendly, they see the party through ([SAFE] of the dead, a
 * meeting [SAFE_EVENTS] as often, nobody stops it); otherwise there is a checkpoint.
 *
 * **Meetings** ([stops], [choices], [choose]). The random ones come only with [Game.extremes] on. A figure in the road (a carrier with a pack, a lookout, or one of the
 * dead): wait, go round, or walk up. A stalled car: search or pass. A call for help (real, or bait): answer or
 * ignore. A checkpoint: pay, talk, turn back or force it. What follows goes through the systems already there:
 * health and wounds, the bag, deeds, alarm, what is known of the base, noise that draws the dead, and time.
 *
 * **Time** ([settle]). The back streets' delay, a long wait and overstaying in the house ([overstayed], from
 * [HouseClock]) are each one more section of the day, spent on coming home.
 *
 * State, all of it for the trip under way and cleared by the next [begin]: [way], [through], [delayed], [waited],
 * [late], [stops].
 */
class Roads {
    var way = Way.DIRECT
    /** Whose ground the trip crosses, on [Way.GROUND]. */
    var through: Faction? = null
    /** The back streets were slow; the figure in the road was waited out; the house was stayed in too long. */
    var delayed = false
    var waited = false
    var late = false
    val stops = ArrayList<Stop>()
    /** Sections of the day this trip costs over the usual. */
    val owed get() = (if (delayed) 1 else 0) + (if (waited) 1 else 0) + (if (late) 1 else 0)

    fun reset() { way = Way.DIRECT; through = null; delayed = false; waited = false; late = false; stops.clear() }

    /** The ways there are to [house]: the third only when somebody's ground lies that way. */
    fun ways(game: Game, house: MapHouse) = listOfNotNull(Way.DIRECT, Way.BACK, if (toward(game.neighborhood, house) != null) Way.GROUND else null)

    /** How [way] to [house] is put on its button. */
    fun name(game: Game, way: Way, house: MapHouse) = if (way == Way.GROUND) "Through ${toward(game.neighborhood, house)?.owns} ground" else way.label

    /** What choosing [way] to [house] means today, in a line. */
    fun brief(game: Game, way: Way, house: MapHouse): String = when (way) {
        Way.DIRECT -> "The direct way: the road as planned. Quickest, and in plain sight of whatever is on it."
        Way.BACK -> "The back streets: half the dead and fewer meetings. " + if (bad(game)) "As things are out there it costs one more section of the day." else "One time in four it costs a section more."
        Way.GROUND -> toward(game.neighborhood, house)!!.let { f -> "Through ${f.owns} ground (${game.factions.stance(f).label.lowercase()}): " + when {
            game.factions.friendly(f) -> "they see you through. Few of the dead, and nobody stops you."
            game.factions.hostile(f) -> "they will be waiting. Two things from the bag, the way back, or a fight."
            else -> "they will ask a toll: one thing from the bag. They can be talked to." } }
    }

    /** The trip to [trip]'s house sets out by [way]: the delay of the back streets is rolled, and what waits on the road. */
    fun begin(game: Game, way: Way, trip: Trip, rnd: Random) {
        reset(); this.way = way
        val f = if (way == Way.GROUND) toward(game.neighborhood, trip.house) else null; through = f
        if (way == Way.BACK) delayed = bad(game) || rnd.nextFloat() < DELAY
        // the walk stops between stretches: after the first, and before the door
        val legs = Math.max(1, Math.round(trip.metres / Journey.LEG_METRES)) + 1
        fun spot() = 1 + rnd.nextInt((legs - 1).coerceAtLeast(1))
        val safe = f != null && game.factions.friendly(f)
        if (f != null && !safe) stops += Stop(spot(), Meeting.CHECKPOINT, f)
        val share = when { way == Way.BACK -> BACK_EVENTS; safe -> SAFE_EVENTS; way == Way.GROUND -> GROUND_EVENTS; else -> 1f }
        if (game.extremes && rnd.nextFloat() < EVENT * share * game.outlook.road) { val v = rnd.nextInt(100)
            stops += Stop(spot(), if (v < 40) Meeting.FIGURE else if (v < 70) Meeting.CAR else Meeting.CALL, twist = rnd.nextInt(100)) }
    }

    /** The dead met on the road, as a share of what the street has. */
    fun crowd(game: Game) = when { way == Way.BACK -> BACK_DEAD; through?.let { game.factions.friendly(it) } == true -> SAFE; else -> 1f }

    /** What waits at the end of stretch [at], if anything still does. */
    fun due(at: Int): Stop? = stops.firstOrNull { !it.done && it.at == at }

    /** What is seen of [stop] before anything is decided. */
    fun lines(game: Game, stop: Stop): List<String> = when (stop.meeting) {
        Meeting.FIGURE -> listOf("Somebody is standing in the road ahead, not moving. Too far to tell what they carry, or whether they are alive.")
        Meeting.CAR -> listOf("A car stalled across the lane, doors shut. Something is on the back seat under a coat.")
        Meeting.CALL -> listOf("A voice from a house on the left. Somebody calling for help, not loudly, over and over.")
        Meeting.CHECKPOINT -> stop.faction!!.let { f -> if (game.factions.hostile(f))
            listOf("${f.label} have the road shut with a car door and a chair, and they know who is coming.", "“Two things from the bag. Or turn round. We are not talking.”")
            else listOf("Two of ${f.owns} people have the road shut with a car door and a chair.", if (stop.talked) "“We heard you. One thing from the bag, or back the way you came.”" else "“Toll. One thing from the bag, or back the way you came.”") }
    }

    /** What can be done about [stop]. */
    fun choices(game: Game, stop: Stop): List<Choice> = when (stop.meeting) {
        Meeting.FIGURE -> listOf(Choice.WAIT, Choice.ROUND, Choice.APPROACH)
        Meeting.CAR -> listOf(Choice.SEARCH, Choice.PASS)
        Meeting.CALL -> listOf(Choice.ANSWER, Choice.IGNORE)
        Meeting.CHECKPOINT -> listOfNotNull(Choice.PAY, if (stop.talked || game.factions.hostile(stop.faction!!)) null else Choice.TALK, Choice.BACK, Choice.FORCE)
    }

    /** How [c] is put on its button. */
    fun label(game: Game, stop: Stop, c: Choice): String = when (c) {
        Choice.WAIT -> "Wait for them to move on"; Choice.ROUND -> "Go round by the gardens"; Choice.APPROACH -> "Walk up to them"
        Choice.SEARCH -> "Search it"; Choice.PASS -> "Walk past"
        Choice.ANSWER -> "Go to them"; Choice.IGNORE -> "Keep walking"
        Choice.PAY -> price(game, stop).let { n -> (if (n == 1) "Pay (1 thing)" else "Pay ($n things)") + if (toll(game).size < n) " (nothing they want in the bag)" else "" }
        Choice.TALK -> "Talk"; Choice.BACK -> "Turn back"; Choice.FORCE -> "Force it"
    }

    private fun price(game: Game, stop: Stop) = if (game.factions.hostile(stop.faction!!)) 2 else 1
    /** The bag's slots a checkpoint will take from: food, ammunition and medicine not in the hand, the least first. */
    private fun toll(game: Game): List<Int> { val bag = game.inventory
        return bag.slots.indices.filter { i -> i != bag.equippedSlot && bag.slots[i]?.kind.let { it == ItemKind.FOOD || it == ItemKind.AMMO || it == ItemKind.HEAL } }.sortedBy { Trade.value(bag.slots[it]!!) } }
    /** The chance that talk gets the party through [f]'s checkpoint. */
    fun talkChance(game: Game, f: Faction) = (TALK + 0.04f * (game.player.stat(Stat.SPIRIT) - 5) + game.factions.of(f) / 200f).coerceIn(0.1f, 0.9f)

    private fun hurt(game: Game, by: Int) { game.player.health = (game.player.health - by).coerceAtLeast(1) }
    private fun pocket(game: Game, item: ItemType) = if (game.inventory.add(item)) "the ${item.name}" else "a ${item.name}, which there is no room to carry"
    /** [n] armed people of [f], who stand for it in whatever follows. */
    private fun posse(game: Game, f: Faction, n: Int, rnd: Random, ids: List<String>): Band {
        val bands = game.neighborhood.bands; val b = bands.loner(rnd, ids)
        repeat(n - 1) { b.members.add(Survivor(ids[rnd.nextInt(ids.size)], true, Arms.values()[1 + rnd.nextInt(2)], rnd.nextInt())) }
        if (f == Faction.WARDENS) for (m in b.adults) m.arms = m.arms.up(1)
        game.factions.sworn[b.id] = f; return b
    }

    /**
     * [c] is done about [stop]. [ids] are the figures people can be drawn as. Whatever it costs at once (health, a
     * toll, a deed, being seen) is settled here; a fight or a trade is handed back in the [Outcome] for the screen to
     * run. Anything but [Outcome.again] settles the stop.
     */
    fun choose(game: Game, stop: Stop, c: Choice, rnd: Random, ids: List<String>): Outcome {
        val o = when (stop.meeting) {
            Meeting.FIGURE -> figure(game, stop, c, rnd, ids)
            Meeting.CAR -> car(game, c, rnd)
            Meeting.CALL -> call(game, stop, c, rnd, ids)
            Meeting.CHECKPOINT -> checkpoint(game, stop, c, rnd, ids)
        }
        if (!o.again) stop.done = true
        return o
    }

    /** What the figure is: a carrier, a lookout for whoever raids, or one of the dead. */
    private fun figure(game: Game, stop: Stop, c: Choice, rnd: Random, ids: List<String>): Outcome {
        val bands = game.neighborhood.bands; val fac = game.factions
        val carrier = stop.twist < CARRIER; val lookout = !carrier && stop.twist < CARRIER + LOOKOUT
        val gang = fac.raider(game.camp.day)
        when (c) {
            Choice.WAIT -> { if (rnd.nextFloat() >= WAIT_DELAY) return Outcome(listOf("After a while the road is empty. You go on."))
                waited = true; return Outcome(listOf("It is a long time before the road is empty. The day is the shorter for it: this trip will cost one more section.")) }
            Choice.ROUND -> {
                val seen = lookout && !fac.friendly(gang) && rnd.nextFloat() < ROUND_SEEN; if (seen) bands.watched = true
                if (rnd.nextFloat() >= ROUND_HURT) return Outcome(listOf("Through two gardens and over a wall. Whoever it was never turned round."))
                hurt(game, ROUND_HIT); val p = game.player
                val sprain = Wound.SPRAIN !in p.wounds && rnd.nextFloat() < ROUND_SPRAIN; if (sprain) p.wound(Wound.SPRAIN)
                return Outcome(listOf("A fence gives under you on the way round. $ROUND_HIT health." + if (sprain) " The ankle went over with it: agility is down until it mends." else ""))
            }
            else -> {}
        }
        if (carrier) {
            if (fac.hostile(Faction.CARRIERS) || ids.isEmpty()) return Outcome(listOf("A carrier, with a pack. They see who it is, and are gone between two houses before you are in earshot."))
            val b = bands.wanderers(rnd, ids, 1); repeat(2) { b.loot.add(Survivors.prize(rnd)) }; fac.sworn[b.id] = Faction.CARRIERS
            if (fac.friendly(Faction.CARRIERS)) { b.mood = Mood.FRIENDLY; b.sour(60) } else b.sour(30)
            return Outcome(listOf("A carrier, with the pack on the ground between their feet and both hands where you can see them.", "“I trade. Look, if you want to look.”"), trade = b)
        }
        if (lookout) {
            if (fac.friendly(gang)) return Outcome(listOf("One of ${gang.owns}, watching the road. He knows your face, and lets you by.", "“The dead are thick past the corner. Keep left.”"))
            bands.watched = true; bands.noise(LOOKOUT_LEAK)
            return Outcome(listOf("He lets you get close enough to be sure of your face, and is gone at a run. Whoever he watches for will hear which way you went, and where from."))
        }
        return Outcome(listOf("It turns round when you are ten steps off. It has been dead a good while."), dead = 1)
    }

    private fun car(game: Game, c: Choice, rnd: Random): Outcome {
        if (c != Choice.SEARCH) return Outcome(listOf("You keep to the far kerb and do not look in."))
        fun find(): List<String> {
            if (rnd.nextFloat() >= CAR_FIND) return listOf("Under the coat there is nothing but the seat.")
            val item = if (rnd.nextFloat() < CAR_GOOD) Loot.bonus(rnd) else Survivors.made(rnd)
            return listOf("Under the coat: ${pocket(game, item)}.")
        }
        if (rnd.nextFloat() >= CAR_NOISE) return Outcome(find())
        // the door, or the alarm: either way something heard it
        val alarm = rnd.nextFloat() < CAR_ALARM; if (alarm) game.loud()
        val n = 1 + if (rnd.nextFloat() < 0.4f) 1 else 0
        return Outcome(listOf(if (alarm) "The alarm goes off as the door opens, and does not stop. The whole street will have more of the dead on it for the rest of the day." else "The door comes open with a crack that carries.",
            "Something is already coming between the houses."), dead = n, won = { find() })
    }

    /** A call is bait when the twist says so and whoever raids is not friendly; otherwise somebody needs help. */
    private fun call(game: Game, stop: Stop, c: Choice, rnd: Random, ids: List<String>): Outcome {
        val bands = game.neighborhood.bands; val fac = game.factions; val gang = fac.raider(game.camp.day)
        if (c != Choice.ANSWER) { game.deed(Deed.ABANDON); return Outcome(listOf("You keep walking. The voice goes on behind you for a while, and then it does not.")) }
        if (stop.twist < BAIT && !fac.friendly(gang) && ids.isNotEmpty()) {
            hurt(game, BAIT_HIT); val b = posse(game, gang, 2, rnd, ids); b.loot.add(Survivors.made(rnd))
            return Outcome(listOf("The voice stops when you are through the door. There are two of them behind it, and the first blow lands before you have turned: $BAIT_HIT health."), foes = b,
                won = { fac.beat(b); bands.alarm += FORCED_ALARM; listOf("Nobody will call from that house again. ${gang.label} will work out who did it.") })
        }
        return Outcome(listOf("A man on a kitchen table with the dead at his legs, and nothing in his hands but a chair."), dead = 1 + if (rnd.nextFloat() < 0.5f) 1 else 0, won = {
            game.deed(Deed.HELP); bands.reputation += 2
            listOf("He gets down off the table and cannot stop shaking.", "“Take it. It is all there is.” He gives you ${pocket(game, Survivors.made(rnd))}. He will say who came.") })
    }

    private fun checkpoint(game: Game, stop: Stop, c: Choice, rnd: Random, ids: List<String>): Outcome {
        val f = stop.faction!!; val fac = game.factions; val bands = game.neighborhood.bands
        when (c) {
            Choice.PAY -> { val n = price(game, stop); val slots = toll(game)
                if (slots.size < n) return Outcome(listOf("There is nothing in the bag they will take: they want food, ammunition or medicine."), again = true)
                val gave = slots.take(n).map { s -> game.inventory.slots[s]!!.also { game.inventory.remove(s) } }
                fac.paid(f); bands.wealth += 2
                return Outcome(listOf("They take " + gave.joinToString(" and ") { "the ${it.name}" } + ", and move the car door.", "“Go on.”"))
            }
            Choice.TALK -> {
                if (rnd.nextFloat() < talkChance(game, f)) { fac.move(f, 1); return Outcome(listOf("They listen. One of them looks at the other, and shrugs, and moves the car door.", "“Go on, then. This once.”")) }
                stop.talked = true; return Outcome(listOf("They hear you out. It changes nothing."), again = true)
            }
            Choice.BACK -> return Outcome(listOf("You go back the way you came. The section of the day is spent all the same."), back = true)
            else -> {
                if (ids.isEmpty()) return Outcome(listOf("They step aside."))
                val b = posse(game, f, if (fac.hostile(f)) 3 else 2, rnd, ids)
                return Outcome(listOf("“Then it is the other way.”"), foes = b, flee = true,
                    won = { fac.beat(b); bands.alarm += FORCED_ALARM; listOf("The road is open, and it is yours to walk for today. ${f.label} will know who did it before dark.") })
            }
        }
    }

    /** The house was stayed in far too long ([HouseClock.LATE] ticks past its limit): the trip costs one more section. What to say of it. */
    fun overstayed(): String { late = true; return "The light you meant to walk home by is gone. This trip will cost one more section of the day." }

    /** Coming home: the sections the trip owes over the usual are spent (as far as the day has them), and each is told. */
    fun settle(game: Game): List<String> {
        val out = listOfNotNull(if (delayed) "The back streets were slow going: one more section of the day is gone." else null,
            if (waited) "Waiting out the figure in the road cost a section of the day." else null,
            if (late) "You stayed in the house far too long: one more section of the day is gone." else null)
        repeat(owed) { game.spend() }
        delayed = false; waited = false; late = false
        return out
    }

    companion object {
        /** A trip's chance of a meeting on the direct way, and the share of it on the other ways. */
        const val EVENT = 0.5f
        const val BACK_EVENTS = 0.4f
        const val GROUND_EVENTS = 0.6f
        const val SAFE_EVENTS = 0.2f
        /** The dead met on the back streets and on friendly ground, against the direct way. */
        const val BACK_DEAD = 0.5f
        const val SAFE = 0.4f
        /** The back streets' chance of a section's delay in good conditions. */
        const val DELAY = 0.25f
        /** Of a hundred figures: carriers, lookouts; the rest are the dead. Of a hundred calls: bait. */
        const val CARRIER = 45
        const val LOOKOUT = 30
        const val BAIT = 40
        const val WAIT_DELAY = 0.4f
        const val ROUND_HURT = 0.25f
        const val ROUND_HIT = 5
        const val ROUND_SPRAIN = 0.2f
        const val ROUND_SEEN = 0.3f
        const val LOOKOUT_LEAK = 2f
        const val CAR_FIND = 0.65f
        const val CAR_GOOD = 0.25f
        const val CAR_NOISE = 0.3f
        const val CAR_ALARM = 0.33f
        const val BAIT_HIT = 10
        const val TALK = 0.35f
        const val FORCED_ALARM = 4

        /** Whether the back streets are slow for certain: wet, fog, snow falling or lying, or after dark. */
        fun bad(game: Game): Boolean { val o = game.outlook
            return o.rain != Rain.CLEAR || o.fog || o.snow != Snow.NONE || o.cover != Cover.NONE || game.camp.hour.ordinal >= Hour.NIGHT.ordinal }

        /** Whose ground the way to [house] can be taken through: the ground it stands on, or else that of the nearest house that stands on anybody's. */
        fun toward(n: Neighborhood, house: MapHouse): Faction? =
            Factions.ground(n, house) ?: Talk.nearby(n, house).firstNotNullOfOrNull { Factions.ground(n, it) }
    }
}
