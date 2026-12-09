package com.logie.brink.engine

import kotlin.random.Random

/** Snow coming down, a section of the day at a time: [adds] is what a section of it puts on the ground, [flakes] how many are drawn. */
enum class Snow(val label: String, val adds: Int, val flakes: Int) { NONE("No snow", 0, 0), LIGHT("Light snow", 1, 70), HEAVY("Heavy snow", 2, 240) }

/**
 * Snow lying on the ground. [drag] is what is left of the speed of the dead wading through it, and [white] how much
 * of a picture's lower half it whitens until the plates have snow of their own.
 */
enum class Cover(val label: String, val drag: Float, val white: Float) {
    NONE("Bare ground", 1f, 0f), DUSTING("A dusting", 0.85f, 0.10f), COVERED("Deep snow", 0.7f, 0.22f);
    companion object {
        /** What a depth of 0..[Seasons.DEEPEST] looks like: anything is a dusting, [Seasons.DEEP] and up is covered. */
        fun of(depth: Int) = when { depth <= 0 -> NONE; depth < Seasons.DEEP -> DUSTING; else -> COVERED }
    }
}

/**
 * The part of the year it is. The year is [Seasons.YEAR] days and goes round: mild, turning cold, the snow stretch,
 * the thaw. Rain and fog belong to the mild parts ([wet], [fog] a day), cold snaps ([cold] a day) and snow ([snow] a
 * section) to the cold ones, and what lies melts [melt] steps on a night without snowfall or a cold snap. Outdoor
 * pictures take a wash of [tint] at [strength], more by day than by night ([wash]).
 */
enum class Season(val label: String, val days: Int, val tint: Int, val strength: Float, val cold: Float, val fog: Float, val snow: Float, val melt: Int, val wet: Boolean) {
    MILD("Mild", 10, 0xE0C080, 0.06f, 0f, 0.10f, 0f, 3, true),
    TURNING("Turning cold", 6, 0xB07840, 0.09f, 0.25f, 0.05f, 0.08f, 1, true),
    SNOW("Snow", 9, 0x9CC0F0, 0.12f, 0.40f, 0f, 0.18f, 1, false),
    THAW("Thaw", 5, 0x90B090, 0.07f, 0f, 0.20f, 0f, 2, true);

    /** The colour to lay over an outdoor picture at [hour], alpha first: the season's strength times the hour's share. */
    fun wash(hour: Hour): Int = ((strength * Seasons.LIGHT[hour.ordinal] * 255).toInt().coerceIn(0, 255) shl 24) or tint

    companion object {
        /** The season on [day] (the first day is 1). */
        fun of(day: Int): Season {
            var d = Math.floorMod(day - 1, Seasons.YEAR)
            for (s in values()) { if (d < s.days) return s; d -= s.days }
            return MILD
        }
    }
}

/** Whose marks they are. */
enum class Marks { OWN, STRANGER, DEAD, BLOOD }

/** How old a trail looks: fresh, a few hours old after a section, nearly gone after about a day or once snow has fallen on it. */
enum class Age(val label: String) { FRESH("fresh"), HOURS("a few hours old"), FADING("nearly gone") }

/**
 * Where marks lie. At the base that is an [area] of the camera world and the [cameras] (by number) that look at it:
 * the path from the front door to the street, or the street along the front. [ROAD] is away from the house, where no
 * camera looks.
 */
enum class Spot(val area: String?, val cameras: List<Int>) {
    DOOR("front", listOf(1, 3, 5)), STREET("front", listOf(3, 4, 5)), ROAD(null, emptyList())
}

/**
 * Marks in the snow: footprints of the household ([Marks.OWN]) or of somebody else, the drag-marks of the dead, or
 * blood. [sections] counts the sections of the day since they were made and [snowed] says snow has fallen on them
 * since; [age] follows from the two. [up] is the way the dead went along the street. [noted] is false while nobody
 * at the base knows who made them.
 */
class Trail(val kind: Marks, val spot: Spot, val up: Boolean = true, var noted: Boolean = true) {
    var sections = 0
        internal set
    var snowed = false
        internal set
    val age get() = when { snowed || sections >= Seasons.FADES -> Age.FADING; sections >= 1 -> Age.HOURS; else -> Age.FRESH }
    /** What somebody at the monitors would say of it. */
    fun read(): String = when (kind) {
        Marks.OWN -> "Your own tracks run from the door to the street, ${age.label}. Anybody can follow them."
        Marks.STRANGER -> if (spot == Spot.DOOR) "Footprints nobody here made come up the drive to the door and go away again, ${age.label}."
            else "Footprints nobody here made along the front of the house, ${age.label}."
        Marks.DEAD -> "Drag-marks in the snow, ${age.label}: the dead went ${if (up) "up" else "down"} the street."
        Marks.BLOOD -> if (spot == Spot.ROAD) "Blood on the snow, out on the road." else "Blood on the snow out front. Anybody passing will see it."
    }
}

