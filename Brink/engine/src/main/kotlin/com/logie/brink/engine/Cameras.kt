package com.logie.brink.engine

import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.hypot
import kotlin.random.Random

/**
 * A camera carried out and put up at another house. [house] is the house it watches, ([x], [y]) the spot on the map
 * (its front step), and [metres] the straight line back to the base: the farther, the weaker the [signal].
 */
class PlacedCamera(val name: String, val house: Int, val x: Float, val y: Float, val metres: Float) {
    /** How much of the picture gets home, 1 at the base down to [Cameras.WEAKEST] at [Cameras.REACH] metres. */
    val signal get() = (1f - metres / Cameras.REACH).coerceIn(Cameras.WEAKEST, 1f)
}

/** The others waiting out of sight of the door while one of them stands at the kerb: [size] of them, in view of base camera [camera]. */
class Ambush(val camera: Int, val size: Int) {
    /** Somebody looked at that camera while they were there. */
    var spotted = false
        internal set
}

/** One of the five going by on the cameras before they are met: who (the figure to draw) and what is seen of them. */
class Passer(val who: String, val line: String)

/**
 * A flare seen at night: it went up from [house], [bearing] of the base and about [metres] off, and what it marks is
 * there until the end of day [until]. [armed] says others got there first.
 */
class Flare(val house: Int, val until: Int, val bearing: String, val metres: Int, val armed: Boolean)

/** What going through the pockets of a body in the street came to. */
class Rummage(val found: List<ItemType>, val hurt: Int, val line: String)

/**
 * Everything the cameras add to a game beyond the street's reading: the base's six cameras going dark and being
 * mended, cameras put up at other houses, and what is seen on them (bait at the door and the ones waiting, the five
 * going by before they are met, bodies in the street, lit windows, a flare). The random parts happen only while
 * [Game.extremes] is on.
 */
class Cameras(private val game: Game) {
    private val hood get() = game.neighborhood
    private val camp get() = game.camp
    private val night get() = camp.hour.ordinal >= Hour.NIGHT.ordinal
    /** A roll that is the same all section for the same [id] and [salt], so what a camera shows does not flicker. */
    private fun roll(salt: Int, id: Int) = Random(hood.seed * 7_907L + camp.day * 131L + camp.hour.ordinal * 17L + id * 1_000_003L + salt).nextFloat()

    // ---- the base's own cameras
    internal val out = HashSet<Int>()
    /** The base cameras (by number, 1 to [BASE]) that are out: static and no picture until mended. */
    val broken: Set<Int> get() = out
    private fun knock(among: Iterable<Int>, rnd: Random, how: String) {
        val up = among.filter { it !in out }; if (up.isEmpty()) return
        val cam = up[rnd.nextInt(up.size)]; out.add(cam)
        game.notices.add("CAM %02d %s. It shows nothing until it is mended (Camp > Cameras).".format(cam, how))
    }
    /** Puts camera [camera] right again: [REPAIR] parts from the stash and a section of the day. */
    fun mend(camera: Int): Boolean {
        if (!game.canAct || camera !in out || camp.parts(game.stash) < REPAIR) return false
        repeat(REPAIR) { game.stash.removeAt(game.stash.indexOfFirst { it.kind == ItemKind.PART }) }
        out.remove(camera); return game.spend()
    }
    /** Builds a camera unit at the bench once the night optics are in: [PARTS] parts and a section. It goes to the stash. */
    fun assemble(): Boolean {
        if (!game.canAct || camp.level(Upgrade.OPTICS) == 0 || camp.parts(game.stash) < PARTS) return false
        repeat(PARTS) { game.stash.removeAt(game.stash.indexOfFirst { it.kind == ItemKind.PART }) }
        game.stash.add(ITEM); return game.spend()
    }

    // ---- who sits at the monitors
    private val sentries = HashSet<Player>()
    fun sentry(p: Player) = p in sentries
    /** Sets [p] to the monitors, or takes them off; true when they are now on watch. */
    fun post(p: Player): Boolean { if (!sentries.remove(p)) sentries.add(p); return p in sentries }
    /** One of the party is at the monitors: not whoever leads or goes along, who are the ones that go out. */
    val manned get() = sentries.any { it in game.party && it !== game.player && it !== game.companion && it.health > 0 }

