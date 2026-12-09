package com.logie.brink.engine

/** What can be asked of somebody who has come to the front of the base. */
enum class Ask(val label: String) { WHO("Who are you?"), SENT("Who sent you?"), WANT("What do you want?") }

/**
 * Talk with whoever is standing out front ([Game.Lurk]) before anything is done about them. The answers follow the
 * rules of [Talk]: people lie for a reason and never at random.
 *
 * - **A scout** comes for whoever raids ([sender]) and means harm ([Motive.HOSTILE]): he lies about all three.
 * - **A tail** is the same, except one time in four (by the day and the section) it is a Carrier who followed a full
 *   bag to see whether its owner trades; a Carrier tells the truth.
 * - **The wounded** have no reason to lie and tell the truth.
 * - **Refugees** answer as any household would ([Talk.motive]): predators lie, the frightened say more are coming,
 *   the rest say what is so, and what they want is what they would ask for ([want]).
 *
 * How dangerous the party looks ([presence]) against the nerve of the one out there ([nerve]) decides what talk can
 * do. A point short of their nerve, a scout or tail answers straight ([straight]): asked who sent him, he names the
 * faction, and the next raid by strangers is expected ([Factions.warned]). At their nerve they can be talked down
 * ([talkDown]): they go and report nothing, with no deed done and nobody hurt. Every question put to the wounded or
 * to refugees warms them a little ([WARMED]), which counts for how they behave if they are taken in.
 *
 * Nothing is kept here: who sent them follows from the day, the section and the standings.
 */
object Doorstep {
    /** What each question is worth with people who are not there to do harm, and the most talk alone can do. */
    const val WARMED = 10
    const val WARMEST = 30
    /** What a scout who does not come back costs with those who sent him. */
    const val SCOUT_LOST = 5

    /** The faction behind a scout or a tail; null for anybody else. */
    fun sender(game: Game, who: Game.Lurk): Faction? = when (who) {
        Game.Lurk.SCOUT -> game.factions.raider(game.camp.day)
        Game.Lurk.TAIL -> if (Math.floorMod(game.camp.day * 7 + game.camp.hour.ordinal, 4) == 0 && !game.factions.hostile(Faction.CARRIERS)) Faction.CARRIERS else game.factions.raider(game.camp.day)
        else -> null
    }

    /** Why the one out front would lie, if they would. */
    fun motive(game: Game, who: Game.Lurk, band: Band? = null): Motive? = when (who) {
        Game.Lurk.SCOUT -> Motive.HOSTILE
        Game.Lurk.TAIL -> if (sender(game, who) == Faction.CARRIERS) null else Motive.HOSTILE
        Game.Lurk.WOUNDED -> null
        Game.Lurk.REFUGEES -> band?.let { Talk.motive(it, game.neighborhood.bands, game.camp.day) }
    }

    /** How dangerous the party looks from the kerb: a blade 1 or a gun 2, one more with somebody along, for a
     *  frightening manner and for a leader who reads people; and with those who sent them, one for standing no worse
     *  than neutral and two for friendly. */
    fun presence(game: Game, who: Game.Lurk): Int { val hand = game.inventory.equipped; val p = game.player
        val f = sender(game, who)
        return (if (hand?.kind != ItemKind.WEAPON) 0 else if (Items.gun(hand) != null) 2 else 1) + (if (game.companion?.let { it.health > 0 } == true) 1 else 0) +
            (if (p.has(Perk.INTIMIDATE)) 1 else 0) + (if (Talk.reads(p)) 1 else 0) +
            (if (f == null) 0 else if (game.factions.friendly(f)) 2 else if (game.factions.of(f) >= Stance.NEUTRAL.from) 1 else 0) }
    /** What it takes to move them: a scout 3 and a tail 2, one more for the Wardens' own; a Carrier nothing. */
    fun nerve(game: Game, who: Game.Lurk): Int = when (sender(game, who)) {
        null, Faction.CARRIERS -> 0
        Faction.WARDENS -> if (who == Game.Lurk.SCOUT) 4 else 3
        else -> if (who == Game.Lurk.SCOUT) 3 else 2
    }
    /** Whether a scout or tail gives up lying. */
    fun straight(game: Game, who: Game.Lurk) = presence(game, who) >= nerve(game, who) - 1
    fun canTalkDown(game: Game, who: Game.Lurk) = (who == Game.Lurk.SCOUT || who == Game.Lurk.TAIL) && presence(game, who) >= nerve(game, who)

