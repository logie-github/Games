package com.logie.brink

/**
 * What a thing in a base room does for real: each use is a shortcut to what the camp sheet does (Camp > Work, Build,
 * Sleep, Cameras), and the stash screen. Things with no use here keep their placeholder actions.
 */
enum class BaseUse(val label: String) {
    COOK("Cook a meal"), SLEEP("Sleep"), NAP("Nap"), BUILD("Build"), CAMERAS("Watch the cameras"), STASH("Open the stash");

    companion object {
        /** The uses of the thing [fixture] in the base room [room], in the order they are offered; empty for none. */
        fun of(room: String, fixture: String): List<BaseUse> = when ("$room/$fixture") {
            "kitchen/range" -> listOf(COOK)
            "kitchen/cans", "laundry/supplies" -> listOf(STASH)
            "bedroom/bed" -> listOf(SLEEP, NAP)
            "workshop/bench" -> listOf(BUILD)
            "office/computer" -> listOf(CAMERAS)
            else -> emptyList()
        }
    }
}
