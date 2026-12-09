package com.logie.brink.engine

import kotlin.random.Random

/**
 * What is found in the things searched in other houses. What is in a thing follows from where it is ([Place]: the
 * kind of furniture by its name, then the kind of room it stands in): food, water and knives in kitchens, dressings
 * and pills in bathrooms, clothes, batteries and now and then a hidden handgun, a cash box or a box of rounds in
 * bedrooms, tools, materials, fuel and the heavier blades in garages, sheds and tool chests, batteries, a radio,
 * binoculars and books in living rooms, fuel, a road map and a tyre iron in cars. Some houses keep a locked gun
 * cabinet ([GUN_CABINET]). Most things searched hold something worth carrying; now and then ([RARE]) it is one of the
 * finds worth the trip ([rare]: a gun, a full box of shells, a first aid kit, a generator part). A turned-over room
 * has been gone through already and holds less, though the looters missed things more often than not; a bloodstained
 * one holds a little less, but what its dead were carrying is still there. What a given dot holds follows from the
 * neighbourhood's seed, so it is the same each visit until it is taken.
 */
object Loot {
    private val bullets = ItemCatalog.get("hand_gun_bullets")!!
    private val shells = ItemCatalog.get("shotgun_shells")!!
    private val spray = ItemCatalog.get("first_aid_spray")!!
    private val pick = ItemCatalog.get("lockpick")!!
    private val lantern = ItemCatalog.get("lantern")!!
    private val drill = ItemCatalog.get("power_drill")!!
    private val multitool = ItemCatalog.get("folding_multitool")!!

    /** Where a searched thing is, for what it holds. */
    enum class Place { LARDER, KITCHEN, BATHROOM, NIGHTSTAND, CLOTHES, KIDS, LIVING, GARAGE, TOOLS, CAR, YARD, GUNS, GENERAL }

    /** Where food was kept: fridges, freezers, pantries, ovens, bags of shopping. */
    private val larder = listOf(Supplies.tin to 6, Supplies.dried to 5, Gear.water to 4, Supplies.batteries to 1)
    /** The rest of a kitchen: drawers and cupboards. */
    private val kitchen = listOf(Supplies.tin to 6, Supplies.dried to 4, Gear.water to 4, Items.knife to 2, Gear.matches to 2, Items.painkillers to 1,
        Supplies.batteries to 1, Gear.ductTape to 1)
    private val bathroom = listOf(Items.painkillers to 5, Gear.bandages to 5, Items.antiseptic to 4, Gear.razor to 2, Items.herb to 2, Items.firstAid to 1)
    private val nightstand = listOf(Items.painkillers to 3, Supplies.batteries to 3, Items.flashlight to 2, Gear.books to 2, bullets to 2, Gear.handgun to 1,
        Gear.cashBox to 1, pick to 1, Gear.bandages to 1)
    private val clothes = listOf(Gear.clothes to 5, Supplies.batteries to 2, Supplies.dried to 2, Gear.bandages to 1, Gear.cashBox to 1, shells to 1,
        bullets to 1, Items.herb to 2, Gear.bat to 1)
    private val kids = listOf(Gear.books to 2, Supplies.batteries to 3, Supplies.dried to 2, Gear.clothes to 3, Gear.bandages to 2, Items.flashlight to 1,
        Items.painkillers to 1, Gear.bat to 1, Gear.radio to 1)
    private val living = listOf(Supplies.batteries to 4, Gear.radio to 2, Gear.binoculars to 1, Gear.books to 4, Items.flashlight to 1, Gear.matches to 2,
        Supplies.tin to 1, Items.painkillers to 1, pick to 1, Gear.clothes to 1, Gear.roadMap to 1)
    private val garage = listOf(Gear.spareParts to 4, Gear.boards to 4, Gear.fuel to 2, Gear.ductTape to 3, Gear.rope to 2, Supplies.batteries to 2,
        Gear.crowbar to 1, Gear.axe to 1, Gear.machete to 1, Gear.toolKit to 1, Supplies.tin to 1, Gear.generatorPart to 1, lantern to 1)
    private val tools = listOf(Gear.toolKit to 2, Gear.spareParts to 4, Gear.ductTape to 3, Gear.boards to 2, Gear.crowbar to 2, drill to 1, multitool to 2,
        pick to 1, Supplies.batteries to 2, Gear.generatorPart to 1)
    private val car = listOf(Gear.fuel to 4, Gear.roadMap to 3, Gear.tyreIron to 3, Items.flashlight to 1, Supplies.batteries to 1, Gear.water to 2,
        Supplies.dried to 1, bullets to 1, Items.firstAid to 1, Gear.handgun to 1)
    private val yard = listOf(Gear.rope to 3, Gear.fuel to 2, Gear.axe to 1, Gear.boards to 2, Gear.water to 2, Supplies.tin to 1, Gear.ductTape to 1,
        Gear.matches to 2, lantern to 1, Supplies.batteries to 1, Gear.spareParts to 1, Gear.machete to 1)
    private val general = listOf(Items.herb to 2, Supplies.tin to 2, Supplies.dried to 1, Supplies.batteries to 2, Items.painkillers to 2, Gear.bandages to 1,
        Gear.matches to 1, Gear.ductTape to 1, Gear.books to 1, pick to 1, bullets to 1)
    /** The finds worth the trip: [RARE] of everything found is one of these, wherever it is. */
    val rare = listOf(Gear.handgun to 3, Gear.shotgun to 1, Gear.rifle to 1, shells to 3, bullets to 3, Gear.rifleRounds to 2, Items.firstAid to 3,
        spray to 2, Gear.generatorPart to 2, Gear.toolKit to 2, Gear.binoculars to 1)

