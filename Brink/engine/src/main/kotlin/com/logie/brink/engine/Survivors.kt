package com.logie.brink.engine

import kotlin.random.Random

/** What a survivor fights with. */
enum class Arms(val label: String, val atk: Int, val verb: String) {
    FISTS("bare hands", 3, "punches"),
    BAT("a bat", 4, "clubs"),
    KNIFE("a knife", 5, "slashes"),
    PISTOL("a pistol", 7, "shoots"),
    SHOTGUN("a shotgun", 9, "blasts");

    fun up(by: Int) = values()[(ordinal + by).coerceAtMost(values().size - 1)]
}

/** What a household is really after, whatever it says: it decides what they do with what they learn. Not shown. */
enum class Intent { DESPERATE, HONEST, OPPORTUNIST, PREDATOR }

/** How a group of survivors takes the player: unsure, well disposed, or out to get even. */
enum class Mood { WARY, FRIENDLY, HOSTILE }

/** One living person met in the houses: a baked figure from the npcs set in a look rolled from [lookSeed]. Children
 *  stay out of fights. */
class Survivor(val modelId: String, val adult: Boolean, var arms: Arms, val lookSeed: Int) {
    /** What this person thinks of the player, 0 (a stranger, or worse) to 100. Kept per person. */
    var disposition = 0
        set(v) { field = v.coerceIn(0, 100) }
    /** A first name and a line about who they were, fixed by the roll that made them; colour only. */
    val name: String get() = (if (adult) Survivors.NAMES else Survivors.KID_NAMES).let { it[Math.floorMod(lookSeed * 31 + 7, it.size)] }
    val trait: String get() = if (adult) Survivors.TRAITS[Math.floorMod(lookSeed * 17 + 3, Survivors.TRAITS.size)] else "child"
    /** How often their nerve has been broken: each time they are weaker in a fight. */
    var broken = 0
}

/** A family (or what is left of one) and what they carry. */
class Band(val id: Int, members: List<Survivor>, val loot: MutableList<ItemType>,
           /** The name a saved household already went by; left out, it comes from whoever is first. */
           named: String? = null) {
    val members: MutableList<Survivor> = members.toMutableList()
    var mood = Mood.WARY
    /** Taken to the base without a hand raised: they will never turn on the player there. */
    var cowed = false
    /** How much they know of where the player lives, 0 (nothing) to 3 (they have been to the door). */
    var knows = 0
        set(v) { field = v.coerceIn(0, 3) }
    val intent: Intent get() = Intent.values()[Math.floorMod((members.firstOrNull()?.lookSeed ?: id) * 13 + 5, Intent.values().size)]
    /** How many times the player has stood in front of them before. */
    var met = 0
    /** What has passed between them and the player beyond the meetings themselves: favours, slights, what was asked. */
    val ties = Ties()
    /** How many times they have come back better prepared. */
    var returns = 0
    /** The house and room they are at home in; null once they have left it. */
    var houseId: Int? = null
    var roomId: Int? = null
    val adults get() = members.filter { it.adult }
    val kids get() = members.filter { !it.adult }
    /** The family's name, and how they are spoken of. */
    val surname: String = named ?: Survivors.SURNAMES[Math.floorMod(members.firstOrNull()?.lookSeed ?: 0, Survivors.SURNAMES.size)]
    val title get() = if (members.size == 1) surname else "The $surname family"
    val summary: String get() { val a = adults.size; val k = kids.size
        return (if (a == 1) "1 adult" else "$a adults") + when (k) { 0 -> ""; 1 -> ", 1 child"; else -> ", $k children" } }
    fun sour(by: Int, who: List<Survivor> = members) { for (m in who) m.disposition += by }
    val disposition get() = if (members.isEmpty()) 0 else members.sumOf { it.disposition } / members.size

    /** [who] of the band as opponents (the adults by default); each return makes the adults a little tougher. */
    fun enemies(who: List<Survivor> = adults): List<Enemy> = who.map {
        if (it.adult) Enemy(it.modelId, "survivor", (Survivors.HP + 6 * returns - 8 * it.broken).coerceAtLeast(12), (it.arms.atk - it.broken).coerceAtLeast(1), Survivors.SPEED, 0,
            human = true, lookSeed = it.lookSeed, verb = it.arms.verb, xp = 4 + 2 * it.arms.ordinal + 3 * returns)
        // a child goes down to any blow and can do next to nothing back
        else Enemy(it.modelId, "child", 1, 1, Survivors.SPEED - 2, 0, human = true, lookSeed = it.lookSeed, verb = "kicks", xp = 0)
    }
    /** Whether they come up to the player on sight: the ones with a score to settle or a friend to greet always, the
     *  unsure ones about half the time. */
    val approaches get() = mood != Mood.WARY || (members.firstOrNull()?.lookSeed ?: 0) and 1 == 0
    /** The one who does the talking. */
    val speaker get() = adults.firstOrNull() ?: members.first()
    /** How much of what the band carries goes with [who] of its adults: their share, rounded up. */
    fun shareOf(who: List<Survivor>): List<ItemType> {
        val a = adults.size; if (a == 0 || who.size >= a) return loot.toList()
        return loot.take((loot.size * who.size + a - 1) / a)
    }
    val armed: String get() = adults.maxByOrNull { it.arms.ordinal }?.arms?.label ?: Arms.FISTS.label
}