    // ---- what a section of the day brings
    private val looked = HashSet<Int>()
    private var trap: Ambush? = null
    /** The ones waiting for whoever goes out to the person at the kerb, if that person is bait. */
    val ambush: Ambush? get() = trap?.takeIf { game.lurker != null }
    /** Whoever of the five is going by this section. */
    var passer: Passer? = null
        private set
    private val sighted = HashSet<String>()
    private val lying = ArrayList<Int>()
    /** Bodies in the street out front that can still be gone through. */
    val bodies get() = lying.size
    private var lit: Flare? = null
    /** The flare whose day it still is. */
    val flare: Flare? get() = lit?.takeIf { camp.day <= it.until }
    private val missed = ArrayList<String>()
    /** What went by that belongs in the morning's log; asked for once a night. */
    internal fun overnight(): List<String> = missed.toList().also { missed.clear() }

    /** Base camera [camera] is on the monitor. Whoever waits in its view is seen, unless it is out, fogged or too dark. */
    fun look(camera: Int) {
        if (camera in out || game.outlook.fog || game.vague) return
        looked.add(camera); ambush?.let { if (it.camera == camera) it.spotted = true }
    }

    /** The section is ending and whoever was out there is about to go: a scout left alone may put a camera out on the way. */
    internal fun before(rnd: Random) {
        if (game.extremes && game.lurker == Game.Lurk.SCOUT && rnd.nextFloat() < SMASH) knock(FRONT, rnd, "has been smashed by the man who was watching the house")
        passer?.let { if (game.watched || rnd.nextFloat() < 0.5f) missed.add(it.line) }
    }

    /** A new section, with its street already rolled: bodies age, armed people leave some, and the rare things are rolled. */
    internal fun section(rnd: Random) {
        val o = game.outlook
        looked.clear(); passer = null; trap = null
        for (i in lying.indices.reversed()) if (--lying[i] <= 0) lying.removeAt(i)
        if (o.raiders) repeat(RAIDER_BODIES) { if (lying.size < MOST_BODIES) lying.add(BODY_SECTIONS) }
        if (!game.extremes) return
        if (o.rain == Rain.STORM && rnd.nextFloat() < STORM_BREAK) knock(1..BASE, rnd, "has gone dark in the storm")
        if (!o.fog && !o.herd && !game.vague) game.strangers.mapNotNull { Recruits.of(it.id) }
            .firstOrNull { val due = game.due(it); camp.day >= due - 1 && "${it.who}/$due" !in sighted && it.who in SEEN && rnd.nextFloat() < SIGHTING }?.let { r ->
                sighted.add("${r.who}/${game.due(r)}"); passer = Passer(r.who, SEEN.getValue(r.who))
                if (game.watched) game.notices.add("From the monitors: " + SEEN.getValue(r.who))
            }
        if (night && flare == null && rnd.nextFloat() < FLARE) fire(rnd)
    }

    /** Somebody has come to stand out front: alone, they may be bait for others who keep out of sight of the door. */
    internal fun bait(l: Game.Lurk, rnd: Random) {
        trap = if (game.extremes && l != Game.Lurk.REFUGEES && rnd.nextFloat() < DECOY) Ambush(if (rnd.nextBoolean()) SIDE else YARD, 2 + rnd.nextInt(2)) else null
    }
    /** [n] armed people who belong to no household. */
    fun gang(rnd: Random, ids: List<String>, n: Int): Band = hood.bands.loner(rnd, ids).also { b ->
        repeat(n - 1) { b.members.add(Survivor(ids[rnd.nextInt(ids.size)], true, Arms.values()[1 + rnd.nextInt(3)], rnd.nextInt())) } }
    /**
     * The trap goes off on [band]. With [first] the party knew and hit first: the one at the kerb starts at half
     * health. Walked into blind, whoever leads takes [AMBUSH_HIT] before anything else (it does not kill).
     */
    fun spring(band: Band, first: Boolean): List<Enemy> {
        val foes = band.enemies()
        if (first) foes.firstOrNull()?.let { it.hp = (it.maxHp / 2).coerceAtLeast(1) }
        else game.player.health = (game.player.health - AMBUSH_HIT).coerceAtLeast(1)
        return foes
    }