/** What the snow at another house's door says of who is in it. */
enum class Prints(val line: String) {
    UNTOUCHED("The snow up to the door is untouched: nobody has gone in or out since it fell."),
    INSIDE("Fresh prints in the snow go in at the door, and none come out: somebody is inside."),
    BOTH("Prints in the snow go in and out at the door: whoever lives here comes and goes.");

    companion object {
        /**
         * Read from who is in the house: nobody leaves the snow untouched (the dead indoors do not go out); a
         * household not yet met of which only some of the [household] people are at home has been coming and going;
         * anybody else went in and stayed.
         */
        fun of(inside: Collection<Band>, houseId: Int, household: Int): Prints = when {
            inside.isEmpty() -> UNTOUCHED
            inside.any { it.houseId == houseId && it.met == 0 && it.members.size < household } -> BOTH
            else -> INSIDE
        }
        fun of(visit: HouseVisit): Prints = of(visit.bands, visit.house.id, visit.plan.household.people)
    }
}

/** The rules of snow: how it comes down, builds, melts and what it does to marks left in it. */
object Seasons {
    /** Days in the year: the lengths of the four seasons together. */
    val YEAR = Season.values().sumOf { it.days }
    /** How much of a season's tint shows in each section of the day: full in the morning, a tenth more in the afternoon, less after dark. */
    val LIGHT = floatArrayOf(1f, 1.1f, 0.8f, 0.6f)
    /** The depth from which the ground is covered, and the most that lies. */
    const val DEEP = 4
    const val DEEPEST = 6
    /** The chance snow keeps falling as it was from one section to the next, and that new snow is heavy. */
    const val STAYS = 0.4f
    const val HEAVY = 0.3f
    /** Sections after which a trail is nearly gone, and after which it is gone. */
    const val FADES = 4
    const val GONE = 8
    /** How much likelier a scout or a tail is while the household's own tracks lead to the door. */
    const val TRACKED = 1.5f
    /** Added to the chance of a clean break from the dead while snow lies. */
    const val SLOWED = 0.1f
    /** What blood on the snow adds to the neighbourhood's alarm when it is spilt, and each night it still shows. */
    const val BLOOD = 6
    const val BLOOD_NIGHT = 2
    /** What a night's chimney smoke adds to what is known of the base, and what a cold night without a fire takes off each companion's approval. */
    const val SMOKE = 2f
    const val UNHEATED = 2

    /** Whether snow falls this section: only in a season that has it and on a dry day, and inclined to go on as [before]. */
    fun fall(rnd: Random, season: Season, rain: Rain, before: Snow): Snow {
        if (season.snow <= 0f || rain != Rain.CLEAR) return Snow.NONE
        if (before != Snow.NONE && rnd.nextFloat() < STAYS) return before
        if (rnd.nextFloat() >= season.snow) return Snow.NONE
        return if (rnd.nextFloat() < HEAVY) Snow.HEAVY else Snow.LIGHT
    }
    /** The depth after a section of [snow] on [depth]. */
    fun settle(depth: Int, snow: Snow) = (depth + snow.adds).coerceIn(0, DEEPEST)
    /** The depth after a night: it melts by the season's step unless it [snowed] that day or the night was [cold]. */
    fun melt(depth: Int, season: Season, cold: Boolean, snowed: Boolean) = if (cold || snowed) depth else (depth - season.melt).coerceAtLeast(0)
    /**
     * A section has gone over [trails] with [fell] coming down and [cover] left on the ground. Heavy snow buries
     * them, light snow leaves them nearly gone and buries what already was, and bare ground keeps none. Footprints
     * and drag-marks also go on their own after [GONE] sections; blood stays until it is snowed over or melts.
     */
    fun weather(trails: MutableList<Trail>, fell: Snow, cover: Cover) {
        val it = trails.iterator()
        while (it.hasNext()) { val t = it.next(); t.sections++
            if (cover == Cover.NONE || fell == Snow.HEAVY || (fell == Snow.LIGHT && t.snowed) || (t.kind != Marks.BLOOD && t.sections >= GONE)) it.remove()
            else if (fell == Snow.LIGHT) t.snowed = true }
    }
}