/** What happened when a band was let go: what they handed over, and what would not fit in the bag. */
class Parting(val given: List<ItemType>, val left: List<ItemType>)

/**
 * The living are the reverse of the dead. Zombies gather where things went wrong; people hold out where they did not.
 * Every member of a house's household is its own roll, likelier the more of the house is untouched (50% in an
 * untouched house, 25% in a turned-over one, 10% in a bloodstained one, blended by the share of rooms in each state),
 * and what they hold grows with their number and with how untouched the house is.
 */
object Survivors {
    const val HP = 30
    const val SPEED = 7
    const val TIDY = 0.5f
    const val RANSACKED = 0.25f
    const val BLOODY = 0.10f
    /** Let go: the chance they come back armed, and the chance they turn friendly; the rest stay unsure. */
    const val GRUDGE = 0.25f
    const val FRIEND = 0.35f
    /** The chance of a parting gift when let go. */
    const val GIFT = 0.4f
    /** The chance a band on the move is in a house being entered. */
    const val APPEAR = 0.3f
    /** The chance, on each return to the base, that a hostile band tries the door, or a friendly one left something. */
    const val RAID = 0.25f
    /** A night's chance of strangers at the door when nobody knows the place, and how much more when everybody does. */
    const val RAID_BASE = 0.02f
    /** A night's chance of the raid a scout was sent ahead of. */
    const val CASED = 0.6f
    const val RAID_KNOWN = 0.30f
    /** What each thing a free household knows adds to exposure, how fast loose talk fades a day, the chance a friendly
     *  household lets something slip that day, and the chance the dead left lying are found. */
    const val KNOWS = 6
    const val FADE = 2f
    const val GOSSIP = 0.1f
    const val FOUND = 0.15f
    const val VISIT = 0.25f
    /** The chance, on each later visit, that a house whose people are gone has been moved into by others. */
    const val SETTLE = 0.15f

    /** People from elsewhere who took over an emptied house: one or two adults, sometimes a child or two. */
    fun newcomers(rnd: Random, ids: List<String>): List<Survivor> =
        family(rnd, Household(1 + rnd.nextInt(2), rnd.nextInt(3)), 2f, 0f, 0f, ids).ifEmpty { family(rnd, Household(1, 0), 2f, 0f, 0f, ids) }

    val SURNAMES = listOf("Harlan", "Okafor", "Reyes", "Lindqvist", "Marsh", "Tanaka", "Doyle", "Petrov", "Abbasi", "Whitlock", "Nguyen", "Castellan", "Brandt", "Mercer", "Osei", "Vance")
    /** Hostile choices: the chance the other side fights instead. */
    const val EXPLOIT_FIGHT = 0.25f
    const val EXPLOIT_STAMINA = 0.75f
    const val DEGRADE_FIGHT = 0.3f
    /** A friendly word to people with a grudge: the chance it lands. */
    const val CALM = 0.3f
    /** What the friendly choices do to what they think of the player, and what Recruit needs more than. */
    const val TALK = 25
    const val SHARE = 50
    const val RECRUIT = 75
    /** Captives at the base: the chance, each return, that a band has made something, and that one turns on the player. */
    const val LABOUR = 0.5f
    const val REVOLT = 0.15f

    private val bullets = ItemCatalog.get("hand_gun_bullets")!!
    private val shells = ItemCatalog.get("shotgun_shells")!!
    private val spray = ItemCatalog.get("first_aid_spray")!!
    internal fun made(rnd: Random) = pick(rnd, home)
    internal fun prize(rnd: Random) = pick(rnd, better)
    /** What people carry, make and scavenge: food and water first, then dressings and pills, batteries, matches and tape, a box of rounds now and then. */
    private val home = listOf(Items.herb to 5, Items.painkillers to 3, Gear.bandages to 3, bullets to 1, shells to 1, Items.antiseptic to 2, spray to 1,
        Supplies.tin to 6, Supplies.dried to 4, Gear.water to 3, Supplies.batteries to 2, Gear.matches to 1, Gear.ductTape to 1, Gear.spareParts to 1)
    /** What people who came back ready, or a trader, have that is worth having. */
    private val better = listOf(Gear.handgun to 2, spray to 2, Items.firstAid to 3, shells to 2, bullets to 2, Gear.rifleRounds to 1, Items.herb to 2,
        Supplies.tin to 2, Gear.toolKit to 1, Gear.generatorPart to 1)
    /** What a grown-up armed with [arms] has on them for it: the weapon itself, and a box of rounds with a gun. */
    fun gear(arms: Arms): List<ItemType> = when (arms) {
        Arms.FISTS -> emptyList(); Arms.BAT -> listOf(Gear.bat); Arms.KNIFE -> listOf(Items.knife)
        Arms.PISTOL -> listOf(Gear.handgun, bullets); Arms.SHOTGUN -> listOf(Gear.shotgun, shells)
    }
    /** The gear of every adult of [members] (children carry none). */
    fun gear(members: List<Survivor>): List<ItemType> = members.filter { it.adult }.flatMap { gear(it.arms) }

