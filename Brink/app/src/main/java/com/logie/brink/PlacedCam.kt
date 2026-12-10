package com.logie.brink

import com.logie.brink.engine.RoomState

/**
 * A camera put up at another house, as the monitor shows it after the base's own: its [name], the house ([place]) it
 * watches and the [state] that house is in, how much of the picture gets home ([signal], 0..1) and what it reads
 * ([lines]), and what its picture shows of the place ([facts]: lit windows, the door, the snow; see `StreetPicture`).
 */
class PlacedCam(val name: String, val place: Int, val signal: Float, val state: RoomState, val lines: List<String>, val facts: StreetFacts? = null)

/**
 * The pictures placed cameras show. For now each is one of the street views in assets/streets, picked by the house
 * and the state it is in; they are drafts and will be replaced, so everything that needs one asks here. `StreetPicture`
 * loads and draws them (the time of day and weather, lights, snow, footprints) from the name given here.
 */
object StreetViews {
    /** The asset for house [place] in [state] at [tod]: tidy streets 01 to 20, turned-over ones r01 to r12, bloodied ones b01 to b06. */
    fun asset(place: Int, state: RoomState, tod: TimeOfDay): String {
        val (prefix, count) = when (state) { RoomState.TIDY -> "" to 20; RoomState.RANSACKED -> "r" to 12; RoomState.BLOODY -> "b" to 6 }
        val suffix = when (tod) { TimeOfDay.MORNING -> "_morning"; TimeOfDay.DAY -> "_day"; TimeOfDay.EVENING -> ""; else -> "_midnight" }
        return "streets/street_%s%02d%s.webp".format(prefix, Math.floorMod(place * 7 + 3, count) + 1, suffix)
    }
}
