package com.logie.brink.engine

import kotlin.random.Random

/** The weather, a day at a time: [tint] is how much of the grey-blue goes over a picture, [streaks] how much rain is drawn. */
enum class Rain(val label: String, val tint: Float, val streaks: Int) {
    CLEAR("Clear", 0f, 0), DRIZZLE("Drizzle", 0.10f, 60), RAIN("Rain", 0.20f, 160), STORM("Storm", 0.32f, 300)
}

/** How many of the dead are about outside, a section of the day at a time. */
enum class Dead(val label: String, val omen: String) {
    QUIET("Almost nothing moving", "A good day to be out."), FEW("A few about", "An ordinary day."),
    MANY("A lot of them", "A bad day to be out."), SWARM("The street is full", "Stay in if you can.")
}

/**
 * What it is like outside right now, as the cameras show it. The dead on the street are the omen: a quiet street is a
 * lucky day ([luck] 1) and a full one an unlucky one (-1 or -2). Rain keeps people off the road and in their houses,
 * and from [Rain.RAIN] up a trip takes two sections of the day. [raiders] are an armed group passing through, putting
 * down what they meet: anybody who goes out while they are about is likelier to be followed home. Snow is two things:
 * what is coming down this section ([snow]) and what lies ([cover]); heavy snowfall or deep cover makes a trip two
 * sections as rain does, and lying snow slows the dead and keeps the marks of whoever crosses it.
 */
class Outlook(val rain: Rain, val dead: Dead, val raiders: Boolean,
              /** Fog: the cameras show next to nothing, and nobody out there sees much either. */
              val fog: Boolean = false,
              /** A cold snap: everybody eats more and nothing mends. */
              val cold: Boolean = false,
              /** A herd is crossing: the street is full whatever else, and any trip goes through it. */
              val herd: Boolean = false,
              /** One of the dead out there is worse than the rest, and will be met by whoever goes out. */
              val special: Boolean = false,
              /** Snow falling this section, and snow lying on the ground. */
              val snow: Snow = Snow.NONE, val cover: Cover = Cover.NONE,
              /** The part of the year: it colours every outdoor picture. */
              val season: Season = Season.MILD) {
    /** Cold enough that the base wants a fire tonight: a cold snap, or snow falling or lying. */
    val chill get() = cold || snow != Snow.NONE || cover != Cover.NONE
    /** How easily somebody out in it is seen by others, as a share of the usual. */
    val seen get() = if (fog) 0.5f else 1f
    val luck get() = if (herd) -3 else 1 - dead.ordinal
    /** Sections of the day a trip takes. */
    val sections get() = if (rain.ordinal >= Rain.RAIN.ordinal || snow == Snow.HEAVY || cover == Cover.COVERED) 2 else 1
    /** The crowd on the cameras, as a share of the usual. */
    val crowd get() = if (herd) 3f else floatArrayOf(0.35f, 0.8f, 1.4f, 2f)[dead.ordinal]
    /** People met on the road, as a share of the usual. */
    val road get() = floatArrayOf(1f, 0.8f, 0.5f, 0.2f)[rain.ordinal]
    /** Added to the chance of each member of a household being at home. */
    val home get() = floatArrayOf(0f, 0.05f, 0.15f, 0.25f)[rain.ordinal]
    /** What somebody watching the cameras would say of it. */
    fun read(vague: Boolean = false, scanner: Boolean = false): List<String> = if (fog) listOf("Fog. Nothing of the street can be made out, and nobody out there will see much either.") else listOfNotNull(
        if (vague) "Too dark to count. Something is moving out there." else "${dead.label}. ${dead.omen}",
        if (herd) "A herd is crossing the neighbourhood. Any trip now goes through it." else null,
        if (special && scanner) "One of them is not like the others. Whoever goes out will meet it." else null,
        if (cold) "Hard cold. Everybody will eat more tonight, and without a fire nothing will mend." else null,
        when (snow) { Snow.NONE -> null; Snow.LIGHT -> "Light snow falling. It will blur any tracks out there."
            Snow.HEAVY -> "Heavy snow. A trip will take two sections, and every track out there is being buried." },
        when (cover) { Cover.NONE -> null; Cover.DUSTING -> "A dusting of snow on the ground. Whoever crosses it leaves tracks."
            Cover.COVERED -> "Deep snow. A trip will take two sections; the dead are slow in it, and whoever crosses it leaves tracks." },
        when (rain) { Rain.CLEAR -> null; Rain.DRIZZLE -> "Drizzle. Fewer people on the road."
            Rain.RAIN -> "Rain. Few on the road, more at home; a trip will take two sections."
            Rain.STORM -> "Storm. Hardly anybody on the road, most at home; a trip will take two sections." },
        if (raiders && !vague) "Armed people are working their way along the street. Going out now risks being followed home." else null)

    companion object {
        /** Each section's chance of an armed group passing, in clear weather. */
        const val RAIDERS = 0.12f
        /** How much likelier a raid by strangers is the night after going out under their eyes. */
        const val FOLLOWED = 1.5f
        /** A section's chance of something worse among the dead, and a day's of a herd setting out (it takes three sections to pass). */
        const val SPECIAL = 0.1f
        const val HERD = 0.05f
        const val HERD_SECTIONS = 3
        val calm = Outlook(Rain.CLEAR, Dead.FEW, false)
        /** The weather of a day: mostly clear, and tending to stay as it was the day before. */
        fun weather(rnd: Random, before: Rain): Rain {
            if (rnd.nextFloat() < 0.4f) return before
            val v = rnd.nextFloat()
            return when { v < 0.55f -> Rain.CLEAR; v < 0.75f -> Rain.DRIZZLE; v < 0.92f -> Rain.RAIN; else -> Rain.STORM }
        }
        /** A section of the day under [rain]: more of the dead at night, fewer armed people in the wet. */
        fun section(rnd: Random, rain: Rain, hour: Hour, fog: Boolean = false, cold: Boolean = false, drawn: Boolean = false, herd: Boolean = false,
                    snow: Snow = Snow.NONE, cover: Cover = Cover.NONE, season: Season = Season.MILD): Outlook {
            if (herd) return Outlook(rain, Dead.SWARM, false, fog, cold, true, rnd.nextFloat() < SPECIAL * 2f, snow, cover, season)
            val v = rnd.nextFloat() - (if (hour.ordinal >= Hour.NIGHT.ordinal) 0.2f else 0f) - if (drawn) 0.3f else 0f
            val dead = when { v < 0.1f -> Dead.SWARM; v < 0.35f -> Dead.MANY; v < 0.75f -> Dead.FEW; else -> Dead.QUIET }
            val o = Outlook(rain, dead, false)
            return Outlook(rain, dead, rnd.nextFloat() < RAIDERS * o.road, fog, cold, false, rnd.nextFloat() < SPECIAL, snow, cover, season)
        }
    }
}