    /** [n] more lie in the street out front after a fight there. */
    fun fell(n: Int) { repeat(n) { if (lying.size < MOST_BODIES) lying.add(BODY_SECTIONS) } }
    /**
     * Out of the front door to one of the bodies in the street. It takes no section. There may be something on it
     * ([BODY_LOOT], into the stash), it may not be as dead as it looked ([BODY_RISK], [BODY_HURT] health, never the
     * last of it), and being out there is seen: [BODY_NOISE] on what is known of the base, and by armed people if any
     * are passing. Null when there is no body left.
     */
    fun search(rnd: Random): Rummage? {
        if (lying.isEmpty()) return null
        lying.removeAt(0)
        val found = if (rnd.nextFloat() < BODY_LOOT) listOf(Survivors.made(rnd)) else emptyList()
        game.stash.addAll(found)
        val hurt = if (rnd.nextFloat() < BODY_RISK) BODY_HURT else 0
        if (hurt > 0) game.player.health = (game.player.health - hurt).coerceAtLeast(1)
        hood.bands.noise(BODY_NOISE)
        val seen = game.outlook.raiders && rnd.nextFloat() < game.outlook.seen
        if (seen) hood.bands.watched = true
        val line = (if (found.isEmpty()) "You go through the pockets with the street at your back. Nothing worth the walk."
            else "You go through the pockets with the street at your back: " + found.joinToString(", ") { it.name } + ", for the stash.") +
            (if (hurt > 0) " It was not as dead as it looked: it has hold of your arm before you are clear." else "") +
            if (seen) " The armed people up the street watched you do it, and which door you went back to." else " Anybody at a window saw which door you came out of."
        return Rummage(found, hurt, line)
    }

    private fun fire(rnd: Random) {
        val b = hood.base ?: return; val h = hood.houses.filter { !it.base }.let { if (it.isEmpty()) return else it[rnd.nextInt(it.size)] }
        val f = Flare(h.id, camp.day + 1, compass(h.cx - b.cx, h.cy - b.cy), (Math.round(hypot(h.cx - b.cx, h.cy - b.cy) * MapScale.METRES_PER_PIXEL / 10f) * 10).coerceAtLeast(10), rnd.nextFloat() < FLARE_ARMED)
        lit = f
        game.notices.add("A red flare goes up over the roofs to the ${f.bearing}, about ${f.metres} m off, and hangs there a while. Somebody wanted to be found. Whatever is there will not be there after tomorrow.")
    }
    /** The flare that went up from [house], while its day lasts. */
    fun flareAt(house: MapHouse): Flare? = flare?.takeIf { it.house == house.id }
    /** At the house the flare came from: what whoever fired it left, [FLARE_LOOT] good things into the bag as far as they fit. */
    fun claim(house: MapHouse, rnd: Random): String? {
        flareAt(house) ?: return null; lit = null
        val all = List(FLARE_LOOT) { Loot.bonus(rnd) }; val got = all.filter { game.inventory.add(it) }
        return "Whoever fired the flare is not here now. What they had with them is: " + all.joinToString(", ") { it.name } + "." +
            if (got.size < all.size) " The bag will not hold all of it." else ""
    }
    /** The flare came to nothing for the party (they ran from who was there). */
    fun spent() { lit = null }

