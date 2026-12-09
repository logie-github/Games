package com.logie.brink.engine

/** Work at the base that carries beyond its walls: what each kind adds to what the street knows of the house. */
enum class Din(val leak: Float) {
    /** Hammering: building, mending the barricades, bracing the fence. */
    HAMMER(1.5f),
    /** A hot meal: smoke and the smell of it. */
    COOK(1f),
    /** Quiet work that only shows as a lit window after dark. */
    QUIET(0f)
}

/**
 * What the household lives on, and how it is bearing up. Food and medicine are separate things: food ([ItemKind.FOOD])
 * is eaten every night, medicine ([ItemKind.HEAL]) only heals. With [rationed] on (the game that starts with Leon
 * alone) each person eats a portion a day and a food item holds [PORTIONS]; with it off (the full-party game the tests
 * use) the older rule stays, one thing to eat for every six. Nothing here spoils and nothing wears out.
 */
class Supplies(
    /** Each person eats a portion a day, hunger weakens before it hurts, and the unfed hold it against whoever leads. */
    var rationed: Boolean = true) {
    /** Portions left of the food item opened last night. */
    var open = 0
        internal set
    /** Nights in a row without enough to eat. */
    var hunger = 0
        internal set
    /** How the household is bearing up, 0 to 100. Under [LOW] work suffers and people walk out sooner. */
    var morale = MORALE
        set(v) { field = v.coerceIn(0, 100) }
    /** What is left in the flashlight, in house-clock ticks; a set of batteries is [BATTERY]. */
    var charge = BATTERY / 2
        set(v) { field = v.coerceIn(0, BATTERY) }
    val low get() = morale < LOW
    /** A word for [morale], for the readout. */
    val mood get() = when { morale < BROKEN -> "BROKEN"; morale < LOW -> "LOW"; morale < HIGH -> "STEADY"; else -> "HIGH" }
    /** How much work gets done, as a share of the usual: scavengers and the people set to make things. */
    val output get() = when { morale < LOW -> 0.6f; morale >= HIGH -> 1.2f; else -> 1f }
    /** The approval at or under which somebody leaves in the night: sooner while morale is low. */
    val leaves get() = Morals.LEAVES + if (low) WALKOUT else 0

    internal fun reset() { open = 0; hunger = 0; morale = MORALE; charge = BATTERY / 2 }

    /** Portions the stash and the opened item can still put on the table. */
    fun portions(stash: List<ItemType>) = open + PORTIONS * stash.count { it.kind == ItemKind.FOOD }
    /** Days the food lasts [mouths] people. */
    fun days(stash: List<ItemType>, mouths: Int) = if (mouths <= 0) 0 else portions(stash) / mouths

    /**
     * Supper under rationing: [eaters] portions are wanted (a hard cold has already been counted in), and a cooked
     * [meal] has put [COOKED] of them on the table. The rest come out of the stash a food item at a time, what is left
     * of an opened one being kept for tomorrow. Short, everybody is hungry: the first night it takes [WEAK] off
     * strength and agility, from the second [STARVED] off each and [STARVE] health (never the last of it), and every
     * night those who are led think [UNFED] the less of whoever leads. A full supper puts it right. Returns what there
     * is to tell.
     */
    internal fun supper(game: Game, eaters: Int, meal: Boolean): List<String> {
        val stash = game.stash; var want = (eaters - if (meal) COOKED else 0).coerceAtLeast(0)
        val fromOpen = minOf(open, want); open -= fromOpen; want -= fromOpen
        while (want > 0) {
            val i = stash.indexOfFirst { it.kind == ItemKind.FOOD }; if (i < 0) break
            stash.removeAt(i); val ate = minOf(PORTIONS, want); want -= ate; open += PORTIONS - ate
        }
        val out = ArrayList<String>(); game.camp.hungry = want > 0
        if (want > 0) {
            hunger++
            for (p in game.party) { p.weak = if (hunger >= 2) STARVED else WEAK
                if (hunger >= 2) p.health = (p.health - STARVE).coerceAtLeast(1)
                if (p !== game.player) p.approval = (p.approval - UNFED).coerceAtLeast(0) }
            out.add(if (hunger >= 2) "Nothing to eat again. Everybody is weak with it, and it is starting to tell on their health."
                else "There was not enough to eat. Everybody is slower and weaker until they are fed.")
        } else { if (hunger > 0) out.add("Everybody ate. The weakness is passing."); hunger = 0; for (p in game.party) p.weak = 0 }
        return out
    }

    /**
     * The night's account of how people are bearing up. Morale drifts [DRIFT] toward what the house offers ([BASE],
     * and [COMFORT] for each level of barricades that hold and of the infirmary), then: a full supper +1, a cooked meal
     * [HOT] more, a hungry night [HUNGRY] (a second or later one [FAMISHED]), a cold night without a fire [COLD].
     * Under [BROKEN] everybody who is led thinks [SULK] the less of whoever leads, each night. Machines that run all
     * night (the night optics, the camera scanner) hum: [HUM] a level is added to what the street knows.
     */
    internal fun night(game: Game, unheated: Boolean, meal: Boolean): List<String> {
        val camp = game.camp; val was = morale
        val base = BASE + COMFORT * (camp.barricades + camp.level(Upgrade.INFIRMARY)) + Holdings.ease(game.stash)
        morale += (base - morale).coerceIn(-DRIFT, DRIFT)
        morale += if (camp.hungry) (if (hunger >= 2) FAMISHED else HUNGRY) else 1
        if (meal) morale += HOT
        if (unheated) morale += COLD
        val machines = camp.level(Upgrade.OPTICS) + camp.level(Upgrade.SCANNER)
        if (machines > 0) game.neighborhood.bands.noise(HUM * machines)
        val out = ArrayList<String>()
        if (was >= LOW && low) out.add("Morale is low. Less will get done, and anybody already unhappy will go sooner.")
        if (morale < BROKEN) for (p in game.party) if (p !== game.player) p.approval = (p.approval - SULK).coerceAtLeast(0)
        return out
    }

    /** Somebody of the party died. */
    internal fun grief() { morale -= DEATH }
    /** Something went the household's way: a fight won is 1, raiders driven off [DEFENDED]. */
    fun cheer(by: Int = 1) { morale += by }
    /** Something went against it: a raid that got in is [RAIDED]. */
    fun blow(by: Int) { morale -= by }

    /**
     * Work at the base, about to take its section of the day: hammering and cooking carry at any hour, and anything
     * done at night with the lights on shows as a lit window ([LAMP]) on top of the nightly [Game.LIT].
     */
    internal fun din(game: Game, d: Din) {
        val lamp = if (game.camp.hour == Hour.NIGHT && game.camp.lights) LAMP else 0f
        if (d.leak + lamp > 0f) game.neighborhood.bands.noise(d.leak + lamp)
    }

    /** Shots fired at the base itself: the whole street hears where they came from. */
    fun gunfire(game: Game) { game.neighborhood.bands.noise(SHOTS); game.loud() }

    companion object {
        val tin = ItemType("tinned_food", "Tinned Food", "A tin and a jar of something that keeps. Two portions.", ItemKind.FOOD, sprite = "film")
        val dried = ItemType("dried_food", "Dried Food", "A bag of rice and beans. Two portions.", ItemKind.FOOD, sprite = "pouch_tan")
        val batteries = ItemType("batteries", "Batteries", "A set of batteries for a flashlight.", ItemKind.MISC, sprite = "vaccine_cart")
        /** Things that give light in a dark house. */
        val torches = setOf("flashlight", "blue_flashlight", "lantern")

        /** Portions in a food item, and how many a cooked meal puts on the table out of one. */
        const val PORTIONS = 2
        const val COOKED = 3
        /** Off strength and agility on the first hungry night and from the second; health lost a night from the second;
         *  what each of those who are led thinks the less of whoever leads, a hungry night. */
        const val WEAK = 1
        const val STARVED = 2
        const val STARVE = 10
        const val UNFED = 3
        /** A night's rest never gives less than this, however late and cold. */
        const val REST_FLOOR = 8
        /** Wound days a nap takes off, with nothing from the stash. */
        const val NAP_MEND = 1

        const val MORALE = 60
        const val LOW = 30
        const val BROKEN = 15
        const val HIGH = 75
        const val BASE = 50
        const val COMFORT = 3
        const val DRIFT = 2
        const val HOT = 4
        const val HUNGRY = -8
        const val FAMISHED = -12
        const val COLD = -6
        const val DEATH = 15
        const val DEFENDED = 6
        const val RAIDED = 10
        const val SULK = 2
        const val WALKOUT = 10

        /** Ticks of the house clock a set of batteries lasts. */
        const val BATTERY = 18
        const val LAMP = 1f
        const val HUM = 0.5f
        const val SHOTS = 4f

        /** The thing to eat or cook next in [stash]: food first; where rationing is off, medicine will do. */
        fun edible(stash: List<ItemType>, rationed: Boolean): Int? = stash.indexOfFirst { it.kind == ItemKind.FOOD }.takeIf { it >= 0 }
            ?: if (rationed) null else stash.indices.filter { stash[it].kind == ItemKind.HEAL }.minByOrNull { stash[it].heal }
    }
}
