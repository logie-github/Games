package com.logie.brink.engine

import kotlin.random.Random

/**
 * A random source whose whole state is one number, so that a save can carry it and the street goes on being rolled
 * from where it was (SplitMix64).
 */
internal class Dice(var state: Long) : Random() {
    override fun nextBits(bitCount: Int): Int {
        state += -0x61c8864680b583ebL
        var z = state
        z = (z xor (z ushr 30)) * -0x40a7b892e31b1a47L; z = (z xor (z ushr 27)) * -0x6b2fb644ecceee15L; z = z xor (z ushr 31)
        return (z ushr 32).toInt().ushr(32 - bitCount) and (-bitCount shr 31)
    }
}

// Reading a parsed save: every getter takes the value to fall back on, so a field a save lacks (an older build wrote
// it) or holds as the wrong kind of thing reads as the default and never throws.
internal fun Any?.num(): Number? = this as? Number
internal fun Map<*, *>.int(k: String, d: Int = 0): Int = this[k].num()?.toInt() ?: d
internal fun Map<*, *>.flt(k: String, d: Float = 0f): Float = this[k].num()?.toFloat()?.takeIf { it.isFinite() } ?: d
internal fun Map<*, *>.bool(k: String, d: Boolean = false): Boolean = this[k] as? Boolean ?: d
internal fun Map<*, *>.str(k: String): String? = this[k] as? String
/** Whole numbers too wide for a JSON number (seeds, the state of [Dice]) are written as text. */
internal fun Map<*, *>.long(k: String, d: Long = 0L): Long = str(k)?.toLongOrNull() ?: d
internal fun Map<*, *>.list(k: String): List<Any?> = this[k] as? List<*> ?: emptyList<Any?>()
internal fun Map<*, *>.obj(k: String): Map<*, *> = this[k] as? Map<*, *> ?: emptyMap<String, Any?>()
/** An enum by its name; a name this build does not know reads as [d]. */
internal inline fun <reified E : Enum<E>> Map<*, *>.pick(k: String, d: E): E = named<E>(this[k]) ?: d
internal inline fun <reified E : Enum<E>> named(v: Any?): E? = enumValues<E>().firstOrNull { it.name == v }

/**
 * A whole run as one string, and back. There is one save and no going back on it: the app writes it whenever the
 * party is at the base with nothing under way, and deletes it when the run ends.
 *
 * **Format.** One JSON object. `"v"` is the [VERSION] that wrote it; the other members are sections named for what
 * they hold (`game`, `party`, `bag`, `stash`, `camp`, `supplies`, `cams`, `record`, `hood`, ...). Things are written
 * by their id, enums by name, people of the party and trails by their place in their list, households by their id.
 * Numbers too wide for JSON (the seed, the state of the dice) are text. Sets and maps are written in a fixed order,
 * so the same state always gives the same string.
 *
 * **Reading.** Every field is read with a default: what a save lacks (an older build did not write it) stays as a
 * new game has it, and members this build does not know are ignored. A string that is not such an object, has no
 * version or a later one than [VERSION], or holds a party with nobody in it, is reported as unusable by [read]; nothing here throws.
 *
 * **Adding a field.** Write it in [write] (or in the `save()` of the class that keeps it private) and read it with a
 * default in [read] (or that class's `load()`). [VERSION] only needs to go up when an old field changes its meaning.
 *
 * **What is not kept.** Anything that only exists during a trip: the walk planned on the map, the house being
 * visited and its clock, a fight, the outlook the trip set out under. A save is only written at the base. The room
 * of the base being looked at is not kept either: a loaded run opens in the living room.
 */
object Save {
    const val VERSION = 1

