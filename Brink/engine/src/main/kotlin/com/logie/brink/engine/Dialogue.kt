package com.logie.brink.engine

import kotlin.random.Random

/** What survivors say when met. One line is picked for the moment; the lists are meant to be added to. */
object Dialogue {
    /** People at home, or unsure of the player. */
    val wary = listOf(
        "Hey! You aren't supposed to be here.",
        "Please, don't hurt us!",
        "Stay back. I mean it.",
        "This is our house. Get out.",
        "We don't have anything. Just go.",
        "Who are you? How did you get in?",
        "Don't come any closer.",
        "Are you bitten? Show me your arms.",
        "Take what you want, just leave the kids alone.",
        "I thought everyone on this street was dead.",
        "Keep your voice down. They hear everything.",
        "Is it only you? Is anyone else out there?",
        "We've been quiet for weeks. Don't ruin it.",
        "Put the knife down and we can talk.",
        "I'm not afraid to use this.",
        "You're alive. You're actually alive.",
        "Did you close the door behind you? Did you?",
        "There's nothing left in here worth dying for.",
        "One more step and I swing.",
        "We just want to be left alone.",
    )
    /** People the player has been good to. */
    val friendly = listOf(
        "It's you! Thank God, a friendly face.",
        "We wondered if you'd made it.",
        "You let us walk. We haven't forgotten.",
        "Easy, everyone. This one is all right.",
        "Good to see you still breathing.",
        "Sit a minute. We have a little to spare.",
        "The kids still talk about you.",
        "We owe you. Take something for the road.",
        "Careful out there. The street is worse at night.",
        "If you ever need a door opened, knock twice.",
    )
    /** People who came back with a score to settle. */
    val hostile = listOf(
        "Remember us? We remember you.",
        "You should have finished it when you had the chance.",
        "Not so brave now, are you?",
        "We want what you took. All of it.",
        "Nobody walks away this time.",
        "We found better than kitchen knives.",
        "You made us beg. Your turn.",
        "This street is ours now.",
        "Hand over the bag and maybe you keep your teeth.",
        "I told them you'd be here.",
    )
    /** After being given something, or let go. */
    val thanks = listOf(
        "Thank you. You don't know what this means.",
        "Bless you. We won't forget this.",
        "I didn't think there were people like you left.",
        "Here. It isn't much, but take it.",
        "We'll be gone by morning. Thank you.",
    )
    /** Slipping out past the player, nothing given. */
    val parting = listOf(
        "We're going. Don't follow us.",
        "Come on. Move. Before they change their mind.",
        "You won't see us again.",
        "Just... stay there until we're out.",
        "Fine. We're leaving. Keep it.",
    )
    val all get() = wary + friendly + hostile + thanks + parting

    fun greeting(mood: Mood, rnd: Random = Random.Default) = when (mood) { Mood.WARY -> wary; Mood.FRIENDLY -> friendly; Mood.HOSTILE -> hostile }.random(rnd)
}