    // ---- other houses, as seen from outside
    /** The houses nearest the base, which its cameras can see something of. */
    fun neighbours(): List<MapHouse> { val b = hood.base ?: return emptyList()
        return hood.houses.filter { !it.base }.sortedBy { hypot(it.cx - b.cx, it.cy - b.cy) }.take(NEAR) }
    /** The base camera that looks the way of [h]: the front yard's for houses out front, the back yard's for those
     *  behind, the side yard's and the driveway's for those to either side. */
    fun facing(h: MapHouse): Int { val b = hood.base ?: return FRONT_YARD
        val dx = h.cx - b.cx; val dy = h.cy - b.cy; val f = dx * b.front.x + dy * b.front.y; val r = dx * b.right.x + dy * b.right.y
        return if (abs(f) >= abs(r)) (if (f > 0) FRONT_YARD else YARD) else if (r < 0) SIDE else DRIVE }
    /**
     * How many adults of [house]'s household the first visit will find at home: the same roll [HouseVisit.of] makes,
     * from the same seed, with today's weather keeping people in. (A house whose every room holds the dead has nobody
     * in it whatever this says.)
     */
    internal fun expected(house: MapHouse): Int {
        val n = hood; val plan = n.plan(house) ?: return 0
        val seed = n.seed * 1_000_003L + house.id
        val (ransacked, bloody) = HouseVisit.states(plan, seed)
        val art = RoomArtCatalog.assign(plan, seed, ransacked, bloody)
        val rooms = plan.rooms.filter { it.id in art }.map { art.getValue(it.id).condition }.toMutableList()
        if (rooms.isEmpty()) return 0
        val yardState = when { bloody.isNotEmpty() -> if (seed % 2L == 0L) RoomState.BLOODY else RoomState.RANSACKED; ransacked.isNotEmpty() -> RoomState.RANSACKED; else -> RoomState.TIDY }
        val yards = RoomArtCatalog.of(RoomKind.YARD, yardState).ifEmpty { RoomArtCatalog.of(RoomKind.YARD) }
        if (yards.isNotEmpty()) rooms.add(yards[Math.floorMod(seed * 31 + 5, yards.size.toLong()).toInt()].condition)
        fun share(c: RoomState) = rooms.count { it == c } / rooms.size.toFloat()
        val p = Survivors.presence(share(RoomState.TIDY), share(RoomState.RANSACKED), share(RoomState.BLOODY)) + n.shelter
        val r = Random(n.seed * 15_485_863L + house.id * 1_000_003L + 11)
        return (0 until plan.household.adults).count { r.nextFloat() < p }
    }
    /** Whether anybody lives in [house] now: the household met there if it has been entered, otherwise what the first visit will find. */
    fun occupied(house: MapHouse): Boolean {
        if (house.base) return true
        val home = hood.bands.home
        return if (home.containsKey(house.id)) home[house.id] != null else expected(house) > 0
    }
    /**
     * Whether people come and go at [house]'s door, as a placed camera there reports it ([report]): a household not
     * yet met that is living there, or one of which only some are at home. Read only; for the pictures.
     */
    fun comings(house: MapHouse): Boolean {
        if (house.base) return false
        val home = hood.bands.home; val band = home[house.id]
        return when {
            band != null -> band.met == 0
            home.containsKey(house.id) -> false
            else -> { val e = expected(house); e > 0 && e < (hood.plan(house)?.household?.adults ?: 0) }
        }
    }
    /**
     * Whether [house]'s front door stands open today, seen from the street. A house nobody lives in stays shut. A house
     * with people coming and going stands open; any other lived-in house is open on about half the days, decided once a
     * day, so a door open one day and shut the next means somebody is inside. Read only; for the pictures.
     */
    fun ajar(house: MapHouse): Boolean = when {
        house.base || !occupied(house) -> false
        comings(house) -> true
        else -> Random(hood.seed * 7_919L + camp.day * 104_729L + house.id * 1_000_003L).nextFloat() < AJAR
    }
    /** What the snow up to [house]'s door shows from the street, from who is there now: nobody leaves it untouched,
     *  people coming and going leave prints both ways, anybody else went in and stayed. Read only; for the pictures. */
    fun prints(house: MapHouse): Prints = when { !occupied(house) -> Prints.UNTOUCHED; comings(house) -> Prints.BOTH; else -> Prints.INSIDE }
    /** A lit window in [house] tonight: only after dark, only with somebody living there, and seldom ([LIT] a section). */
    fun window(house: MapHouse): Boolean = night && !game.outlook.fog && !house.base && roll(17, house.id) < LIT && occupied(house)
    /** The state [cam]'s house is in, which is the state of the street in front of it. */
    fun look(cam: PlacedCamera): RoomState { val h = hood.houses.firstOrNull { it.id == cam.house } ?: return RoomState.TIDY; val plan = hood.plan(h) ?: return RoomState.TIDY
        val (ransacked, bloody) = HouseVisit.states(plan, hood.seed * 1_000_003L + h.id)
        return if (bloody.isNotEmpty()) RoomState.BLOODY else if (ransacked.isNotEmpty()) RoomState.RANSACKED else RoomState.TIDY }

