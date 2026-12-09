package com.logie.brink.engine

/** The screen edge a doorway's button sits on. */
enum class Side { LEFT, UP, RIGHT, DOWN }

/** A doorway out of a room: the arrow on [side] of the screen leads to [to]. */
class Exit(val side: Side, val to: Room)

/** Something in a room the player can use: a dot on the room's shot at ([x], [y]) (fractions of the picture's
 *  width and height) that opens a panel titled [name] with a [note] and [actions]. The actions are placeholders
 *  for now: each is a button label and the line shown when it is pressed. */
class Fixture(val id: String, val name: String, val x: Float, val y: Float, val note: String, val actions: List<Pair<String, String>>,
              /** Where on the room's floor (its walk area's coordinates) somebody stands to use it, when the room can be walked. */
              val stand: Vec2? = null)

/** A room of the base. [exits] are its doorways, each side listed top to bottom (or left to right);
 *  [doors] is the same as plain rooms. */
class Room(val id: String, val name: String) {
    val exits = ArrayList<Exit>()
    val fixtures = ArrayList<Fixture>()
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
        door("living", L, "workshop", R); door("living", L, "bathroom", R); door("living", L, "office", D)
        door("living", R, "bedroom", D); door("living", R, "laundry", D)
        door("living", D, "game", R)
        door("workshop", D, "bathroom", U); door("office", L, "bathroom", U); door("workshop", D, "office", D)
        room("office").exits.sortBy { it.to.id != "workshop" }   // workshop before the living room on the office's down edge
        door("bedroom", D, "laundry", L); door("bedroom", U, "master_bath", D); door("bedroom", U, "closet", D)

        // Usable things, placed on the room shots (pixels of the 1448 x 1086 plates).
        fun use(room: String, id: String, name: String, px: Int, py: Int, note: String, vararg actions: Pair<String, String>) {
            room(room).fixtures.add(Fixture(id, name, px / 1448f, py / 1086f, note, actions.toList()))
        }
        val wash = "Wash hands" to "Hands washed."
        val rest = "Rest" to "Rested a while."
        use("kitchen", "sink", "Sink", 1020, 449, "", wash)
        use("kitchen", "range", "Range", 412, 467, "", "Cook" to "Nothing to cook.")
        use("kitchen", "cans", "Food Storage", 304, 879, "", "Store food" to "No food to store.", "Take food" to "The storage is empty.")
        use("bathroom", "sink", "Sink", 380, 749, "", wash)
        use("bathroom", "toilet", "Toilet", 803, 771, "", "Use" to "Done.")
        use("bathroom", "shower", "Shower", 955, 543, "", "Take a shower" to "Showered.")
        use("laundry", "supplies", "Supply Shelf", 462, 217, "", "Search" to "Nothing useful.")
        use("laundry", "clothes", "Clothes", 1157, 521, "", "Change clothes" to "Changed.")
        use("bedroom", "bed", "Bed", 745, 651, "", "Sleep" to "Slept.", rest)
        use("master_bath", "tub", "Bathtub", 467, 651, "", "Take a bath" to "Bathed.")
        use("master_bath", "toilet", "Toilet", 1053, 738, "", "Use" to "Done.")
        use("master_bath", "counter", "Sink", 1281, 738, "", wash)
        use("living", "sofa", "Sofa", 384, 738, "", rest)
        use("office", "computer", "Computer", 321, 467, "", "Switch on" to "Nothing on it yet.")
        use("office", "bookshelf", "Bookshelf", 1330, 400, "", "Read" to "Read for a while.")
        use("office", "armchair", "Armchair", 1049, 738, "", rest)
        use("workshop", "printer", "3D Printer", 580, 412, "", "Print" to "Nothing to print.")
        use("workshop", "bench", "Workbench", 927, 564, "", "Craft" to "Nothing to craft.")
        use("workshop", "chair", "Desk Chair", 504, 630, "", rest)
        use("game", "sofa", "Sofa", 580, 586, "", rest)
    }
}

/** Where the player is in the base, with the trail of rooms walked through for Back. */
class Walkthrough(val house: House) {
    var room: Room = house.start
        private set
    private val trail = ArrayDeque<Room>()

    val canGoBack get() = trail.isNotEmpty()
    /** The room Back would return to; null when there is none. */
    val behind: Room? get() = trail.lastOrNull()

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