    private fun pick(rnd: Random, t: List<Pair<ItemType, Int>>): ItemType { var k = rnd.nextInt(t.sumOf { it.second }); return t.first { k -= it.second; k < 0 }.first }

    /** The chance each member of the household is still there, from the shares of the house's rooms in each state. */
    val NAMES = listOf("Marta", "Dale", "Ruth", "Hank", "Irene", "Curtis", "Joan", "Walt", "Nadia", "Earl", "Denise", "Frank", "Lena", "Otis", "Carol", "Ray",
        "Priya", "Glenn", "Tess", "Amos", "Bianca", "Leon", "Sofia", "Vern", "Hattie", "Miguel", "June", "Silas", "Anya", "Reggie", "Faye", "Tobias")
    val KID_NAMES = listOf("Sam", "Lucy", "Ben", "Ivy", "Noah", "Ella", "Max", "Rosa", "Theo", "Mina", "Jack", "Nell")
    val TRAITS = listOf("former nurse", "hunter", "school teacher", "mechanic", "line cook", "bus driver", "electrician", "retired soldier", "farmhand", "carpenter",
        "pharmacist", "postal worker", "paramedic", "bartender", "plumber", "librarian", "truck driver", "seamstress", "night guard", "vet's assistant")
    fun presence(tidy: Float, ransacked: Float, bloody: Float) = TIDY * tidy + RANSACKED * ransacked + BLOODY * bloody

    /** Who of [household] is still at home. Nobody when no adult is: children alone are not met. */
    fun family(rnd: Random, household: Household, tidy: Float, ransacked: Float, bloody: Float, ids: List<String>, shelter: Float = 0f): List<Survivor> {
        val p = presence(tidy, ransacked, bloody) + shelter
        val adults = (0 until household.adults).count { rnd.nextFloat() < p }
        val kids = (0 until household.kids).count { rnd.nextFloat() < p }
        if (adults == 0 || ids.isEmpty()) return emptyList()
        val models = ids.shuffled(rnd)
        return (0 until adults + kids).map { i ->
            val v = rnd.nextFloat()
            val arms = when { i >= adults -> Arms.FISTS; v < 0.45f -> Arms.FISTS; v < 0.75f -> Arms.BAT; v < 0.95f -> Arms.KNIFE; else -> Arms.PISTOL }
            Survivor(models[i % models.size], i < adults, arms, rnd.nextInt())
        }
    }

    /** What [members] people hold: two things each in an untouched house, one in a turned-over one, less than half
     *  of one in a bloodstained one. */
    fun loot(rnd: Random, members: Int, tidy: Float, ransacked: Float, bloody: Float): List<ItemType> {
        val per = 2f * tidy + 1f * ransacked + 0.4f * bloody
        val n = (members * per + rnd.nextFloat()).toInt()
        return List(n) { pick(rnd, home) }
    }

    /** They come back prepared: every adult's weapon a step or two up, and two or three good things more in the bags. */
    fun prepare(b: Band, rnd: Random) {
        b.returns++
        for (m in b.adults) { val was = m.arms; m.arms = m.arms.up(1 + rnd.nextInt(2)); if (m.arms != was) b.loot.addAll(gear(m.arms)) }
        repeat(2 + rnd.nextInt(2)) { b.loot.add(pick(rnd, better)) }
    }
}

/** Every band of survivors in the neighbourhood: the families still at home, and the ones met and on the move. */
class Bands {
    /** By house id; null once the family has left or was never there. */
    internal val home = LinkedHashMap<Int, Band?>()
    val roaming = ArrayList<Band>()
    private var nextId = 1
    /** The next id to give out, then the days left on each place where the dead lie, for [Save]; and back in. */
    internal fun save(): List<Int> = listOf(nextId) + scenes
    internal fun load(v: List<Int>) { if (v.isEmpty()) return; nextId = v[0].coerceAtLeast(1); scenes.clear(); scenes.addAll(v.drop(1)) }
    fun clear() { home.clear(); roaming.clear(); captives.clear(); residents.clear(); reputation = 50; leak = 0f; wealth = 0; alarm = 0; scenes.clear(); dealings.clear() }
    /** What is remembered across households: recent deeds, warning signs, and whoever is at the door asking. */
    val dealings = Dealings()
    /** Every household alive and not living at the base, at home or on the road. */
    val abroad: List<Band> get() = free
    /** [b] moves into [houseId] (its [roomId] when known) and is at home there from now on. */
    internal fun rehome(b: Band, houseId: Int, roomId: Int?) { leave(b); roaming.remove(b); home[houseId] = b; b.houseId = houseId; b.roomId = roomId }
    /** [b] leaves the base, by its own choice or not, and is on the road. */
    internal fun evict(b: Band) { residents.remove(b); captives.remove(b); toRoad(b) }
    /** How the neighbourhood speaks of the player, 0 to 100, from how its people have been treated. Well spoken of,
     *  gifts come more often, raids less, and strangers start out friendlier; feared, the other way about, though
     *  frightened people give way more easily. */
    var reputation = 50
        set(v) { field = v.coerceIn(0, 100) }
    private fun rep(by: Int) { reputation += by }