    private val items: Map<String, ItemType> by lazy {
        (ItemCatalog.all + listOf(Items.knife, Items.flashlight, Items.antiseptic, Items.firstAid, Items.painkillers, Items.houseKey, Supplies.tin, Supplies.dried, Supplies.batteries) + Gear.all).associateBy { it.id }
    }
    /** The thing saved as [id]; null for an id this build does not know, which is then left out. */
    fun item(id: String?): ItemType? = id?.let { items[it] }
    private fun things(v: Any?): List<ItemType> = (v as? List<*>).orEmpty().mapNotNull { item(it as? String) }
    private fun ids(l: Iterable<ItemType>) = l.map { it.id }

    // ---- out

    /** [g] as a string. Meant for a game at the base: a trip under way is not part of it. */
    fun write(g: Game): String = StringBuilder().also { put(tree(g), it) }.toString()

    private fun tree(g: Game): Map<String, Any?> {
        val n = g.neighborhood; val b = n.bands; val bag = g.inventory; val s = g.supplies; val r = g.record; val c = g.camp
        val all = (b.home.values.filterNotNull() + b.roaming + b.captives + b.residents + listOfNotNull(b.dealings.caller?.band)).distinct()
        return linkedMapOf(
            "v" to VERSION,
            "game" to g.save(), "permadeath" to g.permadeath, "extremes" to g.extremes,
            "notices" to g.notices.toList(), "log" to g.log.toList(), "outlook" to outlook(g.outlook),
            "trails" to g.trails.map { linkedMapOf("kind" to it.kind.name, "spot" to it.spot.name, "up" to it.up, "noted" to it.noted, "sections" to it.sections, "snowed" to it.snowed) },
            "party" to g.party.map { player(it) }, "strangers" to g.strangers.map { it.id },
            "bag" to linkedMapOf("slots" to bag.slots.map { it?.id }, "charges" to bag.charges.toList(), "equipped" to bag.equippedSlot),
            "stash" to ids(g.stash),
            "camp" to linkedMapOf<String, Any?>("day" to c.day, "hour" to c.hour.name, "cooked" to c.cooked, "breached" to c.breached, "lights" to c.lights, "fire" to c.fire,
                "depth" to c.depth, "pile" to c.pile, "hungry" to c.hungry) + c.save(),
            "supplies" to linkedMapOf("rationed" to s.rationed, "open" to s.open, "hunger" to s.hunger, "morale" to s.morale, "charge" to s.charge),
            "factions" to g.factions.let { f -> linkedMapOf("standing" to f.standing.toList(), "asked" to f.asked.toList(), "warned" to f.warned, "guard" to f.guard,
                "seenAlarm" to f.seenAlarm, "seenKills" to f.seenKills, "sworn" to f.sworn.entries.sortedBy { it.key }.map { listOf(it.key, it.value.name) }) },
            "cams" to g.cams.save(),
            "record" to linkedMapOf("kills" to r.kills, "perfect" to r.perfect, "recruited" to r.recruited, "locks" to r.locks, "objectives" to r.objectives,
                "searched" to r.searched, "days" to r.days, "curios" to r.curios.toList(), "feats" to r.feats.map { it.name }),
            "hood" to linkedMapOf<String, Any?>("seed" to n.seed.toString(), "shelter" to n.shelter, "opened" to n.opened.sorted(), "unlocked" to n.unlocked.sorted()) + n.save(),
            "bands" to linkedMapOf(
                "ids" to b.save(), "all" to all.map { band(it) },
                "home" to b.home.entries.map { listOf(it.key, it.value?.id) }, "roaming" to b.roaming.map { it.id }, "captives" to b.captives.map { it.id }, "residents" to b.residents.map { it.id },
                "reputation" to b.reputation, "leak" to b.leak, "wealth" to b.wealth, "alarm" to b.alarm, "watched" to b.watched, "cased" to b.cased, "spirit" to b.spirit,
                "deeds" to b.dealings.deeds.map { listOf(it.first.name, it.second) },
                "signs" to b.dealings.signs.entries.mapNotNull { (k, v) -> key(g, all, k)?.let { it to v } }.sortedBy { it.first }.toMap(),
                "caller" to b.dealings.caller?.let { request(it) + ("band" to it.band.id) }))
    }

