package com.logie.brink.engine

/** A room of the base. [doors] lists the rooms that can be entered directly from it. */
class Room(val id: String, val name: String) {
    val doors = ArrayList<Room>()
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
        // Listed once per doorway, in the order the menu should show them.
        val doorways = listOf(
            "living" to "office", "living" to "workshop", "living" to "kitchen", "living" to "game",
            "living" to "bedroom", "living" to "bathroom", "living" to "laundry",
            "office" to "workshop", "office" to "bathroom", "workshop" to "bathroom",
            "bedroom" to "master_bath", "bedroom" to "laundry", "bedroom" to "closet",
        )
        for ((a, b) in doorways) { room(a).doors.add(room(b)); room(b).doors.add(room(a)) }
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
