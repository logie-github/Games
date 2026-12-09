package com.logie.brink.engine

/**
 * One card of the tutorial: a [title] and a few plain sentences ([body]). The [opening] ones are shown in order the
 * first time the base is on screen; each of the others is shown once, the first time what it is about is met. All of
 * them can be read again from Camp > Help. [key] is the name the card is remembered under.
 */
enum class Topic(val title: String, val body: String, val opening: Boolean = false) {
    LEON("Alone", "You are Leon, and you are alone in this house. It is the only safe place you have. What is in the stash is " +
        "all there is until you go out and bring more home.", true),
    DAY("The day", "A day has four sections: morning, afternoon, night and midnight. A trip out, building, cooking, mending, " +
        "treating wounds and a nap each take one. Talking, moving things and handing out jobs take none. At midnight only " +
        "sleep is left.", true),
    CAMERAS("The cameras", "CAMERAS shows the street. Read it before you go out: how many of the dead are about, what the " +
        "weather is doing, and whether armed people are passing. A full street is a bad day for a trip.", true),
    SECRECY("Being known", "People who learn where the house is can come for it. Every household you talk to, give to or let " +
        "walk away knows a little more. What you do to people is held against you only when it is witnessed: somebody " +
        "lives to tell it, or a shot is heard.", true),
    DEATH("The dead stay dead", "Whoever falls is gone for good. What they carried stays in the house where they fell until " +
        "somebody goes back for it. With nobody left, the run is over.", true),

    TRIP("Going out", "Pick who goes, and move things between the bag and the stash. A trip takes a section of the day, and " +
        "two in rain or a storm. The road is walked in stretches, and the dead may be waiting at the end of any of them, " +
        "more often after dark."),
    FIGHT("A fight", "Everybody has a gauge and acts when it is full. Tap one of them to attack: a marker crosses a bar, and a " +
        "tap stops it. In the green the blow lands as rolled, in the gold harder, and outside the zone at half. Defend, " +
        "Item and Run are the other commands."),
    PEOPLE("The living", "People can be talked to, shared with, taken in, threatened, attacked or left. The bar shows how they " +
        "feel about you. When they came up to you the choice is on a clock, and it is theirs to settle when it runs out. " +
        "Talking and sharing also tell them something of where you live."),
    SLEEP("Night", "Sleep ends the day. Everybody rests and eats food from the stash, and goes hungry and weaker when it is short. " +
        "The night is also when people come to the door. A night that starts at midnight heals half as much."),
    RAID("A raid", "People who know where the house is have come for what is in it, food and ammunition first. You can " +
        "fight, hide, surrender or pay them off. If they get in they take a share of the stash, may hurt or take people, " +
        "and force the barricades, which count for less until mended with a part."),
    WOUND("Wounds", "A fight won while badly hurt can leave a wound: a sprain, a torn arm, a cracked rib, a knock to the head. " +
        "It takes points off one stat for some days. Camp > Work > Treat wounds shortens that, for a healing item and a " +
        "section of the day."),
    BITE("A bite", "Somebody has been bitten, and the bitten have two days. Camp > Work > Take off costs a section and a " +
        "healing item, and takes the hand or foot for good. Nobody at the base thinks better of things after it. Bites are " +
        "much rarer with a weapon in the hand."),
    LURKER("Somebody out front", "Somebody is watching the house, and the front cameras show them. Tap them there to go out: " +
        "warn them off, attack, or go back in. A scout left alone makes a raid likely on the nights after. Somebody who " +
        "followed you home leaves knowing more of the house."),
    RAIN("Rain", "Wet weather keeps people off the road and in their houses. In rain or a storm a trip takes two sections of " +
        "the day instead of one. Weather tends to stay as it was the day before."),
    FOG("Fog", "The cameras show nothing in fog and give no reading, so a trip is a guess. Nobody out there sees much either: " +
        "you are less likely to be seen leaving or followed home."),
    COLD("A cold snap", "A hard cold has come down. The household needs half again as many meals tonight, and wounds do not mend."),
    COMPANION("Company", "You are no longer alone. Each of the others has a view of right and wrong and judges what you do to " +
        "people. When approval falls low they say so; lower still, they leave in the night with things from the stash. " +
        "Camp > People shows where each one stands."),
    FENCE("The fence", "The dead are leaning on the fence. It gets worse each section the street is busy and eases when the " +
        "street is quiet. If it goes over, the yard is open to them. Camp > Work > Brace the fence costs a part and a " +
        "section and clears it.");

    val key get() = name.lowercase()

    companion object {
        /** The opening sequence, in the order it is shown. */
        val openers get() = values().filter { it.opening }
        /** The cards that what is going on at the base right now in [g] calls for, whether or not they were seen before. */
        fun due(g: Game): List<Topic> {
            val o = g.outlook
            return listOfNotNull(
                COMPANION.takeIf { g.party.size > 1 },
                BITE.takeIf { g.bitten != null },
                WOUND.takeIf { g.party.any { it.wounds.isNotEmpty() } },
                LURKER.takeIf { g.lurker == Game.Lurk.SCOUT || g.lurker == Game.Lurk.TAIL },
                FOG.takeIf { o.fog },
                RAIN.takeIf { o.rain != Rain.CLEAR },
                COLD.takeIf { o.cold },
                FENCE.takeIf { g.camp.pile > 0 },
                SLEEP.takeIf { g.camp.hour.ordinal >= Hour.NIGHT.ordinal })
        }
    }
}

/** Where somebody stands between right and wrong, as a word for the People screen. */
object Standing {
    fun word(align: Int): String = when {
        align >= 50 -> "Upright"; align >= 15 -> "Decent"; align > -15 -> "Neutral"; align > -50 -> "Self-serving"; else -> "Ruthless"
    }
    /** How somebody who lives with the player takes how things are run, from their approval. */
    fun mood(approval: Int): String = when {
        approval <= Morals.LEAVES -> "About to leave"; approval <= Morals.SOUR -> "Unhappy"; approval < 75 -> "Steady"; else -> "Loyal"
    }
}