    /** The [rare] finds that can turn up at [p]: dressings anywhere, guns and rounds where people hid them, tools and
     *  generator parts where tools were kept, field glasses where somebody sat and watched. */
    fun rareAt(p: Place): List<Pair<ItemType, Int>> = rare.filter { (item, _) -> when {
        Items.gun(item) != null || item.kind == ItemKind.AMMO -> p in setOf(Place.NIGHTSTAND, Place.CLOTHES, Place.CAR, Place.GARAGE, Place.TOOLS, Place.LIVING, Place.GENERAL)
        item === Gear.generatorPart || item === Gear.toolKit -> p in setOf(Place.GARAGE, Place.TOOLS, Place.YARD, Place.CAR, Place.GENERAL)
        item === Gear.binoculars -> p in setOf(Place.LIVING, Place.CAR, Place.CLOTHES, Place.NIGHTSTAND, Place.YARD, Place.KIDS, Place.GENERAL)
        else -> true } }

    /** Where a thing named [name] is, in a room of [kind] (null when not known): its name first, then the room. */
    fun place(name: String, kind: RoomKind? = null): Place {
        val n = name.lowercase()
        return when {
            n == GUN_CABINET.lowercase() -> Place.GUNS
            TOOLS.any { it in n } -> Place.TOOLS
            "glove box" in n || n.split(' ').any { it in CAR } -> Place.CAR
            "medicine" in n || "vanity" in n || "linen" in n -> Place.BATHROOM
            FOOD.any { it in n } -> Place.LARDER
            "nightstand" in n -> Place.NIGHTSTAND
            CLOTHES.any { it in n } -> Place.CLOTHES
            LEISURE.any { it in n } -> Place.LIVING
            else -> when (kind) {
                RoomKind.KITCHEN -> Place.KITCHEN
                RoomKind.BATH, RoomKind.ENSUITE -> Place.BATHROOM
                RoomKind.MASTER, RoomKind.ADULT, RoomKind.GUEST -> if ("drawer" in n || "desk" in n) Place.NIGHTSTAND else Place.CLOTHES
                RoomKind.KIDS -> Place.KIDS
                RoomKind.LIVING, RoomKind.FAMILY, RoomKind.STUDY -> Place.LIVING
                RoomKind.GARAGE, RoomKind.LAUNDRY -> Place.GARAGE
                RoomKind.YARD -> Place.YARD
                else -> if ("drawer" in n) Place.NIGHTSTAND else Place.GENERAL
            }
        }
    }

    /** The mix for a piece of furniture, by its name on the dot and the room it is in. */
    fun table(name: String, kind: RoomKind? = null): List<Pair<ItemType, Int>> = when (place(name, kind)) {
        Place.LARDER -> larder; Place.KITCHEN -> kitchen; Place.BATHROOM -> bathroom; Place.NIGHTSTAND -> nightstand; Place.CLOTHES -> clothes; Place.KIDS -> kids
        Place.LIVING -> living; Place.GARAGE -> garage; Place.TOOLS -> tools; Place.CAR -> car; Place.YARD -> yard; Place.GUNS -> rare; Place.GENERAL -> general
    }

