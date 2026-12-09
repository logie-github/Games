package com.logie.brink

import android.content.res.AssetManager
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import com.logie.brink.engine.RoomState

/**
 * A camera put up at another house, as the monitor shows it after the base's own: its [name], the house ([place]) it
 * watches and the [state] that house is in, how much of the picture gets home ([signal], 0..1) and what it reads
 * ([lines]).
 */
class PlacedCam(val name: String, val place: Int, val signal: Float, val state: RoomState, val lines: List<String>)

/**
 * The pictures placed cameras show. For now each is one of the street views in assets/streets, picked by the house
 * and the state it is in; they are drafts and will be replaced, so everything that needs one asks here.
 */
object StreetViews {
    private var key = ""
    private var held: Bitmap? = null

    /** The asset for house [place] in [state] at [tod]: tidy streets 01 to 20, turned-over ones r01 to r12, bloodied ones b01 to b06. */
    fun asset(place: Int, state: RoomState, tod: TimeOfDay): String {
        val (prefix, count) = when (state) { RoomState.TIDY -> "" to 20; RoomState.RANSACKED -> "r" to 12; RoomState.BLOODY -> "b" to 6 }
        val suffix = when (tod) { TimeOfDay.MORNING -> "_morning"; TimeOfDay.DAY -> "_day"; TimeOfDay.EVENING -> ""; else -> "_midnight" }
        return "streets/street_%s%02d%s.webp".format(prefix, Math.floorMod(place * 7 + 3, count) + 1, suffix)
    }

    /** The picture for [cam] at [tod]; the last one asked for is kept. Null when the asset is missing. */
    fun load(assets: AssetManager, cam: PlacedCam, tod: TimeOfDay): Bitmap? = load(assets, cam.place, cam.state, tod)

    /** The picture [asset] names for [place] in [state] at [tod] (a placed camera's, or the road's at a meeting); the
     *  last one asked for is kept. Null when the asset is missing. */
    fun load(assets: AssetManager, place: Int, state: RoomState, tod: TimeOfDay): Bitmap? {
        val name = asset(place, state, tod)
        if (name == key) return held
        val opts = BitmapFactory.Options().apply { inPreferredConfig = Bitmap.Config.RGB_565; inScaled = false }
        held = try { assets.open(name).use { BitmapFactory.decodeStream(it, null, opts) } } catch (e: java.io.IOException) { null }
        key = name
        return held
    }
}