    // ---- what the neighbourhood knows. None of it is shown.
    /** Loose talk, light and noise that point at the base; it fades a little every day. */
    var leak = 0f
    /** How rich the base looks from outside, 0 to 100: it decides who bothers to come and how many. */
    var wealth = 0
        set(v) { field = v.coerceIn(0, 100) }
    /** How sure people are that somebody dangerous is about, 0 to 100. */
    var alarm = 0
        set(v) { field = v.coerceIn(0, 100) }
    /** Places where the dead lie to be found, as days left before they are past noticing. */
    private val scenes = ArrayList<Int>()
    private val free get() = (home.values.filterNotNull() + roaming).distinct()
    /** How well the base's whereabouts are known, 0 to 100: what everybody alive and free knows of it, and the loose talk. */
    val exposure: Int get() = (leak + free.sumOf { it.knows } * Survivors.KNOWS).toInt().coerceIn(0, 100)
    private fun learn(b: Band, by: Int = 1) { b.knows += by }
    /** Something at the base that carries: a lamp, smoke, hammering, shots. */
    fun noise(by: Float) { leak = (leak + by).coerceIn(0f, 100f) }
    /** A fight was loud enough to carry: half the time somebody near heard it, and that is a witness. */
    fun heard(rnd: Random) { if (rnd.nextFloat() < 0.5f) { rep(-3); alarm += 5 } }
    /** A day's end: talk fades, the well-meaning talk a little more, and the dead left lying may be found. */
    fun dusk(rnd: Random) {
        leak = (leak - Survivors.FADE).coerceAtLeast(0f); wealth -= 1; alarm -= 1
        for (b in free) if (b.mood == Mood.FRIENDLY && b.knows > 0 && rnd.nextFloat() < Survivors.GOSSIP) leak += 2f
        for (i in scenes.indices.reversed()) {
            if (rnd.nextFloat() < Survivors.FOUND) { alarm += 10; leak += 1f; scenes.removeAt(i) }
            else if (--scenes[i] <= 0) scenes.removeAt(i)
        }
    }
    /** The spirit of whoever is doing the talking; set before a meeting. Kindness lands harder and wrongs are held less
     *  against them the more of it they have. */
    var spirit = 5
    fun warmth() = (1f + 0.02f * (spirit - 5)).coerceIn(0.8f, 2f)
    fun grudge() = (1f - 0.012f * (spirit - 5)).coerceIn(0.4f, 1.1f)
    private fun feel(b: Band, by: Int, who: List<Survivor> = b.members) = b.sour(Math.round(by * if (by >= 0) warmth() else grudge()), who)

    internal fun family(houseId: Int, roll: () -> Triple<List<Survivor>, List<ItemType>, Int>?): Band? {
        if (!home.containsKey(houseId)) home[houseId] = roll()?.let { (m, l, room) -> Band(nextId++, m, l.toMutableList()).also { it.houseId = houseId; it.roomId = room
            // word gets round before the player does
            if (reputation >= 75) { it.mood = Mood.FRIENDLY; it.sour(25) } else if (reputation <= 25 && it.id % 2 == 0) it.mood = Mood.HOSTILE
            // with killings found nearby, some are ready for whoever comes through the door
            if (it.mood == Mood.WARY && alarm >= 50 && it.id % 3 == 0) it.mood = Mood.HOSTILE } }
        return home[houseId]
    }

    /** Forgets that [houseId]'s people are gone when [rnd] says others have moved in, so [family] rolls again. */
    internal fun resettle(houseId: Int, rnd: Random): Boolean {
        if (!home.containsKey(houseId) || home[houseId] != null || rnd.nextFloat() >= Survivors.SETTLE) return false
        home.remove(houseId); return true
    }

    private fun leave(b: Band) { b.houseId?.let { home[it] = null }; b.houseId = null; b.roomId = null }

    /** Beaten in a fight: they are not met again. Nobody is left to say who did it, so nothing is thought the worse of
     *  the player and what they knew dies with them; but they lie there to be found. */
    fun beaten(b: Band) { leave(b); roaming.remove(b); captives.remove(b); scenes.add(Body.DAYS) }
    /** The dead of the latest such place were put where nobody will come on them: false when there was nothing to hide. */
    fun hidden(): Boolean { if (scenes.isEmpty()) return false; scenes.removeAt(scenes.size - 1); return true }
    /** Places where the dead still lie to be found. */
    val lying get() = scenes.size

    /** A fight was started and not finished: they hold it against the player. */
    fun provoked(b: Band) { b.mood = Mood.HOSTILE }

