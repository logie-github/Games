package com.logie.brink.engine

import kotlin.math.hypot

/** Why somebody is not telling the truth. People lie for a reason and never at random: they mean harm, they are
 *  frightened, they are hiding their children, or they are keeping what they have. */
enum class Motive(val tell: String) {
    HOSTILE("They watch your bag while they say it, not your face."),
    FEAR("The words come out too fast."),
    KIN("Their eyes go to the inner door, and come back."),
    SUPPLIES("They have not moved from in front of the cupboard.")
}

/** Something said in answer to a question: the words, the house it points at if any, whether it is so, and when it
 *  is not, why. [claimed] is how many they said they were, when they said. Only [text] is shown. */
class Tip(val text: String, val house: MapHouse? = null, val truth: Boolean = true, val motive: Motive? = null, val claimed: Int? = null)

/** What came of asking for help: what was said, the thing handed over if any, and what they told instead. */
class Help(val text: String, val given: ItemType? = null, val tip: Tip? = null)

/** How people take being warned with a hand on a weapon. */
enum class Stand { COWED, FIRM, PROVOKED }

/**
 * The things that can be raised with people met: the area, themselves, help, a warning. What they say comes from
 * what is really so in the neighbourhood (the state of the houses near them, who lives where, who is on the road,
 * whether the base has been looked over), unless they have a [Motive] to say otherwise.
 */
object Talk {
    /** How many of the houses nearest them a household can speak about. */
    const val KNOWN = 6
    /** A warning: what it costs with them, and what the street makes of it. */
    const val WARNED = -15

    fun houseOf(band: Band, n: Neighborhood): MapHouse? = band.houseId?.let { id -> n.houses.firstOrNull { it.id == id } }
    /** The other houses, nearest [from] first (nearest the base for people on the road). */
    fun nearby(n: Neighborhood, from: MapHouse?): List<MapHouse> {
        val at = from ?: n.base
        return n.houses.filter { !it.base && it !== from }.sortedBy { if (at == null) it.id.toFloat() else hypot(it.cx - at.cx, it.cy - at.cy) }
    }
    /** The state [house] is in as a whole: bloodstained if any room is, else turned over, else untouched. */
    fun condition(n: Neighborhood, house: MapHouse): RoomState {
        val plan = n.plan(house) ?: return RoomState.TIDY
        val (ransacked, bloody) = HouseVisit.states(plan, n.seed * 1_000_003L + house.id)
        return if (bloody.isNotEmpty()) RoomState.BLOODY else if (ransacked.isNotEmpty()) RoomState.RANSACKED else RoomState.TIDY
    }
    /** Whether anything in [house] has been opened by the player. */
    fun searched(n: Neighborhood, house: MapHouse) = n.opened.any { it.startsWith("${house.id}/") }
    /** How [band] is spoken of in the middle of a sentence. */
    fun name(band: Band) = if (band.members.size == 1) "${band.speaker.name} ${band.surname}" else "the ${band.surname} family"
    /** Whether [band] will talk at all on [day]: a shut door stays shut. */
    fun open(band: Band, day: Int) = band.ties.shut <= day
    private fun many(band: Band) = band.members.size > 1

    /**
     * Why [band] would lie on [day], if it would. People who mean harm (a grudge, or a predator's intent) lie about
     * everything. Frightened people who think little of the player (the street alarmed, the player ill spoken of, or
     * their own nerve broken) say whatever will end the talk. People with children and no reason to trust hide them.
     * Opportunists with something put by deny it. Anybody warned off at weapon point today tells it straight.
     */
    fun motive(band: Band, bands: Bands, day: Int): Motive? = when {
        band.ties.cowed == day -> null
        band.mood == Mood.HOSTILE || band.intent == Intent.PREDATOR -> Motive.HOSTILE
        band.disposition < 25 && (bands.alarm >= 50 || bands.reputation <= Dialogue.HEARD_BAD || band.adults.any { it.broken > 0 }) -> Motive.FEAR
        band.kids.isNotEmpty() && band.disposition < 50 -> Motive.KIN
        band.intent == Intent.OPPORTUNIST && band.loot.size >= 2 && band.disposition < 50 -> Motive.SUPPLIES
        else -> null
    }