    /** What base camera [camera] shows beyond the street's reading, a line each. */
    fun notes(camera: Int): List<String> {
        val lines = ArrayList<String>(); val pile = camp.pile
        if (pile > 0 && camera == SIDE) lines += "${pressed(pile)} of the dead are pressed against the side fence."
        if (pile > 0 && camera == YARD) lines += "The side fence is bowing in: ${pressed(pile)} of the dead are leaning on it."
        if (!game.vague) ambush?.let { if (it.camera == camera) lines += "${it.size} people are crouched against the wall here, out of sight of the door." }
        if (camera in FRONT) {
            passer?.let { lines += it.line }
            if (bodies > 0) lines += (if (bodies == 1) "A body lies in the street out front." else "$bodies bodies lie in the street out front.") + " Tap one to go out and search it."
        }
        val b = hood.base
        if (b != null) for (h in neighbours()) if (facing(h) == camera && window(h))
            lines += "A light shows in a window of number ${h.number}, to the ${compass(h.cx - b.cx, h.cy - b.cy)}. Somebody is at home there."
        return lines
    }

    // ---- cameras put up at other houses
    private val up = ArrayList<PlacedCamera>()
    /** The cameras put up away from the base, in the order they follow the base's own on the monitor. */
    val placed: List<PlacedCamera> get() = up
    fun at(house: MapHouse): PlacedCamera? = up.firstOrNull { it.house == house.id }
    /** The name offered for a camera at [house]. */
    fun suggest(house: MapHouse) = "House ${house.number}"
    /** Whether the camera unit in the bag's [slot] can be put up at [house]: not at the base, one to a house, [MOST] in all. */
    fun canPlace(slot: Int, house: MapHouse) = !house.base && game.inventory.slots.getOrNull(slot) === ITEM && at(house) == null && up.size < MOST
    /** Puts the camera unit in the bag's [slot] up at [house] under [name]. It takes no section: the trip there did. */
    fun place(slot: Int, house: MapHouse, name: String): PlacedCamera? {
        if (!canPlace(slot, house)) return null
        game.inventory.remove(slot)
        val step = hood.doorStep(house); val from = hood.base?.let { hood.doorStep(it) } ?: step
        return PlacedCamera(name.trim().take(NAME).ifEmpty { suggest(house) }, house.id, step.x, step.y, step.dist(from) * MapScale.METRES_PER_PIXEL).also { up.add(it) }
    }
    /** Takes [cam] down while at its house: a section of the day, and the unit goes back in the bag (which needs the room). */
    fun remove(cam: PlacedCamera): Boolean {
        if (cam !in up || !game.canAct || !game.inventory.add(ITEM)) return false
        up.remove(cam); return game.spend()
    }
    /**
     * The street as [cam] has it: the weather is the base's, but how many of the dead are about is that street's own
     * (a step quieter a quarter of the time, a step worse a quarter of the time), and so is whether armed people or
     * something worse are on it. A herd is everywhere.
     */
    fun local(cam: PlacedCamera): Outlook { val o = game.outlook
        if (o.herd) return o
        val v = roll(1, cam.house); val dead = Dead.values()[(o.dead.ordinal + if (v < 0.25f) -1 else if (v < 0.75f) 0 else 1).coerceIn(0, Dead.values().size - 1)]
        return Outlook(o.rain, dead, roll(2, cam.house) < Outlook.RAIDERS * o.road, o.fog, o.cold, false, roll(3, cam.house) < Outlook.SPECIAL, o.snow, o.cover, o.season) }
    /** The camera that covers [house]: the nearest one within [RANGE] metres of its door. */
    fun covering(house: MapHouse): PlacedCamera? { val step = hood.doorStep(house)
        return up.filter { hypot(it.x - step.x, it.y - step.y) * MapScale.METRES_PER_PIXEL <= RANGE }.minByOrNull { hypot(it.x - step.x, it.y - step.y) } }
    /** What a trip to [house] goes out into: its street as a camera there has it, or the base's reading when none covers it. */
    fun over(house: MapHouse): Outlook = covering(house)?.let { local(it) } ?: game.outlook
    /** What [cam] shows: its street's reading, then the comings and goings at its house. */
    fun report(cam: PlacedCamera): List<String> {
        val o = local(cam); val lines = ArrayList(o.read(game.vague, camp.level(Upgrade.SCANNER) > 0))
        val h = hood.houses.firstOrNull { it.id == cam.house }
        if (o.fog || h == null) return lines
        val home = hood.bands.home; val n = h.number
        val band = home[h.id]
        lines += when {
            band != null && band.met > 0 -> (if (band.members.size == 1) "${band.speaker.name} ${band.surname} is at home in number $n." else "The ${band.surname} family are at home in number $n.") +
                if (band.mood == Mood.HOSTILE) " Somebody is kept at the window, watching the street." else ""
            band != null -> "Somebody is living in number $n: people come and go at the door."
            home.containsKey(h.id) -> "Number $n stands empty. Whoever lived there has gone, and nobody has come in their place."
            expected(h) == 0 -> "Nobody goes in or out of number $n."
            expected(h) < (hood.plan(h)?.household?.adults ?: 0) -> "Somebody is living in number $n: people come and go at the door."
            else -> "Somebody is living in number $n, and keeps indoors."
        }
        if (window(h)) lines += "A light shows in one of its windows."
        if (flareAt(h) != null) lines += "This is where the flare went up from."
        return lines
    }