    /**
     * Let go. They may hand something over on the way out (food first), and from then on they are on the move: some
     * come to think well of the player, some come back armed (see [Survivors.prepare]), the rest stay unsure.
     */
    fun release(b: Band, rnd: Random, bag: Inventory): Parting {
        onDeed?.invoke(Deed.RELEASE); rep(2); leave(b); if (rnd.nextFloat() < 0.5f) learn(b)
        if (b !in roaming) roaming.add(b)
        val given = ArrayList<ItemType>(); val left = ArrayList<ItemType>()
        if (b.mood != Mood.HOSTILE && rnd.nextFloat() < Survivors.GIFT) repeat(1 + rnd.nextInt(2)) { hand(b, bag, given, left) }
        if (b.mood == Mood.WARY) {
            val v = rnd.nextFloat()
            if (v < Survivors.GRUDGE) { b.mood = Mood.HOSTILE; learn(b); Survivors.prepare(b, rnd) }
            else if (v < Survivors.GRUDGE + Survivors.FRIEND) b.mood = Mood.FRIENDLY
        }
        return Parting(given, left)
    }

    private fun hand(b: Band, bag: Inventory, given: MutableList<ItemType>, left: MutableList<ItemType>) {
        val item = b.loot.firstOrNull { it === Items.herb } ?: b.loot.firstOrNull() ?: return
        if (bag.add(item)) { b.loot.remove(item); given.add(item) } else left.add(item)
    }

    /** Kindness: the player gives them the least of the healing things in the bag. They are friendly from then on, and
     *  on the move. Null (and nothing changes) when there is nothing to give. */
    fun give(b: Band, bag: Inventory): ItemType? {
        val slot = bag.slots.indices.filter { bag.slots[it]?.kind == ItemKind.HEAL }.minByOrNull { bag.slots[it]!!.heal } ?: return null
        onDeed?.invoke(Deed.GIVE)
        val item = bag.slots[slot]!!
        bag.remove(slot); b.loot.add(item); b.mood = Mood.FRIENDLY; learn(b); wealth += 3
        leave(b); if (b !in roaming) roaming.add(b)
        return item
    }

    /** A friendly band met again shares something. */
    fun greet(b: Band, bag: Inventory): Parting {
        val given = ArrayList<ItemType>(); val left = ArrayList<ItemType>()
        hand(b, bag, given, left)
        return Parting(given, left)
    }

    /** The hostile band that tries the base's door on this return, if any. People living at the base halve the chance. */
    /** Somebody went out while armed people were passing: strangers are likelier at the door tonight. */
    var watched = false
    fun raid(rnd: Random, ease: Float = 1f, ids: List<String> = emptyList()): Band? {
        val seen = if (watched) Outlook.FOLLOWED else 1f; watched = false
        // somebody looked the place over and was let walk away: they come back with others
        if (cased > 0 && ids.isNotEmpty()) { cased--; if (rnd.nextFloat() < Survivors.CASED) { cased = 0; return party(rnd, ids) } }
        // those with a grudge who know the way come first
        roaming.filter { it.mood == Mood.HOSTILE && it.knows > 0 }.firstOrNull { rnd.nextFloat() < Survivors.RAID * (if (residents.isEmpty()) 1f else 0.5f) * ease * (1.5f - reputation / 100f) }?.let { return it }
        // otherwise strangers, seldom while nobody knows the place and oftener the better it is known: more of them,
        // and better armed, the richer it looks
        if (ids.isEmpty() || rnd.nextFloat() >= (Survivors.RAID_BASE + Survivors.RAID_KNOWN * exposure / 100f) * ease * seen) return null
        return party(rnd, ids)
    }
    /** People on the road with what they carry: [n] of them, belonging to no house. */
    fun wanderers(rnd: Random, ids: List<String>, n: Int): Band =
        List(n) { i -> Survivor(ids[rnd.nextInt(ids.size)], i < 2, if (i == 0 && rnd.nextFloat() < 0.4f) Arms.KNIFE else Arms.FISTS, rnd.nextInt()) }
            .let { m -> Band(nextId++, m, (Survivors.loot(rnd, n, 1f, 0f, 0f) + Survivors.gear(m)).toMutableList()) }
    /** [b] comes to live at the base by choice. */
    fun settle(b: Band) { onDeed?.invoke(Deed.SHELTER); b.mood = Mood.FRIENDLY; b.knows = 3; if (b !in residents) residents.add(b) }
    /** [b] was let in and robbed: they go with nothing, knowing the house and hating it. */
    fun fleece(b: Band): List<ItemType> { onDeed?.invoke(Deed.ROB); val took = b.loot.toList(); b.loot.clear(); b.mood = Mood.HOSTILE; b.knows = 3; b.sour(-100); if (b !in roaming) roaming.add(b); return took }
    /** Nights left in which whoever looked the place over may come back for it. */
    var cased = 0
    /** One armed stranger, standing where the cameras can see: belongs to nobody's household. */
    fun loner(rnd: Random, ids: List<String>): Band = Band(nextId++, listOf(Survivor(ids[rnd.nextInt(ids.size)], true, Arms.values()[(1 + rnd.nextInt(3)).coerceAtMost(Arms.values().size - 1)], rnd.nextInt())), ArrayList())
        .also { it.mood = Mood.HOSTILE }
    private fun party(rnd: Random, ids: List<String>): Band {
        val n = 1 + wealth / 34 + rnd.nextInt(2)
        return Band(nextId++, List(n) { Survivor(ids[rnd.nextInt(ids.size)], true, Arms.values()[(1 + wealth / 30 + rnd.nextInt(2)).coerceAtMost(Arms.values().size - 1)], rnd.nextInt()) }, ArrayList())
            .also { it.mood = Mood.HOSTILE; it.knows = 3; roaming.add(it) }
    }