    /** Whether [player] notices that something said was not straight: a sharp mind and a feel for people, or a trained eye. */
    fun reads(player: Player) = player.stat(Stat.INTELLECT) + player.stat(Stat.SPIRIT) >= 11 || player.has(Perk.KEEN_EYE)

    private fun danger(n: Neighborhood, near: List<MapHouse>) = near.firstOrNull { condition(n, it) == RoomState.BLOODY && !Requests.cleared(n, it) }
    private fun untouched(n: Neighborhood, near: List<MapHouse>) = near.firstOrNull { condition(n, it) == RoomState.TIDY && !searched(n, it) && n.bands.home[it.id] == null }
    private fun turnedOver(n: Neighborhood, near: List<MapHouse>) = near.firstOrNull { condition(n, it) == RoomState.RANSACKED && !searched(n, it) }

    /**
     * Everything true that [band] (or, with null, somebody who knows the streets round the base) could say about the
     * area, most pressing first: whether the base has been looked over, who is on the road with a grudge, who lives
     * near and how they are armed, the nearest bloodstained house (the most dead, and the best of what is left), the
     * nearest untouched house nobody has been through, and the nearest turned-over one.
     */
    fun facts(n: Neighborhood, band: Band?): List<Tip> {
        val near = nearby(n, band?.let { houseOf(it, n) }).take(KNOWN); val b = n.bands; val out = ArrayList<Tip>()
        if (b.cased > 0) out += Tip(if (band != null && band.knows > 0) "A man was round asking who lives at your house. He was counting windows. That kind comes back, and not alone."
            else "A man has been going door to door asking who lives where. He was counting windows. That kind comes back, and not alone.")
        b.roaming.firstOrNull { it !== band && it.mood == Mood.HOSTILE }?.let {
            out += Tip("${name(it).replaceFirstChar { c -> c.uppercase() }} ${if (many(it)) "are" else "is"} on the road with ${it.armed}. Somebody did something to them, and they mean to find out who.") }
        near.firstOrNull { h -> b.home[h.id].let { it != null && it !== band } }?.let { h -> val o = b.home[h.id]!!
            out += Tip("Number ${h.number}: ${name(o)}. ${o.summary}. " + when { o.mood == Mood.HOSTILE -> "Do not knock."; o.adults.all { it.arms == Arms.FISTS } -> "No weapon that anybody has seen."; else -> "They keep ${o.armed} by the door." }, h) }
        danger(n, near)?.let { out += Tip("Number ${it.number} went bad in the first week. The dead are thick in there. Whatever those people had is still inside, because nobody who went in for it came out.", it) }
        untouched(n, near)?.let { out += Tip("Number ${it.number} has not been touched, as far as anybody knows. Doors shut, curtains drawn. It could be empty. It could be somebody sitting very still.", it) }
        turnedOver(n, near)?.let { out += Tip("Number ${it.number} was turned over weeks ago. There will be something left in the corners, and something walking about.", it) }
        if (out.isEmpty()) out += Tip("There is nothing near here you cannot see for yourself from the road.")
        return out
    }

    /**
     * What [band] says when asked about the area on [day]. With no reason to lie it is the next of the [facts] it has
     * not yet told. People who mean harm point at the most dangerous house they know of and call it safe and full;
     * frightened people say there is nothing anywhere; people keeping supplies say the untouched house is stripped.
     */
    fun area(band: Band, n: Neighborhood, day: Int): Tip {
        val near = nearby(n, houseOf(band, n)).take(KNOWN); val m = motive(band, n.bands, day)
        when (m) {
            Motive.HOSTILE -> {
                val trap = danger(n, near) ?: near.firstOrNull { h -> n.bands.home[h.id].let { it != null && it !== band && it.mood == Mood.HOSTILE } } ?: turnedOver(n, near)
                return if (trap != null) Tip("Number ${trap.number}. Quiet, shut up tight, cupboards full. Nobody has been near it. I would go today.", trap, false, m)
                    else Tip("Nothing round here. Try the far end of the road.", null, false, m)
            }
            Motive.FEAR -> return Tip("There is nothing on this street. Everybody is dead or gone. You should go too.", null, false, m)
            Motive.SUPPLIES -> untouched(n, near)?.let { return Tip("Number ${it.number} is stripped to the floorboards. Do not waste the walk.", it, false, m) }
            else -> {}
        }
        val all = facts(n, band)
        return all[band.ties.told++ % all.size]
    }