    /** All of the above for [Save], as plain values; whoever is set to the monitors by their place in the party. */
    internal fun save(): Map<String, Any?> = linkedMapOf(
        "out" to out.sorted(), "sentries" to sentries.map { game.party.indexOf(it) }.filter { it >= 0 }.sorted(), "looked" to looked.sorted(),
        "trap" to trap?.let { listOf(it.camera, it.size, it.spotted) }, "passer" to passer?.who, "sighted" to sighted.sorted(), "lying" to lying.toList(),
        "flare" to lit?.let { listOf(it.house, it.until, it.bearing, it.metres, it.armed) }, "missed" to missed.toList(),
        "up" to up.map { listOf(it.name, it.house, it.x, it.y, it.metres) })
    /** Puts back what [save] gave, once the party is in place. Whatever [m] lacks is as in a new game. */
    internal fun load(m: Map<*, *>) {
        fun ints(k: String) = m.list(k).mapNotNull { it.num()?.toInt() }
        reset(); out += ints("out").filter { it in 1..BASE }; sentries += ints("sentries").mapNotNull { game.party.getOrNull(it) }; looked += ints("looked"); lying += ints("lying")
        sighted += m.list("sighted").filterIsInstance<String>(); missed += m.list("missed").filterIsInstance<String>()
        trap = m.list("trap").takeIf { it.size >= 3 }?.let { t -> Ambush(t[0].num()?.toInt() ?: YARD, t[1].num()?.toInt() ?: 2).also { it.spotted = t[2] == true } }
        passer = m.str("passer")?.let { who -> SEEN[who]?.let { Passer(who, it) } }
        lit = m.list("flare").takeIf { it.size >= 5 && it[0] is Number }?.let { f -> Flare(f[0].num()!!.toInt(), f[1].num()?.toInt() ?: 0, f[2] as? String ?: "north", f[3].num()?.toInt() ?: 10, f[4] == true) }
        for (x in m.list("up")) { val c = x as? List<*> ?: continue; val name = c.getOrNull(0) as? String ?: continue; if (c.size < 5) continue
            up.add(PlacedCamera(name, c[1].num()?.toInt() ?: continue, c[2].num()?.toFloat() ?: 0f, c[3].num()?.toFloat() ?: 0f, c[4].num()?.toFloat() ?: 0f)) }
    }

