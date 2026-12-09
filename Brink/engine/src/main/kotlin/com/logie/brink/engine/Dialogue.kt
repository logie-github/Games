package com.logie.brink.engine

import kotlin.random.Random

/** Something a survivor says. [kids] lines are only for families with children there, [many] for more than one
 *  person, [knife] for when the player has a blade in hand. */
class Line(val text: String, val kids: Boolean = false, val many: Boolean = false, val knife: Boolean = false)

/** What survivors say when met. One line that fits the family is picked for the moment; the lists are meant to be added to. */
object Dialogue {
    /** People at home, or unsure of the player. */
    val wary = listOf(
        Line("Hey! You aren't supposed to be here."),
        Line("Please, don't hurt us!", many = true),
        Line("Please, don't hurt me!"),
        Line("Stay back. I mean it."),
        Line("This is our house. Get out.", many = true),
        Line("We don't have anything. Just go.", many = true),
        Line("Who are you? How did you get in?"),
        Line("Don't come any closer."),
        Line("Are you bitten? Show me your arms."),
        Line("Take what you want, just leave the kids alone.", kids = true),
        Line("I thought everyone on this street was dead."),
        Line("Keep your voice down. They hear everything."),
        Line("Is it only you? Is anyone else out there?"),
        Line("We've been quiet for weeks. Don't ruin it.", many = true),
        Line("Put the knife down and we can talk.", knife = true),
        Line("I'm not afraid to use this."),
        Line("You're alive. You're actually alive."),
        Line("Did you close the door behind you? Did you?"),
        Line("There's nothing left in here worth dying for."),
        Line("One more step and I swing."),
        Line("We just want to be left alone.", many = true),
    )
    /** People the player has been good to. */
    val friendly = listOf(
        Line("It's you! Thank God, a friendly face."),
        Line("We wondered if you'd made it.", many = true),
        Line("You let us walk. We haven't forgotten.", many = true),
        Line("Easy, everyone. This one is all right.", many = true),
        Line("Good to see you still breathing."),
        Line("Sit a minute. I have a little to spare."),
        Line("The kids still talk about you.", kids = true),
        Line("I owe you. Take something for the road."),
        Line("Careful out there. The street is worse at night."),
        Line("If you ever need a door opened, knock twice."),
    )
    /** People who came back with a score to settle. */
    val hostile = listOf(
        Line("Remember us? We remember you.", many = true),
        Line("Remember me? I remember you."),
        Line("You should have finished it when you had the chance."),
        Line("Not so brave now, are you?"),
        Line("I want what you took. All of it."),
        Line("Nobody walks away this time."),
        Line("I found better than a kitchen knife."),
        Line("You made us beg. Your turn.", many = true),
        Line("This street is ours now.", many = true),
        Line("Hand over the bag and maybe you keep your teeth."),
    )
    /** After being given something, or let go. */
    val thanks = listOf(
        Line("Thank you. You don't know what this means."),
        Line("Bless you. I won't forget this."),
        Line("I didn't think there were people like you left."),
        Line("Here. It isn't much, but take it."),
        Line("The kids will eat tonight. Thank you.", kids = true),
    )
    /** Slipping out past the player, nothing given. */
    val parting = listOf(
        Line("We're going. Don't follow us.", many = true),
        Line("Come on. Move. Before they change their mind.", many = true),
        Line("You won't see me again."),
        Line("Just... stay there until I'm out."),
        Line("Fine. Keep it. Keep all of it."),
    )
    /** Robbed, threatened, or beaten down. */
    val broken = listOf(
        Line("How dare you."),
        Line("That was all we had.", many = true),
        Line("You're worse than the things outside."),
        Line("Not in front of the children. Please.", kids = true),
        Line("All right! All right. Take it."),
    )
    /** After Exploit. Nothing here says what was done. Lines in brackets are not spoken: they are shown as they are. */
    val exploited = listOf(
        Line("How dare you."),
        Line("You're worse than the things outside."),
        Line("Just go. Please, just go."),
        Line("[Sobbing.]"),
        Line("[Crying, without a word.]"),
        Line("[They will not look at you.]", many = true),
    )
    /** Asked to come to the base. */
    val joining = listOf(
        Line("A real door that locks? Lead the way."),
        Line("We'll pull our weight. You'll see.", many = true),
        Line("The kids could use walls like that.", kids = true),
    )
    val refusing = listOf(
        Line("I hardly know you."),
        Line("Not yet. Maybe when we know you better.", many = true),
    )
    val all get() = wary + friendly + hostile + thanks + parting + broken + exploited + joining + refusing

    /** A line from [lines] that fits [band] (no talk of children when none are there, no "we" from someone alone). */
    fun pick(lines: List<Line>, band: Band, knife: Boolean = false, rnd: Random = Random.Default): String =
        lines.filter { (!it.kids || band.kids.isNotEmpty()) && (!it.many || band.members.size > 1) && (!it.knife || knife) }.ifEmpty { lines.filter { !it.kids && !it.knife } }.random(rnd).text

    /** People met before, by how things stand with them now. */
    val againWary = listOf(Line("You again."), Line("Back already? We have even less now.", many = true), Line("I told you last time. Keep your distance."),
        Line("Same rules as before. Hands where I can see them."), Line("You keep turning up."))
    val againFriendly = listOf(Line("Good to see you."), Line("There you are. We were hoping you'd come by.", many = true), Line("Still in one piece, then."),
        Line("Come in, come in. Quietly."), Line("The kids heard your step before I did.", kids = true))
    val againHostile = listOf(Line("Stay back. We know what you did.", many = true), Line("You've got nerve coming back here."), Line("Not one more step. Not after last time."),
        Line("I knew you'd be back. I've been waiting."))
    /** Strangers who have heard of the player: what is said of them has got here first. */
    val heardBad = listOf(Line("I know who you are. People talk."), Line("You're the one they warned us about.", many = true), Line("We heard what happens to people who meet you."))
    val heardGood = listOf(Line("You're the one from the house up the road. They say you're fair."), Line("We heard about you. Heard good things.", many = true), Line("Somebody said you'd help. Is that true?"))

    /** What they open with: those met before remember how it went; strangers may have heard of the player ([reputation]). */
    fun greeting(band: Band, knife: Boolean = false, rnd: Random = Random.Default, reputation: Int = 50) =
        pick(when {
            band.met > 0 -> when (band.mood) { Mood.WARY -> againWary; Mood.FRIENDLY -> againFriendly; Mood.HOSTILE -> againHostile }
            band.mood == Mood.WARY && reputation <= HEARD_BAD && rnd.nextFloat() < 0.6f -> heardBad
            band.mood == Mood.WARY && reputation >= HEARD_GOOD && rnd.nextFloat() < 0.6f -> heardGood
            else -> when (band.mood) { Mood.WARY -> wary; Mood.FRIENDLY -> friendly; Mood.HOSTILE -> hostile }
        }, band, knife, rnd)
    const val HEARD_BAD = 30
    const val HEARD_GOOD = 70
}