    /** Bands held at the base and made to work, and bands that came to live there by choice. */
    val captives = ArrayList<Band>()
    val residents = ArrayList<Band>()

    private fun toRoad(b: Band) { leave(b); if (b !in roaming) roaming.add(b) }
    private fun takeAll(b: Band, bag: Inventory): Parting {
        val given = ArrayList<ItemType>(); val left = ArrayList<ItemType>()
        for (item in b.loot.toList()) if (bag.add(item)) { b.loot.remove(item); given.add(item) } else left.add(item)
        return Parting(given, left)
    }

    /**
     * Hostile: Exploit, of [who] (all the adults by default). Adults are robbed under threat; a child has their candy stolen. One time in
     * four they fight instead (null). Otherwise their share of what the band carries goes in the bag as far as it
     * fits, the player eats and rests on it (half of full health back), each of them thinks 75 worse of the player,
     * and the band takes to the road: a good third of them to come back armed.
     */
    fun exploit(b: Band, rnd: Random, bag: Inventory, player: Player, who: List<Survivor> = b.adults, resist: Boolean? = null,
                /** A perfect hand: something better comes with it, from wherever they had it hidden. */
                bonus: Boolean = false): Parting? {
        onDeed?.invoke(Deed.ROB)
        if (resist ?: (rnd.nextFloat() < Survivors.EXPLOIT_FIGHT)) { provoked(b); return null }
        val given = ArrayList<ItemType>(); val left = ArrayList<ItemType>()
        // Adults are robbed of their share of what the band carries, and the player eats and rests on it; a child
        // only has candy to take, which is no use to anybody.
        val grown = who.filter { it.adult }
        rep(-6)
        if (grown.isNotEmpty()) {
            for (item in b.shareOf(grown)) if (bag.add(item)) { b.loot.remove(item); given.add(item) } else left.add(item)
            player.health += player.maxHealth / 2
            // what was taken is eaten and rested on: stamina is three quarters higher until the next morning
            if (player.flush == 0) player.flush = (player.stat(Stat.STAMINA) * Survivors.EXPLOIT_STAMINA).toInt()
            if (bonus) Survivors.prize(rnd).let { if (bag.add(it)) given.add(it) else left.add(it) }
        }
        feel(b, -75, who); toRoad(b)
        if (rnd.nextFloat() < 0.35f) { b.mood = Mood.HOSTILE; Survivors.prepare(b, rnd) } else b.mood = Mood.WARY
        return Parting(given, left)
    }

    /**
     * Hostile: Degrade, of [who]: any of the family, children included. They are insulted and threatened. Three times in ten they snap and
     * fight (null). Otherwise each of them thinks 40 worse of the player (and any adult is weaker in a fight from now on), the
     * band drops one thing as it runs, and is on the road; one in five comes back armed.
     */
    fun degrade(b: Band, rnd: Random, bag: Inventory, who: List<Survivor> = b.adults, resist: Boolean? = null,
                /** A perfect hand: they drop two things as they run. */
                bonus: Boolean = false): Parting? {
        onDeed?.invoke(Deed.DEGRADE)
        if (resist ?: (rnd.nextFloat() < Survivors.DEGRADE_FIGHT)) { provoked(b); return null }
        for (m in who) m.broken++
        rep(-4)
        feel(b, -40, who)
        val given = ArrayList<ItemType>(); val left = ArrayList<ItemType>()
        hand(b, bag, given, left); if (bonus) hand(b, bag, given, left)
        toRoad(b)
        if (rnd.nextFloat() < 0.2f) { b.mood = Mood.HOSTILE; Survivors.prepare(b, rnd) } else b.mood = Mood.WARY
        return Parting(given, left)
    }

    /** A fight with [who] of the band's adults was won. When that was all of them the band is finished; otherwise
     *  the ones fought are gone from it and the rest hold it against the player. True when the band is finished. */
    /** Told of anything done to people that others will judge. */
    var onDeed: ((Deed) -> Unit)? = null
    /** Told of a deal struck at the trade table, and with whom. */
    var onDeal: ((Band, Deal) -> Unit)? = null
    fun felled(b: Band, who: List<Survivor>): Boolean {
        onDeed?.invoke(if (b.mood == Mood.HOSTILE) Deed.KILL_HOSTILE else Deed.KILL)
        if (who.containsAll(b.adults)) { beaten(b); return true }
        // the ones left saw it, and will say so
        b.members.removeAll(who); provoked(b); rep(-5); alarm += 5; return false
    }