    /** How whoever gave a warning sign is written: one of the party by place, a household by id. Anybody gone is dropped. */
    private fun key(g: Game, all: List<Band>, k: Any): String? = when (k) {
        is Player -> g.party.indexOf(k).takeIf { it >= 0 }?.let { "p$it" }
        is Band -> k.takeIf { it in all }?.let { "b${it.id}" }
        else -> null
    }

    private fun outlook(o: Outlook) = linkedMapOf("rain" to o.rain.name, "dead" to o.dead.name, "raiders" to o.raiders, "fog" to o.fog, "cold" to o.cold, "herd" to o.herd,
        "special" to o.special, "snow" to o.snow.name, "cover" to o.cover.name, "season" to o.season.name)

    private fun player(p: Player) = linkedMapOf("name" to p.name, "growth" to p.growth.id, "grown" to p.save(),
        // in the map's own order, so that it reads back into the same order
        "wounds" to p.wounds.entries.map { listOf(it.key.name, it.value) }, "weak" to p.weak, "flush" to p.flush, "align" to p.align, "approval" to p.approval,
        "bitten" to p.bitten?.let { listOf(it.first.name, it.second) }, "lost" to p.lost.map { it.name }, "health" to p.health)

    private fun band(b: Band): Map<String, Any?> { val t = b.ties
        return linkedMapOf("id" to b.id, "surname" to b.surname,
            "members" to b.members.map { linkedMapOf("model" to it.modelId, "adult" to it.adult, "arms" to it.arms.name, "look" to it.lookSeed, "disposition" to it.disposition, "broken" to it.broken) },
            "loot" to ids(b.loot), "mood" to b.mood.name, "cowed" to b.cowed, "knows" to b.knows, "met" to b.met, "returns" to b.returns, "house" to b.houseId, "room" to b.roomId,
            "ties" to linkedMapOf("slights" to t.slights, "owed" to t.owed, "refused" to t.refused, "shut" to t.shut, "told" to t.told, "cowed" to t.cowed, "helped" to t.helped,
                "casing" to t.casing, "rested" to t.rested, "request" to t.request?.let { request(it) })) }

    private fun request(r: Request): Map<String, Any?> = linkedMapOf("want" to r.want.name, "house" to r.house?.id, "day" to r.day, "accepted" to r.accepted)

    private fun put(v: Any?, b: StringBuilder) {
        when (v) {
            null -> b.append("null")
            is Boolean, is Int, is Long -> b.append(v)
            is Float -> b.append(if (v.isFinite()) v else 0f)
            is Number -> b.append(v.toDouble().takeIf { it.isFinite() } ?: 0.0)
            is String -> text(v, b)
            is Map<*, *> -> { b.append('{'); var first = true
                for ((k, x) in v) { if (!first) b.append(','); first = false; text(k.toString(), b); b.append(':'); put(x, b) }
                b.append('}') }
            is Iterable<*> -> { b.append('['); var first = true
                for (x in v) { if (!first) b.append(','); first = false; put(x, b) }
                b.append(']') }
            else -> text(v.toString(), b)
        }
    }
    private fun text(s: String, b: StringBuilder) {
        b.append('"')
        for (ch in s) when {
            ch == '"' || ch == '\\' -> b.append('\\').append(ch)
            ch == '\n' -> b.append("\\n"); ch == '\t' -> b.append("\\t"); ch == '\r' -> b.append("\\r")
            ch < ' ' -> b.append("\\u").append(ch.code.toString(16).padStart(4, '0'))
            else -> b.append(ch)
        }
        b.append('"')
    }

    // ---- back