    /**
     * What [band] says about itself on [day]: how many, how armed, what they have and what they are after. People who
     * mean harm say they are fewer and unarmed; people hiding children leave them out; people keeping supplies have
     * nothing; frightened people have friends due back.
     */
    fun self(band: Band, bands: Bands, day: Int): Tip {
        val m = motive(band, bands, day); val we = if (many(band)) "We" else "I"; val n = band.members.size
        return when (m) {
            Motive.HOSTILE -> (if (band.adults.size > 1) band.adults.size - 1 else 1).let { c ->
                Tip(if (c == 1) "Only me, near enough. Nothing in my hands but my hands. No trouble to anybody." else "$c of us, that is all. No weapons worth the name. No trouble to anybody.", null, false, m, c) }
            Motive.FEAR -> Tip("The others are due back before dark. Four of them, armed. You do not want to be standing here then.", null, false, m, n + 4)
            Motive.KIN -> Tip("Just what you see. Nobody else in the house. Nobody.", null, false, m, band.adults.size)
            Motive.SUPPLIES -> Tip("$we have nothing. Look at ${if (many(band)) "us" else "me"}. Nothing put by, nothing hidden.", null, false, m, n)
            null -> Tip((if (n == 1) "Only me." else "${band.summary}.") + " $we have ${band.armed}. " + when (band.intent) {
                Intent.DESPERATE -> "$we have not eaten properly in days. I will not pretend otherwise."
                Intent.HONEST -> "$we keep to ${if (many(band)) "ourselves" else "myself"}, and $we pay what $we owe."
                Intent.OPPORTUNIST -> "$we get by. Everything has a price now, and I know most of them."
                Intent.PREDATOR -> "$we take what is not watched. So do you, I think."
            } + if (band.loot.isEmpty()) " There is nothing in the bags." else " There is a little put by.", null, true, null, n)
        }
    }

    /**
     * Asking [band] for help on [day]. People with a grudge refuse. Predators are glad to help, with directions
     * (see [area]). People who think well of the player (50 or more) or owe a favour hand over one thing a day, food
     * first, unless they are desperate or have nothing; from 25 they tell what they know; under that, nothing.
     */
    fun help(band: Band, n: Neighborhood, bag: Inventory, day: Int): Help {
        val t = band.ties; val we = if (many(band)) "We" else "I"
        if (band.mood == Mood.HOSTILE) return Help("Help you. After what you did.")
        if (band.intent == Intent.PREDATOR && t.cowed != day) return Help("Of course. Listen.", tip = area(band, n, day))
        if ((band.disposition >= 50 || t.owed > 0) && t.helped != day && band.intent != Intent.DESPERATE && band.loot.isNotEmpty()) {
            val item = band.loot.firstOrNull { it === Items.herb } ?: band.loot.first()
            if (!bag.add(item)) return Help("$we would give you something, but you cannot carry it.")
            band.loot.remove(item); t.helped = day; if (t.owed > 0) t.owed--
            return Help("Take this. $we said $we would not forget.", given = item)
        }
        if (band.disposition >= 25) return Help("$we have nothing to hand over. I can tell you what I know.", tip = area(band, n, day))
        return Help("$we do not know you. Why would $we?")
    }