    internal fun reset() { out.clear(); sentries.clear(); looked.clear(); trap = null; passer = null; sighted.clear(); lying.clear(); lit = null; missed.clear(); up.clear() }

    companion object {
        /** The share of days a lived-in house without comings and goings has its door open. */
        const val AJAR = 0.5f
        /** The camera unit: found seldom in other houses, or built at the base, and put up from the bag at a house. */
        val ITEM = ItemCatalog.get("camera_unit")!!
        /** The base's cameras by number, and which of them look at the front of the house. */
        const val BASE = 6
        const val SIDE = 2
        const val DRIVE = 4
        const val FRONT_YARD = 5
        const val YARD = 6
        val FRONT = listOf(3, 4, 5)
        /** The chance somebody alone out front is bait, and what walking into it blind costs whoever leads. */
        const val DECOY = 0.15f
        const val AMBUSH_HIT = 15
        /** A section's chance that one of the five who is due (from the day before they can be met) goes by on the cameras. */
        const val SIGHTING = 0.25f
        /** Bodies armed people leave in the street as they pass, how many can lie there, and the sections they last. */
        const val RAIDER_BODIES = 2
        const val MOST_BODIES = 6
        const val BODY_SECTIONS = 4
        /** Going through a body: the chance of one thing on it, of it not being dead, what that costs, and what being out there adds to what is known of the base. */
        const val BODY_LOOT = 0.55f
        const val BODY_RISK = 0.12f
        const val BODY_HURT = 8
        const val BODY_NOISE = 2f
        /** How many of the nearest houses the base cameras see, and a night section's chance of a lit window in one that is lived in. */
        const val NEAR = 4
        const val LIT = 0.06f
        /** A night section's chance of a flare, the chance armed people are at it, and the good things left there. */
        const val FLARE = 0.02f
        const val FLARE_ARMED = 0.6f
        const val FLARE_LOOT = 2
        /** A section of storm's chance of putting a base camera out, a scout's of smashing one as he goes, and the parts mending takes. */
        const val STORM_BREAK = 0.03f
        const val SMASH = 0.05f
        const val REPAIR = 2
        /** The first look into a thing in another house: the chance a camera unit is in it. Parts to build one at the base. */
        const val FIND = 0.008f
        const val PARTS = 6
        /** Placed cameras: how many, the length of a name, the metres at which the signal is at its [WEAKEST], and how far from one a house still counts as covered. */
        const val MOST = 6
        const val NAME = 16
        const val REACH = 160f
        const val WEAKEST = 0.1f
        const val RANGE = 40f

        /** How many of the dead are drawn on the fence for a [pile] of 1 to 3. */
        fun pressed(pile: Int) = pile * 2
        /** Whether the thing being looked into for the first time holds a camera unit. */
        fun hidden(rnd: Random, game: Game) = game.extremes && rnd.nextFloat() < FIND
        /** The way from the base to something ([dx] east, [dy] south on the map), in words. */
        fun compass(dx: Float, dy: Float): String =
            listOf("north", "north-east", "east", "south-east", "south", "south-west", "west", "north-west")[Math.floorMod(Math.round(Math.toDegrees(atan2(dx.toDouble(), -dy.toDouble())) / 45.0).toInt(), 8)]

        /** What the cameras catch of each of the five before they are met; no names, since nobody knows them yet. */
        val SEEN = mapOf(
            "jill" to "A woman in dark clothes tries a door up the street, goes in, and does not come out again.",
            "claire" to "A young woman wheels a bicycle with a flat tyre past the house, looking at every window.",
            "brad" to "A man in half a uniform goes by slowly, holding one arm, and looks a long time at the chimney.",
            "ben" to "A very big man carries somebody into a house up the street and shuts the door behind him.",
            "briefcase_woman" to "A woman in an office coat sits in a parked car up the street, writing in a notebook.")
    }
}