    /** What a save says of itself without loading it, for the title screen: "Day 12, afternoon. Leon and 2 others." Null when [text] is no save. */
    fun summary(text: String): String? {
        val m = parse(text) ?: return null
        val camp = m.obj("camp"); val party = m.list("party"); val lead = (party.getOrNull(m.obj("game").int("lead")) ?: party.firstOrNull()) as? Map<*, *> ?: return null
        val name = Growth.all.firstOrNull { it.id == lead.str("growth") && it.name.equals(lead.str("name"), ignoreCase = true) }?.name ?: lead.str("name") ?: return null
        return "Day ${camp.int("day", 1)}, ${camp.pick("hour", Hour.MORNING).label.lowercase()}. $name" + when (party.size) { 1 -> " alone."; 2 -> " and 1 other."; else -> " and ${party.size - 1} others." }
    }

    /** Whether [text] would load into a game on the map [like] stands on, tried on a game of its own. */
    fun usable(text: String, like: Game): Boolean = read(text, Game().also { it.neighborhood = Neighborhood(like.neighborhood.houses, like.neighborhood.nav, like.neighborhood.seed) })

    private fun parse(text: String): Map<*, *>? = try { (Json.parse(text) as? Map<*, *>)?.takeIf { it.int("v") in 1..VERSION } } catch (e: Exception) { null } catch (e: StackOverflowError) { null }

    /**
     * Loads [text] into [g], which should be a game just made, with its map ([Game.neighborhood]) already in place.
     * False when [text] is not a usable save: [g] may then be partly changed and is to be thrown away (try a save
     * with [usable] first when [g] cannot be).
     */
    fun read(text: String, g: Game): Boolean {
        val m = parse(text) ?: return false
        return try { apply(m, g) } catch (e: Exception) { false }
    }