    /**
     * A warning, with whatever is in the hand in plain sight. It is a deed the party judges, they think [WARNED] the
     * worse of the player, and the street is a little more alarmed. What it does depends on who looks the more
     * dangerous: the player counts a blade as 1 and a gun as 2, one more with somebody along and one more for a
     * frightening manner; they count a knife or pistol as 1 and a shotgun as 2, one more for a second adult and for
     * a predator's intent, one less with children to think of. Outmatched, they are cowed: for the rest of the day
     * they answer straight. Even, they stand firm. Outmatching the player, those inclined to it turn on them.
     */
    fun threaten(band: Band, bands: Bands, player: Player, inHand: ItemType?, backed: Boolean, day: Int): Stand {
        bands.onDeed?.invoke(Deed.THREATEN)
        band.sour(Math.round(WARNED * bands.grudge())); bands.reputation -= 1; bands.alarm += 2
        val level = (if (inHand?.kind != ItemKind.WEAPON) 0 else if (Items.gun(inHand) != null) 2 else 1) + (if (backed) 1 else 0) + (if (player.has(Perk.INTIMIDATE)) 1 else 0)
        val nerve = (band.adults.maxOfOrNull { it.arms.ordinal } ?: 0) / 2 + (if (band.adults.size > 1) 1 else 0) + (if (band.intent == Intent.PREDATOR) 1 else 0) - (if (band.kids.isNotEmpty()) 1 else 0)
        return when {
            level > nerve -> { band.ties.cowed = day; Stand.COWED }
            level < nerve && (band.intent == Intent.PREDATOR || band.mood == Mood.HOSTILE) -> { bands.provoked(band); Stand.PROVOKED }
            else -> Stand.FIRM
        }
    }

    /** What each of the five says of themselves when asked, before they have joined. */
    fun stranger(who: String): String = when (who) {
        "jill" -> "\"I got through doors for a living. Do not ask for whom. I get in, and I get out again.\""
        "claire" -> "\"I was at college. My brother was a policeman. He would have gone toward it, whatever it was. That is all I know.\""
        "brad" -> "\"Twelve years on the force. I was told to hold a junction. I held it until there was nobody left to tell me to stop.\""
        "ben" -> "\"I moved furniture. Pianos, mostly. She used to bring me soup. Do not ask me about her again.\""
        else -> "\"Accounts. I count things. I counted the people on this road, and a week later I counted them again.\""
    }
}

/**
 * Talking to the people who live at the base. What they say is read off how things really are: their health and
 * wounds, whether there was enough to eat, what they think of how they are led and of the last things done, and what
 * about the house and the street is going wrong. The five who joined by name always say what they think; somebody
 * who has started looking for a way out ([Betrayal.signs]) does not.
 */
object Company {
    /** One of the six by their own name, not somebody from a household who took up a fallen one's place. */
    fun named(p: Player) = p.name.equals(p.growth.name, ignoreCase = true)
    private fun q(s: String) = "“$s”"

    /** How they are: health, wounds, a bite, a limb gone, hunger. */
    fun how(game: Game, p: Player): List<String> {
        val out = ArrayList<String>()
        out += q(when { p.health * 3 < p.maxHealth -> "Bad. I should not be on my feet."; p.health * 3 < p.maxHealth * 2 -> "Sore. It will do."; else -> "Well enough. Rested." })
        for ((w, days) in p.wounds.entries.sortedBy { it.key.ordinal }) out += q("${w.label.replaceFirstChar { it.uppercase() }}. It catches when I move. ${if (days == 1) "One more day" else "$days more days"}, I think.")
        p.bitten?.let { (limb, days) -> out += q("It is the ${limb.label}. ${if (days == 1) "One day" else "$days days"}. Decide soon, because I cannot.") }
        for (l in p.lost.sortedBy { it.ordinal }) out += q("I still reach for things with a ${l.label.removePrefix("left ")} that is not there.")
        if (game.camp.hungry) out += q("I went to bed hungry. So did everybody.")
        return out
    }

    /** What they think of whoever leads: where their approval stands, and the last thing done that they had a view on. */
    fun leader(game: Game, p: Player): List<String> {
        val d = game.neighborhood.bands.dealings; val a = p.approval
        if (Betrayal.signs(game, p) > 0) return listOf(q("No complaints. You are doing fine."), "They answer before you have finished asking.")
        val out = ArrayList<String>()
        out += q(when { a <= Morals.LEAVES -> "I am done. I only have not found the door yet."; a <= Reactions.LAST -> "One more thing like the last and I go. I have said it once."
            a <= Morals.SOUR -> "I do not like what this house is turning into."; a < 50 -> "I have had doubts. I am still here."
            a < 75 -> "You do what has to be done. Mostly I agree with it."; else -> "I would follow you out of that door tonight, if you asked." })
        d.deeds.lastOrNull { (deed, _) -> Reactions.felt(p, deed) != 0 }?.let { (deed, day) ->
            val ago = game.camp.day - day
            Reactions.line(p, deed, Reactions.felt(p, deed), d.deeds.size)?.let { out += q((if (ago <= 0) "Today. " else if (ago == 1) "Yesterday. " else "") + it) }
        }
        return out
    }

