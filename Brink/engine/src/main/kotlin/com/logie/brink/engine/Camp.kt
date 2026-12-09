package com.logie.brink.engine

import kotlin.random.Random

/** What can be built at the base, three levels each, paid for in parts from the stash. */
enum class Upgrade(val label: String, val effect: String) {
    INFIRMARY("Infirmary", "Rest heals 10 more a level"),
    WORKSHOP("Workshop", "A new recipe a level"),
    BARRICADES("Barricades", "Raids a fifth less likely a level"),
    OPTICS("Night optics", "The cameras see in the dark"),
    SCANNER("Camera scanner", "Marks the worst of the dead in green"),
}

/** What the people living at the base, by choice or not, can be set to. */
enum class Job(val label: String, val effect: String) {
    NONE("Resting", "Nothing"),
    GUARD("Guard", "Raids less likely"),
    SCAVENGER("Scavenger", "Brings things in most days"),
    MEDIC("Medic", "Rest heals 5 more"),
    WATCH("Watch", "Sits at the monitors: nobody outside goes unseen"),
}

/** The base as a household: the day it is, what has been built, and who does what. */
/** The sections of a day. Things can be done in the first three; the last is only for sleeping. */
enum class Hour(val label: String, val clock: Float) { MORNING("Morning", 9f), AFTERNOON("Afternoon", 15f), NIGHT("Night", 23f), MIDNIGHT("Midnight", 1f) }

class Camp {
    var day = 1
        internal set
    /** Where the day has got to. Every major thing done (a trip, cooking, building, repair, the bench, treating
     *  wounds, a nap) moves it on one. */
    var hour = Hour.MORNING
        internal set
    /** A meal has been cooked today: tonight one thing fewer is eaten and everybody sleeps the better for it. */
    var cooked = false
        internal set
    /** The barricades were forced and count a level lower until they are mended. */
    var breached = false
    /** Lights on after dark: work goes as by day, and the house can be seen from the street. */
    var lights = true
    /** A fire in the grate on nights that want one: on, everybody heals and mends as usual and the chimney smokes;
     *  off, nobody outside sees smoke, and the house is cold. */
    var fire = true
    /** Snow lying on the ground, 0..[Seasons.DEEPEST]: it builds while it snows and melts by the night. */
    var depth = 0
        internal set(v) { field = v.coerceIn(0, Seasons.DEEPEST) }
    /** The dead leaning on the fence, 0..[PILE]: at the top it gives. */
    var pile = 0
        internal set
    val barricades get() = (level(Upgrade.BARRICADES) - if (breached) 1 else 0).coerceAtLeast(0)
    private val levels = IntArray(Upgrade.values().size)
    fun level(u: Upgrade) = levels[u.ordinal]
    /** Parts needed for the next level of [u]: tools kept in [stash] take one or two off ([Holdings.saving]), never under one. */
    fun cost(u: Upgrade, stash: List<ItemType> = emptyList()) = (2 * (level(u) + 1) - Holdings.saving(stash)).coerceAtLeast(1)
    fun parts(stash: List<ItemType>) = stash.count { it.kind == ItemKind.PART }
    fun canBuild(u: Upgrade, stash: List<ItemType>) = level(u) < MAX_LEVEL && parts(stash) >= cost(u, stash)
    /** Builds the next level of [u] out of the stash's parts; false when it cannot be done. */
    fun build(u: Upgrade, stash: MutableList<ItemType>): Boolean {
        if (!canBuild(u, stash)) return false
        repeat(cost(u, stash)) { stash.removeAt(stash.indexOfFirst { it.kind == ItemKind.PART }) }
        levels[u.ordinal]++; return true
    }
    private val jobs = HashMap<Int, Job>()
    fun job(b: Band) = jobs[b.id] ?: Job.NONE
    /** Sets [b] to the next job in turn, and says which. */
    fun cycle(b: Band): Job = Job.values()[(job(b).ordinal + 1) % Job.values().size].also { jobs[b.id] = it }
    /** Yesterday there was not enough to eat. */
    var hungry = false
        internal set
    /** What is built, by [Upgrade] name, and each household's job by its id, for [Save]; and back in, where [m] has them. */
    internal fun save(): Map<String, Any?> = linkedMapOf("levels" to Upgrade.values().associate { it.name to level(it) }, "jobs" to jobs.toSortedMap().entries.associate { "${it.key}" to it.value.name })
    internal fun load(m: Map<*, *>) {
        for (u in Upgrade.values()) levels[u.ordinal] = m.obj("levels").int(u.name, levels[u.ordinal]).coerceIn(0, MAX_LEVEL)
        (m["jobs"] as? Map<*, *>)?.let { j -> jobs.clear(); for ((k, v) in j) { val id = (k as? String)?.toIntOrNull(); val job = Job.values().firstOrNull { it.name == v }; if (id != null && job != null) jobs[id] = job } }
    }
    internal fun reset() { day = 1; hour = Hour.MORNING; cooked = false; breached = false; levels.fill(0); jobs.clear(); hungry = false; depth = 0 }

    companion object { const val PILE = 4;
        const val MAX_LEVEL = 3
        /** People fed by one thing to eat, the share of days on which something happens, and a scavenger's luck. */
        const val FED = 6
        const val EVENT = 0.25f
        const val FORAGE = 0.6f
        /** What the workshop can make at each level, beside the everyday recipes. */
        val recipes: List<Triple<Set<String>, String, Int>> = listOf(
            Triple(setOf("green_herb", "red_herb"), "first_aid_spray", 1),
            Triple(setOf("hand_gun_parts", "steel_tube"), "browning_hp", 2),
            Triple(setOf("shotgun_parts", "steel_tube"), "remington_m1100", 3),
        )
        fun make(a: ItemType, b: ItemType, level: Int): ItemType? =
            recipes.firstOrNull { it.third <= level && it.first == setOf(a.id, b.id) }?.let { ItemCatalog.get(it.second) }
    }
}