    /** Hostile: Enslave, after the fight with [who] is won. They are taken to the base and made to work: the whole
     *  family when all its adults were fought, otherwise the ones fought, as a band of their own. True when the
     *  whole band went. */
    fun capture(b: Band, who: List<Survivor> = b.adults, cowed: Boolean = false): Boolean {
        onDeed?.invoke(Deed.CAPTURE)
        if (who.containsAll(b.adults)) {
            leave(b); roaming.remove(b); residents.remove(b); if (b !in captives) captives.add(b); b.sour(-100); b.mood = Mood.HOSTILE; b.cowed = cowed
            return true
        }
        b.members.removeAll(who); provoked(b); rep(-8)                // the ones left behind are witnesses
        captives.add(Band(nextId++, who, ArrayList()).also { it.sour(-100); it.mood = Mood.HOSTILE; it.cowed = cowed })
        return false
    }

    /** A friendly approach to people with a grudge: true when it lands and they stand down (unsure again). */
    fun calm(b: Band, rnd: Random): Boolean {
        if (b.mood != Mood.HOSTILE) return true
        if (rnd.nextFloat() >= Survivors.CALM) return false
        b.mood = Mood.WARY; return true
    }

    /** Friendly: Talk. They think 25 better of the player; the unsure come round half the time. */
    fun talk(b: Band, rnd: Random) { rep(1); if (rnd.nextFloat() < 0.3f) learn(b); feel(b, Survivors.TALK); if (b.mood == Mood.WARY && rnd.nextFloat() < 0.5f) b.mood = Mood.FRIENDLY }

    /** What changed hands in a Share: [gave] from the player to them, or [got] from them to the player ([left] when
     *  the bag had no room for it). */
    class Shared(val gave: ItemType?, val got: ItemType?, val left: ItemType?)

    /**
     * Friendly: Share. Something changes hands, one way or the other at even odds: the player's least healing item
     * goes to them, or one of their things comes to the player (whichever is possible when the other is not). They
     * think 50 better of the player and are friendly from then on.
     */
    fun share(b: Band, rnd: Random, bag: Inventory, haggle: Boolean = false): Shared {
        val theirs = b.loot.firstOrNull { it === Items.herb } ?: b.loot.firstOrNull()
        val slot = bag.slots.indices.filter { bag.slots[it]?.kind == ItemKind.HEAL }.minByOrNull { bag.slots[it]!!.heal }
        val give = if (slot == null) false else if (theirs == null) true else if (haggle) false else rnd.nextBoolean()
        b.mood = Mood.FRIENDLY; feel(b, Survivors.SHARE); rep(3); learn(b)
        if (give) { wealth += 3; val mine = bag.slots[slot!!]!!; bag.remove(slot); b.loot.add(mine); return Shared(mine, null, null) }
        if (theirs == null) return Shared(null, null, null)
        if (!bag.add(theirs)) return Shared(null, null, theirs)
        b.loot.remove(theirs); return Shared(null, theirs, null)
    }

    /** Whether [b] can be asked to the base: they must think better than 75 of the player. */
    fun recruitable(b: Band) = b.disposition > Survivors.RECRUIT
    /** Friendly: Recruit. They move into the base. */
    fun recruit(b: Band): Boolean {
        if (!recruitable(b)) return false
        onDeed?.invoke(Deed.SHELTER)
        rep(5); leave(b); roaming.remove(b); if (b !in residents) residents.add(b); b.mood = Mood.FRIENDLY
        return true
    }

    /** Friendly: Flee. Nothing changes between them and the player. Half the time it is they who go (true: they are
     *  on the road from then on); the other half the player does and they stay where they are. */
    fun flee(b: Band, rnd: Random): Boolean {
        if (!rnd.nextBoolean()) return false
        toRoad(b); return true
    }

    /** What the people at the base made while the player was out: captives by force, residents by choice. */
    fun produce(rnd: Random, bag: Inventory): Parting? {
        val given = ArrayList<ItemType>(); val left = ArrayList<ItemType>()
        for (b in captives + residents) if (rnd.nextFloat() < Survivors.LABOUR) { val item = Survivors.made(rnd); if (bag.add(item)) given.add(item) else left.add(item) }
        return if (given.isEmpty() && left.isEmpty()) null else Parting(given, left)
    }

    /** The captive band that turns on the player on this return, if any. */
    fun revolt(rnd: Random, heat: Float = 1f): Band? = captives.firstOrNull { !it.cowed && rnd.nextFloat() < Survivors.REVOLT * heat }
    /** A revolt that was not put down: they are out, armed, and on the road. */
    fun escaped(b: Band, rnd: Random) { captives.remove(b); if (b !in roaming) roaming.add(b); b.mood = Mood.HOSTILE; Survivors.prepare(b, rnd) }

    /** They got in: up to two things from the bag go with them (never keys or what is in hand). */
    fun plunder(b: Band, bag: Inventory, rnd: Random): List<ItemType> {
        val slots = bag.slots.indices.filter { bag.slots[it] != null && bag.slots[it]!!.kind != ItemKind.KEY && it != bag.equippedSlot }.shuffled(rnd).take(2)
        return slots.map { s -> bag.slots[s]!!.also { b.loot.add(it); bag.remove(s) } }
    }