    /** What worries them, the worst first; two at most. */
    fun worries(game: Game, p: Player): List<String> {
        val b = game.neighborhood.bands; val camp = game.camp; val out = ArrayList<String>()
        val people = b.residents + b.captives; val mouths = game.party.size + people.sumOf { it.members.size }
        val food = game.stash.count { it.kind == ItemKind.HEAL || it.kind == ItemKind.FOOD }; val nights = food / ((mouths + Camp.FED - 1) / Camp.FED).coerceAtLeast(1)
        game.party.firstOrNull { it !== p && it.bitten != null }?.let { out += q("${it.growth.name}. The bite. Somebody has to say it and then somebody has to do it.") }
        if (nights < 2) out += q(if (food == 0) "There is nothing to eat in the house. That is all I can think about." else "There is food for one night. After that I do not know.")
        if (camp.breached) out += q("The barricades are forced. Anything that leans on that door comes in.")
        if (camp.pile >= Camp.PILE - 2) out += q("The fence. Listen to it. It will go over.")
        if (b.cased > 0 && game.watched) out += q("That man at the end of the drive was counting windows. They come back, the ones who count.")
        if (b.exposure >= 40) out += q("Too many people know which door is ours.")
        if (b.alarm >= 50) out += q("The street is frightened of us. Frightened people shoot first.")
        people.firstOrNull { Betrayal.signs(game, it) > 0 }?.let { out += q("${Talk.name(it).replaceFirstChar { c -> c.uppercase() }}. I do not like how they look at the stash.") }
        game.party.firstOrNull { it !== p && it !== game.player && Betrayal.signs(game, it) > 0 }?.let { out += q("${it.growth.name} goes quiet when I come into a room. Has done for days.") }
        if (b.captives.isNotEmpty() && p.align >= 15) out += q("The people we keep locked up. That is what worries me.")
        if (p.approval <= Morals.SOUR && Betrayal.signs(game, p) == 0) out += q("You do. What you will do next.")
        if (out.isEmpty()) out += q("Nothing I can put a name to. That worries me too.")
        return out.take(2)
    }

    /** What they know of the streets round the base: always true. */
    fun area(game: Game, p: Player): Tip { val all = Talk.facts(game.neighborhood, null); return all[Math.floorMod(game.camp.day + p.growth.id.length, all.size)] }

    /** Offering help: the best healing thing in the stash, used on them when they are hurt. They think 4 better of
     *  whoever leads. Null when they are not hurt or there is nothing. */
    fun tend(game: Game, p: Player): ItemType? {
        if (p.health >= p.maxHealth) return null
        val i = game.stash.indices.filter { game.stash[it].kind == ItemKind.HEAL }.maxByOrNull { game.stash[it].heal } ?: return null
        val item = game.stash.removeAt(i); p.health += p.heals(item); p.approval = (p.approval + TENDED).coerceAtMost(100)
        return item
    }

    /**
     * A warning from whoever leads. It costs [RANK] approval. Somebody who has been showing signs and is merely
     * self-serving drops it and keeps their head down for [Betrayal.WARNED_OFF] nights; somebody ruthless goes that
     * night instead of waiting. True when there was something to warn them off.
     */
    fun warn(game: Game, p: Player): Boolean {
        val had = Betrayal.signs(game, p) > 0
        p.approval = (p.approval - RANK).coerceAtLeast(0)
        if (had) game.neighborhood.bands.dealings.signs[Dealings.key(p)] = if (p.align > -50) -Betrayal.WARNED_OFF else Betrayal.SIGNS
        return had
    }

    const val TENDED = 4
    const val RANK = 5
}