    private fun apply(m: Map<*, *>, g: Game): Boolean {
        // the party first: without anybody in it there is no run
        if (m["party"] != null) {
            val party = m.list("party").mapNotNull { (it as? Map<*, *>)?.let { p -> player(p) } }
            if (party.isEmpty()) return false
            g.party.clear(); g.party.addAll(party)
        }
        (m["strangers"] as? List<*>)?.let { l -> g.strangers.clear(); g.strangers.addAll(l.mapNotNull { id -> Growth.all.firstOrNull { it.id == id } }.distinct()) }
        // nobody is both in the party and still to be met
        g.strangers.removeAll { w -> g.party.any { it.growth === w && Company.named(it) } }

        // the houses: rolled again from the seed, then what has been done to them
        val n = g.neighborhood; val hood = m.obj("hood")
        n.reroll(hood.long("seed", n.seed)); n.shelter = hood.flt("shelter"); n.load(hood)
        n.opened += hood.list("opened").filterIsInstance<String>(); n.unlocked += hood.list("unlocked").filterIsInstance<String>()

        // the living: every household once, by id, then the lists that hold them
        val b = n.bands; val bm = m.obj("bands")
        val all = LinkedHashMap<Int, Band>()
        for (x in bm.list("all")) (x as? Map<*, *>)?.let { band(it, n) }?.let { all[it.id] = it }
        for (e in bm.list("home")) { val pair = e as? List<*> ?: continue; val house = pair.getOrNull(0).num()?.toInt() ?: continue; b.home[house] = pair.getOrNull(1).num()?.let { all[it.toInt()] } }
        fun held(k: String) = bm.list(k).mapNotNull { id -> id.num()?.let { all[it.toInt()] } }
        b.roaming += held("roaming"); b.captives += held("captives"); b.residents += held("residents")
        // the next id is never one already taken, whatever the save says
        b.load(bm.list("ids").mapNotNull { it.num()?.toInt() }.ifEmpty { listOf(1) }.let { ids -> listOf(maxOf(ids[0], (all.keys.maxOrNull() ?: 0) + 1)) + ids.drop(1) })
        b.reputation = bm.int("reputation", b.reputation); b.leak = bm.flt("leak", b.leak).coerceIn(0f, 100f); b.wealth = bm.int("wealth", b.wealth); b.alarm = bm.int("alarm", b.alarm)
        b.watched = bm.bool("watched"); b.cased = bm.int("cased"); b.spirit = bm.int("spirit", b.spirit)
        val d = b.dealings
        for (x in bm.list("deeds")) { val pair = x as? List<*> ?: continue; d.deeds.add((named<Deed>(pair.getOrNull(0)) ?: continue) to (pair.getOrNull(1).num()?.toInt() ?: 0)) }
        for ((k, v) in bm.obj("signs")) { val at = (k as? String)?.drop(1)?.toIntOrNull() ?: continue
            val who: Any = (if (k.startsWith("p")) g.party.getOrNull(at) else all[at]) ?: continue
            d.signs[who] = v.num()?.toInt() ?: continue }
        d.caller = (bm["caller"] as? Map<*, *>)?.let { c -> all[c.int("band", -1)]?.let { request(c, it, n) } }

        // what is carried and what is kept
        (m["bag"] as? Map<*, *>)?.let { bag -> val inv = g.inventory; val slots = bag.list("slots"); val charges = bag.list("charges")
            for (i in inv.slots.indices) { inv.remove(i); inv.slots[i] = item(slots.getOrNull(i) as? String)
                inv.charges[i] = if (inv.slots[i] == null) 0 else charges.getOrNull(i).num()?.toInt() ?: Items.shots(inv.slots[i]!!) }
            inv.unequip(); inv.toggleEquip(bag.int("equipped", -1)) }
        m["stash"]?.let { g.stash.clear(); g.stash.addAll(things(it)) }

        // the base
        val c = g.camp; val cm = m.obj("camp")
        c.day = cm.int("day", c.day).coerceAtLeast(1); c.hour = cm.pick("hour", c.hour); c.cooked = cm.bool("cooked", c.cooked); c.breached = cm.bool("breached", c.breached)
        c.lights = cm.bool("lights", c.lights); c.fire = cm.bool("fire", c.fire); c.depth = cm.int("depth", c.depth); c.pile = cm.int("pile", c.pile).coerceIn(0, Camp.PILE)
        c.hungry = cm.bool("hungry", c.hungry); c.load(cm)
        val s = g.supplies; val sm = m.obj("supplies")
        s.rationed = sm.bool("rationed", s.rationed); s.open = sm.int("open", s.open).coerceAtLeast(0); s.hunger = sm.int("hunger", s.hunger).coerceAtLeast(0)
        s.morale = sm.int("morale", s.morale); s.charge = sm.int("charge", s.charge)
        val f = g.factions; val fm = m.obj("factions")
        fm.list("standing").forEachIndexed { i, v -> if (i < f.standing.size) v.num()?.let { f.standing[i] = it.toInt() } }
        fm.list("asked").forEachIndexed { i, v -> if (i < f.asked.size) v.num()?.let { f.asked[i] = it.toInt() } }
        f.warned = fm.bool("warned", f.warned); f.guard = fm.int("guard", f.guard); f.seenAlarm = fm.int("seenAlarm", f.seenAlarm); f.seenKills = fm.int("seenKills", f.seenKills)
        for (e in fm.list("sworn")) { val l = e as? List<*> ?: continue; val id = l.getOrNull(0).num()?.toInt() ?: continue; named<Faction>(l.getOrNull(1))?.let { f.sworn[id] = it } }
        val r = g.record; val rm = m.obj("record")
        r.kills = rm.int("kills", r.kills); r.perfect = rm.int("perfect", r.perfect); r.recruited = rm.int("recruited", r.recruited); r.locks = rm.int("locks", r.locks)
        r.objectives = rm.int("objectives", r.objectives); r.searched = rm.int("searched", r.searched); r.days = rm.int("days", r.days)
        r.curios += rm.list("curios").filterIsInstance<String>(); r.feats += rm.list("feats").mapNotNull { named<Feat>(it) }

        // the street, and what is waiting to be told
        g.permadeath = m.bool("permadeath", g.permadeath); g.extremes = m.bool("extremes", g.extremes)
        (m["notices"] as? List<*>)?.let { g.notices.clear(); g.notices.addAll(it.filterIsInstance<String>()) }
        (m["log"] as? List<*>)?.let { g.log.clear(); g.log.addAll(it.filterIsInstance<String>()) }
        (m["outlook"] as? Map<*, *>)?.let { o -> val was = g.outlook
            g.outlook = Outlook(o.pick("rain", was.rain), o.pick("dead", was.dead), o.bool("raiders"), o.bool("fog"), o.bool("cold"), o.bool("herd"), o.bool("special"),
                o.pick("snow", was.snow), o.pick("cover", was.cover), o.pick("season", was.season)) }
        g.trails.clear()
        for (x in m.list("trails")) { val t = x as? Map<*, *> ?: continue
            g.trails.add(Trail(named<Marks>(t["kind"]) ?: continue, named<Spot>(t["spot"]) ?: continue, t.bool("up", true), t.bool("noted", true)).also { it.sections = t.int("sections"); it.snowed = t.bool("snowed") }) }
        g.load(m.obj("game")); g.cams.load(m.obj("cams"))
        return true
    }