    /** What a friendly band left at the base on this return, if anything: in the bag when it fits ([Parting.given]). */
    fun visit(rnd: Random, bag: Inventory): Parting? {
        val b = roaming.filter { it.mood == Mood.FRIENDLY && it.loot.isNotEmpty() }.firstOrNull { rnd.nextFloat() < Survivors.VISIT * (0.5f + reputation / 100f) } ?: return null
        b.knows = 3; wealth += 5                                       // they have been to the door, and seen what is behind it
        return greet(b, bag)
    }
}

/**
 * The hostile choices short of a fight are settled by a steady hand: a marker sweeps a bar and has to be stopped inside
 * a marked zone. Hit, they give way; missed, they fight. The zone is wider for a quick, sharp character and narrower
 * the better armed the people are, and Enslave asks the most.
 */
object Nerve {
    enum class Act(val ease: Float) { EXPLOIT(1f), DEGRADE(0.9f), ENSLAVE(0.7f) }
    const val MIN = 0.07f
    const val MAX = 0.45f
    /** Seconds for the marker to cross the bar once, and how many crossings before the chance is gone. */
    const val SWEEP = 0.85f
    const val SWEEPS = 6
    /** There-and-back bounces before the chance is gone, and how much of the zone is left on each. */
    const val BOUNCES = 3
    val SHRINK = floatArrayOf(1f, 0.72f, 0.5f)
    /** Which bounce (0, 1, 2) the marker is on [t] seconds in, when one crossing takes [sweep] seconds. */
    fun bounce(t: Float, sweep: Float = SWEEP) = (t / (2f * sweep)).toInt().coerceIn(0, BOUNCES - 1)
    /** A zone of [width] from [start], shrunk about its middle for [bounce]: its start and width. */
    fun shrunk(start: Float, width: Float, bounce: Int): Pair<Float, Float> { val w = width * SHRINK[bounce.coerceIn(0, BOUNCES - 1)]; return (start + (width - w) / 2f) to w }
    /** The zone's width as a share of the bar. Children put up nothing. */
    fun zone(act: Act, player: Player, who: List<Survivor>, reputation: Int = 50): Float {
        val arms = who.filter { it.adult }.maxOfOrNull { it.arms.ordinal } ?: -2
        val w = 0.24f * wits(player) - 0.03f * arms
        val knack = 1f + (if (player.has(Perk.LIGHT_FINGERS)) 0.2f else 0f) + (if (player.has(Perk.INTIMIDATE)) 0.25f else 0f)
        val fear = 1f + ((50 - reputation) / 50f).coerceAtLeast(0f) * 0.25f
        return (w * act.ease * knack * fear).coerceIn(MIN, MAX)
    }
    /** What intellect does to every meter: the green and gold are this much wider (1 at an ordinary 5, up to 1.6). */
    fun wits(player: Player) = (1f + 0.012f * (player.stat(Stat.INTELLECT) - 5)).coerceIn(0.9f, 1.6f)
    /** What agility does to every meter: the marker takes this much longer to cross (1 at an ordinary 5, up to 1.8). */
    fun poise(player: Player) = (1f + 0.016f * (player.stat(Stat.AGILITY) - 5)).coerceIn(0.9f, 1.8f)
    /** Where the marker is (0..1 along the bar) [t] seconds in: back and forth. */
    fun marker(t: Float, sweep: Float = SWEEP): Float { val p = (t / sweep) % 2f; return if (p <= 1f) p else 2f - p }
    fun over(t: Float) = t >= SWEEP * SWEEPS
    fun hit(at: Float, start: Float, width: Float) = at in start..(start + width)
    /** The middle third of the zone is gold: stopped there, the result is the better one. */
    fun perfect(at: Float, start: Float, width: Float, share: Float = GOLD) = at in (start + width * (1f - share) / 2f)..(start + width * (1f + share) / 2f)
    const val GOLD = 1f / 3f
    /** The share of the zone that is gold for [player]. */
    fun gold(player: Player) = if (player.has(Perk.KEEN_EYE)) 0.5f else GOLD
    /** A swing in a fight: the marker crosses in [SWING] seconds and bounces there and back up to [BOUNCES] times, the zone
     *  shorter each time; this is the zone and how a stop grades (0, 1, 2). Left to run out, the blow is a glancing one. */
    const val SWING = 0.5f
    fun swingOver(t: Float) = t >= SWING * 2f * BOUNCES
    const val SWING_START = 0.52f
    const val SWING_WIDTH = 0.36f
    /** The swing's zone for somebody with [wits] (see [wits]) on [bounce]: wider about the same middle, inside the bar. */
    fun swingZone(wits: Float, bounce: Int): Pair<Float, Float> {
        val w = (SWING_WIDTH * wits).coerceAtMost(0.58f); val start = (SWING_START + SWING_WIDTH / 2f - w / 2f).coerceAtMost(0.98f - w)
        return shrunk(start, w, bounce)
    }
    fun swing(at: Float, bounce: Int = 0, wits: Float = 1f): Int { val (s, w) = swingZone(wits, bounce); return if (!hit(at, s, w)) 0 else if (perfect(at, s, w)) 2 else 1 }
}
