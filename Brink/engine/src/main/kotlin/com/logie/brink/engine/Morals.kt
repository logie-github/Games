package com.logie.brink.engine

/** Something done to other people that those who live with you have an opinion of: [weight] below zero is cruelty. */
enum class Deed(val weight: Int) {
    KILL(-15), KILL_HOSTILE(-2), DEGRADE(-12), ROB(-8), CAPTURE(-6), ABANDON(-4), THREATEN(-3),
    RELEASE(4), SHELTER(4), GIVE(5), HELP(6)
}

/** A hand or a foot, lost to stop a bite: what it costs for good. */
enum class Limb(val label: String, val costs: Map<Stat, Int>) {
    HAND("left hand", mapOf(Stat.STRENGTH to 3, Stat.AGILITY to 1)), FOOT("left foot", mapOf(Stat.AGILITY to 3, Stat.STAMINA to 1))
}

/**
 * Where each of the six stands to begin with, from -100 (out for themselves) to 100 (will not see anybody wronged).
 * Brad and Vera never move; the others drift toward whatever they watch being done. Somebody approves of what agrees
 * with where they stand and holds the rest against whoever leads.
 */
object Morals {
    val start = mapOf("leon" to 0, "jill" to 30, "claire" to 30, "brad" to 70, "ben" to 0, "briefcase_woman" to -70)
    val fixed = setOf("brad", "briefcase_woman")
    /** How much of a deed's weight is felt by somebody fully of one mind or the other, and how far it moves the rest. */
    const val FELT = 0.6f
    const val DRIFT = 0.3f
    /** Approval starts here; at [LEAVES] or under they go in the night, and at [SOUR] they say so first. */
    const val APPROVAL = 50
    const val SOUR = 25
    const val LEAVES = 10
    /** A bite kills in this many days unless the limb comes off; the chance of one from a fight that drew blood, with
     *  nothing in the hand and with a weapon. */
    const val BITE_DAYS = 2
    const val BITE_BARE = 0.08f
    const val BITE_ARMED = 0.025f
    /** What losing a limb takes off everybody's opinion of how things are going, and off the one who lost it. */
    const val SHOCK = 8
    const val CUT = 30
}