    /**
     * What a thing named [name] in a room of [kind] holds. Untouched: seldom nothing ([EMPTY]), mostly one or two
     * things. Turned over ([RANSACKED_EMPTY] empty): one or two at most, but what the looters missed is more often the
     * good stuff. Bloodstained ([BLOODY_EMPTY] empty): one to three, the dead's own gear among it. A gun cabinet holds a
     * gun and rounds for it whatever state the room is in: whoever went through the house could not get into it.
     */
    fun roll(rnd: Random, name: String, state: RoomState = RoomState.TIDY, kind: RoomKind? = null): List<ItemType> {
        if (place(name, kind) == Place.GUNS) return cabinet(rnd)
        val v = rnd.nextFloat()
        val count = when (state) {
            RoomState.TIDY -> when { v < EMPTY -> 0; v < 0.7f -> 1; v < 0.93f -> 2; else -> 3 }
            RoomState.RANSACKED -> when { v < RANSACKED_EMPTY -> 0; v < 0.85f -> 1; else -> 2 }
            RoomState.BLOODY -> when { v < BLOODY_EMPTY -> 0; v < 0.75f -> 1; v < 0.95f -> 2; else -> 3 }
        }
        val odds = when (state) { RoomState.TIDY -> RARE; RoomState.RANSACKED -> MISSED; RoomState.BLOODY -> FALLEN }
        val where = place(name, kind); val t = table(name, kind); val r = rareAt(where)
        return List(count) { draw(rnd, if (rnd.nextFloat() < odds) r else t) }
    }

    /** A locked gun cabinet: a handgun, a shotgun or a rifle, one or two boxes for it, and now and then a box of handgun bullets more. */
    fun cabinet(rnd: Random): List<ItemType> {
        val gun = draw(rnd, listOf(Gear.handgun to 4, Gear.shotgun to 3, Gear.rifle to 3))
        val out = arrayListOf(gun, ammoFor(gun)!!)
        if (rnd.nextFloat() < 0.5f) out.add(ammoFor(gun)!!)
        if (gun !== Gear.handgun && rnd.nextFloat() < 0.3f) out.add(bullets)
        return out
    }
    /** The box of rounds [gun] takes; null for anything that is not a gun found in houses. */
    fun ammoFor(gun: ItemType): ItemType? = when (Items.gun(gun)?.type) { "handgun" -> bullets; "shotgun" -> shells; "rifle" -> Gear.rifleRounds; else -> null }

    private fun draw(rnd: Random, t: List<Pair<ItemType, Int>>): ItemType { var k = rnd.nextInt(t.sumOf { it.second }); return t.first { k -= it.second; k < 0 }.first }

    /** One good thing: behind a lock, for an objective, or dropped on the road. */
    fun bonus(rnd: Random): ItemType = draw(rnd, rare)

    /** Whether the house [seed] keeps a gun cabinet ([CABINETS] of houses), and which of [candidates] (room id and
     *  fixture id, in order) it is; null when it has none. */
    fun cabinetIn(seed: Long, candidates: List<Pair<Int, String>>): Pair<Int, String>? {
        if (candidates.isEmpty()) return null
        val r = Random(seed * 6_007L + 3)
        if (r.nextFloat() >= CABINETS) return null
        return candidates[r.nextInt(candidates.size)]
    }
    /** Furniture a gun cabinet can stand for: a cupboard or closet in a bedroom, the living room or the garage. */
    fun couldHoldGuns(name: String, kind: RoomKind): Boolean {
        val n = name.lowercase()
        return kind in setOf(RoomKind.MASTER, RoomKind.ADULT, RoomKind.GUEST, RoomKind.LIVING, RoomKind.FAMILY, RoomKind.STUDY, RoomKind.GARAGE) &&
            listOf("closet", "wardrobe", "cabinet", "lockbox", "case").any { it in n } && "medicine" !in n && "sink" !in n
    }

    private val FOOD = listOf("fridge", "oven", "pantry", "freezer", "cooler", "cupboard", "grocery", "lunch", "bread", "food", "grill", "island",
        "peninsula", "cutlery", "shopping bag", "paper bags")
    private val TOOLS = listOf("tool", "workbench", "parts", "tackle", "utility", "shed", "potting bench", "bench drawers", "bench shelf")
    /** Whole words only: a vanity is not a van, nor a cart a car. */
    private val CAR = setOf("car", "suv", "minivan", "truck", "van", "trunk", "trailer")
    private val CLOTHES = listOf("closet", "wardrobe", "dresser", "hamper", "laundry", "suitcase", "duffel", "tote", "backpack", "bag")
    private val LEISURE = listOf("book", "record", "radio", "stereo", "tv", "piano", "sewing", "blanket", "window seat")
    /** The name a gun cabinet goes by on its dot. */
    const val GUN_CABINET = "Gun Cabinet"
    const val EMPTY = 0.15f
    const val RANSACKED_EMPTY = 0.45f
    const val BLOODY_EMPTY = 0.3f
    /** The share of finds that come off the [rare] list: untouched, turned over (missed by the looters), bloodstained (the dead's own). */
    const val RARE = 0.05f
    const val MISSED = 0.08f
    const val FALLEN = 0.15f
    /** The share of houses with a locked gun cabinet. */
    const val CABINETS = 0.15f
}
