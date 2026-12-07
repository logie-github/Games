package com.logie.brink.engine

import kotlin.random.Random

/** How a room looks: untouched, turned over, or bloodstained. */
enum class RoomState { TIDY, RANSACKED, BLOODY }

/** A painted view of one kind of room, used when a house is explored. [file] is under assets/house_rooms. */
class RoomArt(val id: String, val label: String, val kind: RoomKind, val condition: RoomState = RoomState.TIDY) {
    val ransacked get() = condition == RoomState.RANSACKED
    val bloody get() = condition == RoomState.BLOODY
    val file get() = "house_rooms/$id.webp"
}

/** The art for rooms in generated houses. Each kind of room can have several looks; a house shows each look at most
 *  once per kind (until it has more rooms of the kind than looks) and keeps it until the next new game. */
object RoomArtCatalog {
    val all = listOf(
        RoomArt("kids_bunk", "Bunk beds", RoomKind.KIDS),
        RoomArt("kids_iron_bed", "Iron bed and wardrobe", RoomKind.KIDS),
        RoomArt("kids_basement", "Basement bedroom", RoomKind.KIDS),
        RoomArt("kids_attic", "Attic bedroom", RoomKind.KIDS),
        RoomArt("kids_bay_window", "Bay window bedroom", RoomKind.KIDS),
        RoomArt("kids_toddler", "Toddler room", RoomKind.KIDS),
        RoomArt("kids_music", "Music stand and dresser", RoomKind.KIDS),
        RoomArt("kids_boxes", "Desk and half-packed boxes", RoomKind.KIDS),
        RoomArt("kids_tv", "TV and game console", RoomKind.KIDS),
        RoomArt("kids_skate", "Skateboard and plaid bed", RoomKind.KIDS),
        RoomArt("kids_desk", "Single bed and study desk", RoomKind.KIDS),
        RoomArt("kids_iron_frame", "Iron frame bed and laundry basket", RoomKind.KIDS),
        RoomArt("kids_train", "Wooden train set", RoomKind.KIDS),
        RoomArt("kids_toddler_bed", "Toddler bed with rail", RoomKind.KIDS),
        RoomArt("kids_twin_beds", "Twin beds", RoomKind.KIDS),
        RoomArt("kids_baseball", "Baseball glove and desk", RoomKind.KIDS),
        RoomArt("kids_cards", "Trading cards on the floor", RoomKind.KIDS),
        RoomArt("kids_crayons", "Crayon desk and diorama", RoomKind.KIDS),
        RoomArt("kids_wrecked_unicorn", "Ransacked: unicorn poster, drawers out", RoomKind.KIDS, RoomState.RANSACKED),
        RoomArt("kids_wrecked_toybox", "Ransacked: toy bin and dinosaur poster", RoomKind.KIDS, RoomState.RANSACKED),
        RoomArt("kids_wrecked_puzzle", "Ransacked: puzzle pieces and stuffed seal", RoomKind.KIDS, RoomState.RANSACKED),
        RoomArt("kids_wrecked_dollhouse", "Ransacked: dollhouse and flowered bedding", RoomKind.KIDS, RoomState.RANSACKED),
        RoomArt("kids_wrecked_space", "Ransacked: space toys and star chart", RoomKind.KIDS, RoomState.RANSACKED),
        RoomArt("kids_wrecked_console", "Ransacked: TV, console and blue walls", RoomKind.KIDS, RoomState.RANSACKED),
        RoomArt("kids_wrecked_bunk", "Ransacked: bunk bed and spilled bins", RoomKind.KIDS, RoomState.RANSACKED),
        RoomArt("kids_wrecked_models", "Ransacked: model planes and workbench", RoomKind.KIDS, RoomState.RANSACKED),
        RoomArt("kids_wrecked_skates", "Ransacked: roller skates and rainbow poster", RoomKind.KIDS, RoomState.RANSACKED),
        RoomArt("kids_wrecked_shells", "Ransacked: shells, rocks and stripped daybed", RoomKind.KIDS, RoomState.RANSACKED),
        RoomArt("kids_wrecked_twin_beds", "Ransacked: twin beds and toppled bookcase", RoomKind.KIDS, RoomState.RANSACKED),
        RoomArt("kids_bloody_footprints", "Bloody: footprints from the hall", RoomKind.KIDS, RoomState.BLOODY),
        RoomArt("kids_bloody_window", "Bloody: smears at the open window", RoomKind.KIDS, RoomState.BLOODY),
        RoomArt("kids_bloody_ballet", "Bloody: spatter by the door, ballet shoes", RoomKind.KIDS, RoomState.BLOODY),
        RoomArt("kids_bloody_aquarium", "Bloody: handprint, aquarium and space rug", RoomKind.KIDS, RoomState.BLOODY),
        RoomArt("kids_bloody_library", "Bloody: dragged trail, twin beds", RoomKind.KIDS, RoomState.BLOODY),
        RoomArt("kids_bloody_firstaid", "Bloody: first aid kit and trail to the closet", RoomKind.KIDS, RoomState.BLOODY),
        RoomArt("kids_bloody_loft", "Bloody: loft bed and smeared dresser", RoomKind.KIDS, RoomState.BLOODY),
        RoomArt("kids_bloody_drawings", "Bloody: drawings wall and desk", RoomKind.KIDS, RoomState.BLOODY),
        RoomArt("kids_bloody_sewing", "Bloody: sewing table and toppled chair", RoomKind.KIDS, RoomState.BLOODY),
        RoomArt("kids_bloody_toychest", "Bloody: toy chest under the window", RoomKind.KIDS, RoomState.BLOODY),
        RoomArt("kids_bloody_boardgame", "Bloody: board game between twin beds", RoomKind.KIDS, RoomState.BLOODY),
        RoomArt("kids_bloody_chair", "Bloody: overturned desk chair", RoomKind.KIDS, RoomState.BLOODY),
        RoomArt("kids_wrecked_violin", "Ransacked: violin case and music stand", RoomKind.KIDS, RoomState.RANSACKED),
    )

