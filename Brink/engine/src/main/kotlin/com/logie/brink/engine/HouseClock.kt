package com.logie.brink.engine

import kotlin.random.Random

/**
 * The time spent inside one house on one visit, the light there is to work by, and the signs the visit leaves.
 *
 * **Clock.** Everything done advances it in ticks: a search or a change of room 1, a lock 1, a fight 2, closing up
 * [TIDY], hiding the dead [BURY]. The section of the day allows [LIMIT]. Past that every further tick may bring
 * trouble ([RISK], and [RISK_STEP] more for each tick over, up to [RISK_MOST]): more of the dead come in, or, once a
 * visit, the people of the house come home.
 *
 * **Light.** A house is dark at night and midnight, and one house in five is shuttered and dark at any hour
 * ([shuttered]). In the dark a flashlight or lantern in the bag burns one tick of battery ([Supplies.charge]) for every
 * tick of the clock, and a set of batteries in the bag goes in when it runs out. With no light a search takes two
 * ticks, finds only half of what is there (the rest stays for a visit with a light), and [HURT] of the time costs
 * [CUT] health.
 *
 * **Signs.** What the next person through the door would notice: things left open (1, or 2 from [MESS] things), each
 * forced lock (1), more than [LIGHT] things carried off (2), and each fight that left people dead on the floor
 * ([DEAD]). [closeUp] shuts and relocks what was opened; [hideBodies] takes the dead out of sight; taking only a little
 * leaves no sign at all. On the way out ([leave]) each sign is [LINK] toward the neighbourhood putting the visit down
 * to the player.
 */
