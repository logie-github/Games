package com.logie.brink.engine

/** The screen edge a doorway's button sits on. */
enum class Side { LEFT, UP, RIGHT, DOWN }

/** A doorway out of a room: the arrow on [side] of the screen leads to [to]. */
class Exit(val side: Side, val to: Room)

/** A room of the base. [exits] are its doorways, each side listed top to bottom (or left to right);
 *  [doors] is the same as plain rooms. */
class Room(val id: String, val name: String) {
    val exits = ArrayList<Exit>()
    val doors get() = exits.map { it.to }
    fun exits(side: Side) = exits.filter { it.side == side }
}

/** The base: the rooms of the house and the doorways between them (all two-way). */
class House {
    val rooms: List<Room> = listOf(
        Room("living", "Living Room"), Room("office", "Office"), Room("workshop", "Workshop"),
        Room("kitchen", "Kitchen"), Room("game", "Game Room"), Room("bedroom", "Bedroom"),
        Room("bathroom", "Bathroom"), Room("master_bath", "Master Bath"),
        Room("laundry", "Laundry"), Room("closet", "Closet"),
    )
    private val byId = rooms.associateBy { it.id }
    fun room(id: String) = byId.getValue(id)
    val start get() = room("living")

    init {
        // Each doorway once: the side it is on in the first room and in the second. Order within a side is
        // top to bottom (left to right for UP and DOWN).
        val L = Side.LEFT; val U = Side.UP; val R = Side.RIGHT; val D = Side.DOWN
        fun door(a: String, sa: Side, b: String, sb: Side) { room(a).exits.add(Exit(sa, room(b))); room(b).exits.add(Exit(sb, room(a))) }
        door("living", U, "kitchen", D)
        door("living", L, "workshop", R); door("living", L, "bathroom", R); door("living", L, "office", R)
        door("living", R, "bedroom", L); door("living", R, "laundry", L)
        door("living", D, "game", R)
        door("workshop", D, "bathroom", U); door("workshop", D, "office", U); door("bathroom", D, "office", U)
        door("bedroom", D, "laundry", U); door("bedroom", R, "master_bath", L); door("bedroom", R, "closet", L)
    }
}

/** Where the player is in the base, with the trail of rooms walked through for Back. */
class Walkthrough(val house: House) {
    var room: Room = house.start
        private set
    private val trail = ArrayDeque<Room>()

    val canGoBack get() = trail.isNotEmpty()

    /** Walk through a doorway of the current room. */
    fun enter(next: Room): Boolean {
        if (next !in room.doors) return false
        trail.addLast(room); room = next
        return true
    }

    /** Return to the room the player came from. */
    fun back(): Boolean {
        room = trail.removeLastOrNull() ?: return false
        return true
    }
}