    fun of(kind: RoomKind, condition: RoomState = RoomState.TIDY) = all.filter { it.kind == kind && it.condition == condition }
    private fun conditionOf(id: Int, ransacked: Set<Int>, bloody: Set<Int>) =
        if (id in bloody) RoomState.BLOODY else if (id in ransacked) RoomState.RANSACKED else RoomState.TIDY

    fun byId(id: String) = all.firstOrNull { it.id == id }

    /** Room id to art for every room of [plan] that has art ([ransacked] rooms get the turned-over looks, [bloody] rooms the bloodstained ones), decided by [seed] alone so a house looks the same each visit. */
    fun assign(plan: Plan, seed: Long, ransacked: Set<Int> = emptySet(), bloody: Set<Int> = emptySet()): Map<Int, RoomArt> {
        val out = HashMap<Int, RoomArt>()
        val rnd = Random(seed * 31 + 17)
        for (kind in plan.rooms.map { it.kind }.distinct()) {
            for (cond in RoomState.values()) {
                val looks = of(kind, cond); if (looks.isEmpty()) continue
                var bag = looks.shuffled(rnd)
                for (r in plan.rooms.filter { it.kind == kind && conditionOf(it.id, ransacked, bloody) == cond }) {
                    if (bag.isEmpty()) bag = looks.shuffled(rnd)
                    out[r.id] = bag.first(); bag = bag.drop(1)
                }
            }
        }
        return out
    }
}

/** One room of a house being explored: its look and the things in it that can be searched. */
class VisitRoom(val roomId: Int, val name: String, val art: RoomArt, val fixtures: List<Fixture>)

/** A walk through the rooms of [house] that have art. What state each room is in (most untouched, some turned over,
 *  a few bloodstained) and which look it wears come from the neighbourhood's seed, so they hold until a new game. */
class HouseVisit(val house: MapHouse, val rooms: List<VisitRoom>) {
    var index = 0
        private set
    val room get() = rooms[index]
    fun step(by: Int) { index = (index + by + rooms.size) % rooms.size }

    companion object {
        /** The things to search in each look: assets/house_rooms/dots.json, room art id -> dots. */
        fun parseDots(json: String): Map<String, List<Fixture>> =
            (Json.parse(json) as Map<*, *>).entries.associate { (id, list) ->
                id as String to (list as List<*>).map {
                    val d = it as Map<*, *>
                    Fixture(d["id"] as String, d["name"] as String, (d["x"] as Double).toFloat(), (d["y"] as Double).toFloat(), "",
                        listOf("Search" to "Nothing useful."))
                }
            }

        fun states(plan: Plan, seed: Long): Pair<Set<Int>, Set<Int>> {
            val rnd = Random(seed * 131 + 7); val ransacked = HashSet<Int>(); val bloody = HashSet<Int>()
            for (r in plan.rooms) { val v = rnd.nextFloat(); if (v < BLOODY) bloody += r.id else if (v < BLOODY + RANSACKED) ransacked += r.id }
            return ransacked to bloody
        }

        /** Null when the house has no plan or none of its rooms has art yet. */
        fun of(n: Neighborhood, house: MapHouse, dots: Map<String, List<Fixture>>): HouseVisit? {
            val plan = n.plan(house) ?: return null
            val seed = n.seed * 1_000_003L + house.id
            val (ransacked, bloody) = states(plan, seed)
            val art = RoomArtCatalog.assign(plan, seed, ransacked, bloody)
            val rooms = plan.rooms.filter { it.id in art }
            val out = rooms.mapIndexed { i, r ->
                val a = art.getValue(r.id)
                VisitRoom(r.id, if (rooms.size > 1) "Kid's Bedroom ${i + 1}" else "Kid's Bedroom", a, dots[a.id].orEmpty())
            }
            return if (out.isEmpty()) null else HouseVisit(house, out)
        }

        const val BLOODY = 0.15f
        const val RANSACKED = 0.3f
    }
}