    /**
     * Tells a scout or a tail to go and say nothing. True when it takes ([canTalkDown]): they are gone, and nothing
     * comes of their visit. A Carrier who only wanted to know goes content, and thinks a point better of the house.
     */
    fun talkDown(game: Game, who: Game.Lurk): Boolean {
        if (!canTalkDown(game, who)) return false
        if (sender(game, who) == Faction.CARRIERS) game.factions.move(Faction.CARRIERS, 1)
        game.dealt(); return true
    }

    /** What [band] at the door would ask for, when it is something that can be handed out: food or medicine. */
    fun want(game: Game, band: Band): Request? = if (motive(game, Game.Lurk.REFUGEES, band) == Motive.HOSTILE) null
        else Requests.of(band, game.neighborhood, game.camp.day)?.takeIf { it.want == Want.FOOD || it.want == Want.MEDICINE }

    /** A question was put to [band] (the wounded, or refugees): unless they mean harm, they think [WARMED] better of
     *  whoever asked, up to [WARMEST] from talk alone. */
    private fun heard(game: Game, who: Game.Lurk, band: Band) {
        if (motive(game, who, band) == Motive.HOSTILE || band.disposition >= WARMEST) return
        band.sour(minOf(WARMED, WARMEST - band.disposition))
    }

    /** What the one out front says to [ask]. [band] is who they are, for the wounded and for refugees. */
    fun answer(game: Game, who: Game.Lurk, ask: Ask, band: Band? = null): Tip {
        val m = motive(game, who, band); val f = sender(game, who); val gang = game.factions.raider(game.camp.day)
        fun lie(s: String) = Tip(s, null, false, m)
        return when (who) {
            Game.Lurk.SCOUT -> if (!straight(game, who)) lie(when (ask) {
                    Ask.WHO -> "Nobody. I am looking for my brother. He had a house on this road."
                    Ask.SENT -> "Nobody sent me. Who is left to send anybody?"
                    Ask.WANT -> "A roof for the night, if the place is empty. Is it empty?" })
                else Tip(when (ask) {
                    Ask.WHO -> "I look at houses. That is all I do. Others decide."
                    Ask.SENT -> { game.factions.warned = true; "${f!!.label}. They want to know how many you are, and what you have. I am paid in tins." }
                    Ask.WANT -> "To count you. Windows, doors, heads. Then I go back and say." })
            Game.Lurk.TAIL -> if (f == Faction.CARRIERS) Tip(when (ask) {
                    Ask.WHO -> "I carry. Up and down the roads, with a pack."
                    Ask.SENT -> "Nobody sends a carrier. I saw a full bag and followed it."
                    Ask.WANT -> "To know whether you trade. Now I know where to ask." })
                else if (!straight(game, who)) lie(when (ask) {
                    Ask.WHO -> "I live up the road. I walk where I like."
                    Ask.SENT -> "Nobody. You are seeing things."
                    Ask.WANT -> "Nothing. I am going." })
                else Tip(when (ask) {
                    Ask.WHO -> "I watch the road for ${f!!.named}."
                    Ask.SENT -> { game.factions.warned = true; "${f!!.label}. A door with people behind it is worth a tin to them." }
                    Ask.WANT -> "To see which door you use. I have seen it." })
            Game.Lurk.WOUNDED -> { band?.let { heard(game, who, it) }; val s = band?.speaker
                Tip(when (ask) {
                    Ask.WHO -> if (s == null) "Nobody you know." else "${s.name}. ${s.trait.replaceFirstChar { it.uppercase() }}, before."
                    Ask.SENT -> "Nobody. There were five of us on the ring road. ${gang.label} took what we had, and I ran the wrong way."
                    Ask.WANT -> "Not to die in the road. There is a little in the bag. It is yours if you get me indoors." }) }
            Game.Lurk.REFUGEES -> { band?.let { heard(game, who, it) }
                when (ask) {
                    Ask.WHO -> band?.let { Talk.self(it, game.neighborhood.bands, game.camp.day) } ?: Tip("Just people.")
                    Ask.SENT -> when (m) {
                        Motive.HOSTILE -> lie("Nobody sent us. We heard this was a house that takes people in.")
                        Motive.FEAR -> lie("There are more of us an hour behind. Armed. They know which way we came.")
                        else -> Tip("Nobody. ${Faction.WARDENS.label} cleared our street. Whoever would not carry for them was told to walk.") }
                    Ask.WANT -> if (m == Motive.HOSTILE) lie("A roof. One night. We will be no trouble to anybody.")
                        else Tip(band?.let { want(game, it) }?.line ?: "A night indoors. We will be gone by first light, if that is what you want.") } }
        }
    }
}