class HouseClock(private val game: Game, private val visit: HouseVisit,
                 /** Figures the people of the house can be drawn as; without any, nobody comes home. */
                 private val ids: List<String> = emptyList(), private val rnd: Random = Random.Default) {
    /** Ticks gone, of [LIMIT] before the visit has overstayed. */
    var ticks = 0
        private set
    val over get() = ticks > LIMIT
    /** How much of the allowed time is gone, 0..1 and beyond. */
    val share get() = ticks / LIMIT.toFloat()
    /** No daylight in here: it is night, or the windows are boarded. */
    val dark = game.camp.hour.ordinal >= Hour.NIGHT.ordinal || shuttered(game.neighborhood.seed, visit.house.id)
    private val bag get() = game.inventory
    /** Something in the bag gives light. */
    val torch get() = bag.slots.any { it?.id in Supplies.torches }
    /** What is left in it, 0..1. */
    val battery get() = game.supplies.charge / Supplies.BATTERY.toFloat()
    /** Whether there is light to work by: daylight, or a light with something left in it (a fresh set goes in if need be). */
    val lit: Boolean get() { if (!dark) return true; if (!torch) return false; reload(); return game.supplies.charge > 0 }
    private fun reload() {
        if (game.supplies.charge > 0) return
        val i = bag.slots.indexOfFirst { it === Supplies.batteries }; if (i < 0) return
        bag.remove(i); game.supplies.charge = Supplies.BATTERY; said += "The light dies. Fresh batteries go in."
    }
    /** More of the dead have come into the room, or the people of the house have: the screen should show them. */
    var onDead: () -> Unit = {}
    var onPeople: () -> Unit = {}
    private val said = ArrayList<String>()
    private fun told(): List<String> = said.toList().also { said.clear() }
    private var returned = false

    /** [n] ticks go by: the light burns down, and past the limit something may turn up. */
    private fun pass(n: Int) {
        repeat(n) {
            ticks++
            if (dark && torch) { reload(); if (game.supplies.charge > 0 && --game.supplies.charge == 0) { reload(); if (game.supplies.charge == 0) said += "The light gives out. It is black in here." } }
            if (ticks == LIMIT + 1) said += "You have been in here too long."
            if (ticks == LIMIT + LATE) said += game.roads.overstayed()
            if (over && rnd.nextFloat() < (RISK + RISK_STEP * (ticks - LIMIT - 1)).coerceAtMost(RISK_MOST)) trouble()
        }
    }
    private fun trouble() {
        val n = game.neighborhood
        if (!returned && ids.isNotEmpty() && visit.band == null && rnd.nextFloat() < HOME) {
            returned = true
            // they find a stranger in their house: with their things gone or their dead on the floor, there is nothing to say
            val b = n.bands.wanderers(rnd, ids, 1 + rnd.nextInt(2)); b.houseId = visit.house.id; b.roomId = visit.room.roomId
            if (n.bands.home[visit.house.id] == null) n.bands.home[visit.house.id] = b
            if (taken > LIGHT || slain > 0) b.mood = Mood.HOSTILE
            visit.arrived(b); said += "The people who live here are back."; onPeople(); return
        }
        if (visit.din(1f, rnd)) { said += "Too long in here: another of the dead is in."; onDead() }
    }

    // ---- what is done in here
    private val hidden = HashMap<String, Int>()
    private var opened = 0
    private var forced = 0
    private var taken = 0
    private var slain = 0
    /** A look into [f]: a tick, or two by feel in the dark, where half of what is there is missed and hands get cut. */
    fun search(f: Fixture): List<String> {
        opened++
        if (lit) { hidden.remove(f.id); pass(1); return told() }
        hidden[f.id] = visit.contents(f).size / 2
        if (rnd.nextFloat() < HURT) { game.player.health = (game.player.health - CUT).coerceAtLeast(1); said += "Broken glass, in the dark. $CUT health." }
        said += "Too dark to see into it properly."
        pass(2); return told()
    }
    /** How many of the [n] things in [f] can be found just now. */
    fun sees(f: Fixture, n: Int) = (n - (hidden[f.id] ?: 0)).coerceAtLeast(0)
    /** Through a doorway to another room. */
    fun moved(): List<String> { pass(1); return told() }
    /** A lock, picked or forced. */
    fun lock(force: Boolean): List<String> { if (force) forced++; pass(1); return told() }
    /** A fight in here; [people] of the living were left dead by it. */
    fun fought(people: Int = 0): List<String> { if (people > 0) slain++; pass(2); return told() }
    /** Something was carried off. */
    fun took() { taken++ }

    // ---- what it leaves behind
    /** What somebody coming in after would notice. */
    val signs get() = mess + forced + (if (taken > LIGHT) 2 else 0) + DEAD * slain
    private val mess get() = when { opened == 0 -> 0; opened < MESS -> 1; else -> 2 }
    /** The same, in words, for whoever is deciding how to leave. */
    fun describe(): List<String> = listOfNotNull(
        if (slain > 0) "People lie dead on the floor here." else null,
        if (taken > LIGHT) "The place has plainly been emptied: $taken things are gone." else if (taken > 0) "Only a little is gone; nobody will miss it." else null,
        if (forced > 0) "A forced lock cannot be put right." else null,
        if (mess > 0) "Drawers and doors stand open." else null)
    val canHideBodies get() = slain > 0
    val canCloseUp get() = opened > 0
    /** Drags the dead out of sight: nobody coming by will find them. [BURY] ticks. */
    fun hideBodies(): List<String> {
        if (!canHideBodies) return emptyList()
        repeat(slain) { game.neighborhood.bands.hidden() }; slain = 0; visit.hide()
        pass(BURY); return listOf("The dead are where nobody will come on them.") + told()
    }
    /** Shuts and relocks what was opened. [TIDY] ticks. */
    fun closeUp(): List<String> {
        if (!canCloseUp) return emptyList()
        opened = 0; pass(TIDY); return listOf("Everything is shut and as it was found.") + told()
    }
    /** The chance the visit is put down to the player on the way out. */
    val linkChance get() = (LINK * signs).coerceAtMost(0.9f) * game.outlook.seen
    /**
     * Out of the door. True when the neighbourhood puts what was done here down to the player: alarm rises 3 a sign
     * (20 at most), reputation falls 2 (4 from three signs), a little more is known of where the player lives, a
     * household that still belongs to the house turns hostile, and with dead left lying strangers are likelier at the
     * base that night at even odds ([Bands.watched]).
     */
    fun leave(): Boolean {
        val s = signs; if (s <= 0 || rnd.nextFloat() >= linkChance) return false
        val b = game.neighborhood.bands
        b.alarm += (3 * s).coerceAtMost(20); b.reputation -= if (s >= 3) 4 else 2; b.noise(s.toFloat())
        b.home[visit.house.id]?.let { it.mood = Mood.HOSTILE; it.knows += 1 }
        if (slain > 0 && rnd.nextFloat() < 0.5f) b.watched = true
        return true
    }

    companion object {
        const val LIMIT = 18
        /** Ticks past the limit at which the trip costs one more section of the day ([Roads.overstayed]). */
        const val LATE = 12
        const val TIDY = 2
        const val BURY = 3
        const val RISK = 0.1f
        const val RISK_STEP = 0.03f
        const val RISK_MOST = 0.5f
        /** The share of trouble that is the people of the house coming home, while they have not yet. */
        const val HOME = 0.35f
        const val HURT = 0.15f
        const val CUT = 5
        const val LIGHT = 3
        const val MESS = 6
        const val DEAD = 3
        const val LINK = 0.15f
        const val SHUTTERED = 0.2f
        /** Whether the house with [id] is boarded up and dark at any hour; fixed by the neighbourhood's [seed]. */
        fun shuttered(seed: Long, id: Int) = Random(seed * 557L + id * 9_176L).nextFloat() < SHUTTERED
    }
}
