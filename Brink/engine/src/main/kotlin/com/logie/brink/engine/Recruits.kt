package com.logie.brink.engine

/** Where one of the [Recruits] can turn up: on the way to a house, inside one, or at the base's own door in the morning. */
enum class Where { ROAD, HOUSE, DOOR }

/**
 * One answer to somebody met: [needs] is a kind of thing that has to be handed over for it, [joins] brings them into
 * the party, [gone] means they are never seen again. Otherwise they may be met again in a few days. [hurt] comes off
 * the one in front, [leak] is added to what the neighbourhood knows of the base.
 */
class Offer(val label: String, val after: String, val joins: Boolean = false, val gone: Boolean = false,
            val needs: ItemKind? = null, val hurt: Int = 0, val leak: Float = 0f)

/** The meeting written for one of the five: from day [from] on, at [where], with [chance] each time the place comes up. */
class Recruit(val who: String, val from: Int, val where: Where, val chance: Float, val title: String,
              val lines: List<String>, val offers: List<Offer>)

/** The five who can join Leon, each through a meeting of their own. */
object Recruits {
    /** Days before somebody who was neither taken in nor lost can be met again. */
    const val WAIT = 2

    val all = listOf(
        Recruit("jill", 2, Where.HOUSE, 0.35f, "Behind the door", listOf(
            "Upstairs a door is jammed in its frame. Somebody on the other side stops moving when the floor creaks.",
            "\"The handle came off on this side. Two days ago. If you are going to rob the place, do it and let me out after.\""), listOf(
            Offer("Force the door", "It takes the shoulder, three times, and the whole street will have heard it. She comes out with a kitchen knife held low, looks at you, and puts it away. \"Jill. I can walk. Where are we going?\"", joins = true, hurt = 12, leak = 3f),
            Offer("Pass something under the door", "It is taken without a word. Then: \"Come back with a pry bar and I will owe you more than this.\"", needs = ItemKind.HEAL),
            Offer("Go back down, quietly", "She does not call after you. The next time this street comes up, that door is open and the room is empty.", gone = true))),
        Recruit("claire", 3, Where.ROAD, 0.3f, "On the road", listOf(
            "A young woman is pushing a bicycle with a flat front tyre down the middle of the street, which nobody does any more.",
            "\"I am looking for my brother. Tall, red jacket. I have not eaten since the day before yesterday, so if you mean to lie to me, be quick about it.\""), listOf(
            Offer("Share what you have", "She eats standing up, watching the windows. \"Claire. I learn fast and I do not need much. He would have come this way; I can look from wherever you are.\"", joins = true, needs = ItemKind.HEAL),
            Offer("Send her down the wrong street", "She thanks you and goes where you pointed. You do not see her again.", gone = true),
            Offer("Keep walking", "She does not follow. She does watch which way you go, for a long time.", leak = 4f))),
        Recruit("brad", 4, Where.DOOR, 0.4f, "At the door", listOf(
            "Knocking, at first light: three, then a wait, then three. A man in half a uniform is holding his forearm closed with the other hand.",
            "\"I saw smoke from here two nights back. I am not armed. I can stand a watch, I can carry, and I am going to pass out on your step in about a minute.\""), listOf(
            Offer("Bring him in and dress the arm", "He says nothing while it is cleaned, and afterwards sleeps eleven hours. \"Brad. Tell me where you want me.\"", joins = true, needs = ItemKind.HEAL),
            Offer("Talk through the door", "He sits down against the wall outside to wait. By noon he has gone, and anybody watching the street has seen which door he waited at.", leak = 5f),
            Offer("Tell him to move on", "He nods as if he expected it. He knows this door now, and whoever finds him will hear about it.", gone = true, leak = 8f))),
        Recruit("ben", 2, Where.HOUSE, 0.3f, "In the kitchen", listOf(
            "A very big man is sitting on a kitchen floor with a chair leg across his knees. What he used it on is by the back door.",
            "He comes up swinging before he has seen that you are alive, then stands there breathing. \"Sorry. Sorry. She was my neighbour.\""), listOf(
            Offer("\"You can come with me\"", "He looks at the back door, then gets his coat. \"Ben. I am not clever, but I do not get tired.\" Your arm will be the colour of that chair leg for a week.", joins = true, hurt = 10),
            Offer("Leave him something and go", "He holds it without looking at it. \"I will be here. I have not got anywhere.\"", needs = ItemKind.HEAL),
            Offer("Back out of the room", "He sits down again where he was.", hurt = 10))),
        Recruit("briefcase_woman", 5, Where.ROAD, 0.3f, "The parked car", listOf(
            "A woman in an office coat is sitting in a parked car with a briefcase on her knees and a notebook open on the wheel.",
            "\"Vera. I have nine houses in here: who is in them, how many, when they go out. Yours is the fourth. I would sooner be inside it than writing about it.\""), listOf(
            Offer("Take her in", "She closes the notebook and gives it to you. \"Then this is yours. Burn the fourth page.\"", joins = true),
            Offer("Pay for the page", "She tears it out and hands it over. \"That keeps me quiet. It does not keep me fed. I will ask again.\"", needs = ItemKind.HEAL),
            Offer("Walk away", "\"As you like.\" She writes something down as you go.", leak = 10f))))

    fun of(id: String) = all.firstOrNull { it.who == id }
}