    private fun player(m: Map<*, *>): Player? {
        val growth = Growth.all.firstOrNull { it.id == m.str("growth") } ?: return null
        val p = Player(m.str("name") ?: growth.name.uppercase(), growth)
        p.load(m.list("grown").mapNotNull { it.num()?.toInt() })
        for (w in m.list("wounds")) { val pair = w as? List<*> ?: continue; p.wounds[named<Wound>(pair.getOrNull(0)) ?: continue] = pair.getOrNull(1).num()?.toInt() ?: Wound.DAYS }
        p.weak = m.int("weak"); p.flush = m.int("flush"); p.align = m.int("align", p.align).coerceIn(-100, 100); p.approval = m.int("approval", p.approval).coerceIn(0, 100)
        p.lost += m.list("lost").mapNotNull { named<Limb>(it) }
        p.bitten = m.list("bitten").let { l -> named<Limb>(l.getOrNull(0))?.let { it to (l.getOrNull(1).num()?.toInt() ?: Morals.BITE_DAYS) } }
        // last, once everything that bears on the most it can be is in place
        p.health = m.int("health", p.maxHealth)
        return p
    }

    private fun band(m: Map<*, *>, n: Neighborhood): Band? {
        val id = m["id"].num()?.toInt() ?: return null
        val members = m.list("members").mapNotNull { x -> (x as? Map<*, *>)?.let { s ->
            Survivor(s.str("model") ?: return@let null, s.bool("adult", true), s.pick("arms", Arms.FISTS), s.int("look")).also { it.disposition = s.int("disposition"); it.broken = s.int("broken") } } }
        val b = Band(id, members, things(m["loot"]).toMutableList(), m.str("surname"))
        b.mood = m.pick("mood", b.mood); b.cowed = m.bool("cowed"); b.knows = m.int("knows"); b.met = m.int("met"); b.returns = m.int("returns")
        b.houseId = m["house"].num()?.toInt(); b.roomId = m["room"].num()?.toInt()
        val t = b.ties; val tm = m.obj("ties")
        t.slights = tm.int("slights"); t.owed = tm.int("owed"); t.refused = tm.int("refused"); t.shut = tm.int("shut"); t.told = tm.int("told")
        t.cowed = tm.int("cowed", -1); t.helped = tm.int("helped", -1); t.casing = tm.int("casing"); t.rested = tm.int("rested")
        t.request = (tm["request"] as? Map<*, *>)?.let { request(it, b, n) }
        return b
    }

    private fun request(m: Map<*, *>, b: Band, n: Neighborhood): Request? {
        val want = named<Want>(m["want"]) ?: return null
        return Request(want, b, m["house"].num()?.toInt()?.let { id -> n.houses.firstOrNull { it.id == id } }, m.int("day")).also { it.accepted = m.bool("accepted") }
    }
}
