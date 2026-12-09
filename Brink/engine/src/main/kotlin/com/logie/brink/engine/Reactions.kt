package com.logie.brink.engine

/**
 * What the others say about what whoever leads has just done. A line is keyed by the deed and by which way the one
 * speaking leans: somebody whose approval went up speaks for it, somebody whose approval went down against it, and
 * somebody unmoved says nothing. Only those who saw it speak (whoever is along on a trip; everybody when it happens
 * at the base); the rest hear of it and only approve or disapprove. Somebody on the way to leaving says so in
 * three steps before they go.
 */
object Reactions {
    /** Approval at or under which the bag is packed, and at or under which they give their last warning; they keep
     *  apart from [Morals.SOUR] and go at [Morals.LEAVES]. */
    const val PACKED = 18
    const val LAST = 13

    private val against = mapOf(
        Deed.KILL to listOf("They were not coming at us.", "An hour ago that was a person.", "You did not have to. You know you did not have to."),
        Deed.KILL_HOSTILE to listOf("It was them or us. I still do not have to like it.", "They chose it. It is still a body on a floor."),
        Deed.DEGRADE to listOf("There was no need for that. None.", "You wanted to do that. I watched you want to."),
        Deed.ROB to listOf("That was all they had.", "We are thieves, then. Say it out loud."),
        Deed.CAPTURE to listOf("People are not stock.", "We lock people up now. I want it said that I was against it."),
        Deed.ABANDON to listOf("We could have done something.", "We walked past. I will be thinking about that tonight."),
        Deed.THREATEN to listOf("They were frightened enough already.", "Put it away. They had done nothing."),
        Deed.RELEASE to listOf("They know our faces now. That was a mistake.", "Loose ends talk."),
        Deed.SHELTER to listOf("More mouths. Count the stash before you do that again.", "Every one of them knows where we sleep now."),
        Deed.GIVE to listOf("That came out of our share.", "Kind. And when we are short, who gives to us?"),
        Deed.HELP to listOf("Charity gets people killed.", "That was time and blood we will not get back."))
    private val pro = mapOf(
        Deed.KILL to listOf("Dead people do not follow anybody home.", "Good. Nobody left to say which way we went."),
        Deed.KILL_HOSTILE to listOf("They came looking for it.", "Quick and finished. Good."),
        Deed.DEGRADE to listOf("They will remember who they are dealing with.", "Fear is cheaper than bullets."),
        Deed.ROB to listOf("We need it more than they do.", "It was going to be somebody. Better us."),
        Deed.CAPTURE to listOf("More hands. Keep them fed and they will work.", "Useful. Watch them at night."),
        Deed.ABANDON to listOf("Not our problem. Good.", "You cannot carry everybody. Glad you know it."),
        Deed.THREATEN to listOf("Short and clear. It works.", "They understood you. That is all it takes."),
        Deed.RELEASE to listOf("Good. Let them go.", "That was right. They had done nothing to us."),
        Deed.SHELTER to listOf("There is room. There is always room.", "Good. A house with people in it holds."),
        Deed.GIVE to listOf("That was right.", "We could spare it. I am glad you saw that."),
        Deed.HELP to listOf("I would have done the same.", "That is the first thing in days I am proud of."))

    /** How much [p]'s approval moves for [d], before anything else that bears on it. */
    fun felt(p: Player, d: Deed): Int = Math.round(d.weight * p.align / 100f * Morals.FELT)

    /** The words for [d] from somebody whose approval moved [by]; [n] varies which of the lines it is. */
    fun line(p: Player, d: Deed, by: Int, n: Int = 0): String? {
        val lines = (if (by > 0) pro else if (by < 0) against else return null)[d] ?: return null
        return lines[Math.floorMod(p.growth.id.hashCode() + n, lines.size)]
    }

    /** The notice for [p] after [d] moved their approval [by]: their own words when they [saw] it, otherwise only
     *  that they approve or do not (and nothing for a small matter). */
    fun said(p: Player, d: Deed, by: Int, saw: Boolean, n: Int = 0): String? = when {
        saw && by != 0 -> line(p, d, by, n)?.let { "${p.growth.name}: “$it”" }
        by >= 2 -> "${p.growth.name} approves."
        by <= -2 -> "${p.growth.name} disapproves."
        else -> null
    }

    /** How far along the way out somebody at [approval] is: 0 not at all, 1 keeping apart, 2 packed, 3 has said so. */
    fun stage(approval: Int) = when { approval <= LAST -> 3; approval <= PACKED -> 2; approval <= Morals.SOUR -> 1; else -> 0 }

    /** The warnings given as [p]'s approval falls from [was] to [now]: one for each step crossed. */
    fun crossed(p: Player, was: Int, now: Int): List<String> = (stage(was) + 1..stage(now)).map { warning(p, it) }

    private fun warning(p: Player, stage: Int) = when (stage) {
        1 -> "${p.growth.name} has started keeping to the other side of the room. Much more of this and they will go."
        2 -> "${p.growth.name}'s bag is packed and standing by the back door. Nobody has mentioned it."
        else -> "${p.growth.name} says it to your face: “One more like that and I am gone. I will not say it twice.”"
    }

    /** A line for the People screen about where [p] stands on leaving, if anywhere. */
    fun note(p: Player): String? = when (stage(p.approval)) {
        1 -> "Keeps to the other side of the room."; 2 -> "Bag packed, by the back door."; 3 -> "Has said they will go."; else -> null
    }
}
