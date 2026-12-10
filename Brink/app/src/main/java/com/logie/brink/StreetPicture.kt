package com.logie.brink

import android.content.res.AssetManager
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.ColorMatrix
import android.graphics.ColorMatrixColorFilter
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.PorterDuff
import android.graphics.PorterDuffXfermode
import android.graphics.RadialGradient
import android.graphics.Rect
import android.graphics.RectF
import android.graphics.Shader
import com.logie.brink.engine.Age
import com.logie.brink.engine.Cover
import com.logie.brink.engine.Game
import com.logie.brink.engine.MapHouse
import com.logie.brink.engine.Outlook
import com.logie.brink.engine.Prints
import com.logie.brink.engine.Rain
import com.logie.brink.engine.RoomState
import com.logie.brink.engine.Snow
import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.floor
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min

/** Which of a street plate's pictures is shown: the file's suffix (assets/streets/README.txt). */
enum class StreetLight(val suffix: String) { MORNING("_morning"), DAY("_day"), OVERCAST("_overcast"), EVENING(""), MIDNIGHT("_midnight") }

/**
 * What a street picture shows of the real place it stands for, read from the game by whoever puts it up: a lit
 * window for each house front in it ([lit]: the house it stands for first, then its neighbours nearest first), the
 * front door [open] (people come and go there), the paths shovelled because somebody [lived] there, what the snow at
 * its door shows ([prints]), prints along the sidewalk and how old ([sidewalk], none when null), and the party's own
 * prints up to where each of them stands ([own]: metres to the side and ahead).
 */
class StreetFacts(
    val lit: List<Boolean> = emptyList(),
    val open: Boolean = false,
    val lived: Boolean = false,
    val prints: Prints = Prints.UNTOUCHED,
    val sidewalk: Age? = null,
    val own: List<Pair<Float, Float>> = emptyList(),
) {
    companion object {
        val NONE = StreetFacts()
        /** The most house fronts a picture is read for. */
        const val FRONTS = 8

        /**
         * The facts for a picture standing for [house] (none: a street that is nowhere in particular), with armed
         * people on its street ([raiders]: fresh prints along the sidewalk) and the party standing at [own]. All of
         * it is the engine's own reading: the lit-window rule, who lives there and who comes and goes.
         */
        fun of(game: Game, house: MapHouse?, raiders: Boolean, own: List<Pair<Float, Float>> = emptyList()): StreetFacts {
            val walk = if (raiders) Age.FRESH else null
            if (house == null || house.base) return StreetFacts(sidewalk = walk, own = own)
            val c = game.cams
            val near = game.neighborhood.houses.filter { it.id != house.id }.sortedBy { hypot(it.cx - house.cx, it.cy - house.cy) }.take(FRONTS - 1)
            return StreetFacts((listOf(house) + near).map { c.window(it) }, c.comings(house), c.occupied(house), c.prints(house), walk, own)
        }
    }
}

/**
 * The street views of assets/streets drawn as the README there says: the plate for the time of day and the weather,
 * lit windows at midnight, lying snow from the plate's masks, the lamps' pools on the snow at midnight, footprints
 * pressed into it, and the lamps' halos in fog. Only the files of the plate on show are held; they are let go when
 * another plate is asked for.
 */
object StreetPicture {
    /** The plates' size, and the ground rule they were drawn to: focal length as a share of the width, lens height in metres. */
    const val W = 1448f
    const val H = 1086f
    private const val FOCAL = 0.85f * W
    private const val CAM_H = 2.0f

    /** Two plates that are one street with the middle house's front door shut and open: the open one is shown on
     *  days people come and go at the house the picture stands for. More pairs can be added here. */
    class Swap(val shut: String, val open: String)
    val SWAPS = listOf(Swap("street_19", "street_r05"))

    /** The plate (no suffix) for house [place] in [state], swapped to its door-open or door-shut twin by [open]. */
    fun name(place: Int, state: RoomState, open: Boolean): String {
        val n = StreetViews.asset(place, state, TimeOfDay.EVENING).removePrefix("streets/").removeSuffix(".webp")
        val s = SWAPS.firstOrNull { it.shut == n || it.open == n } ?: return n
        return if (open) s.open else s.shut
    }

    /** Morning and day go grey in rain, fog or falling snow; the game's night is the evening plate, midnight its own. */
    fun light(tod: TimeOfDay, o: Outlook): StreetLight {
        val grey = o.rain != Rain.CLEAR || o.fog || o.snow != Snow.NONE
        return when (tod) {
            TimeOfDay.MORNING -> if (grey) StreetLight.OVERCAST else StreetLight.MORNING
            TimeOfDay.DAY -> if (grey) StreetLight.OVERCAST else StreetLight.DAY
            TimeOfDay.EVENING -> StreetLight.EVENING
            else -> StreetLight.MIDNIGHT
        }
    }

    // ---- what is held: the files of one plate
    private class Info(val eye: Float, val lamps: List<FloatArray>, val groups: List<List<Rect>>, val door: Rect?)
    private var held = ""
    private var info: Info? = null
    private var plate: Bitmap? = null
    private var plateLight: StreetLight? = null
    private var lights: Bitmap? = null
    private var snow: Bitmap? = null
    private var snowKey = ""
    private var snowPx: IntArray? = null
    private var decal: Bitmap? = null
    private var decalKey = ""
    /** Files asked for and not there, so that they are not asked for every frame. */
    private val missing = HashSet<String>()

    private fun hold(assets: AssetManager, name: String) {
        if (name == held) return
        plate?.recycle(); lights?.recycle(); snow?.recycle(); decal?.recycle()
        plate = null; plateLight = null; lights = null; snow = null; snowKey = ""; snowPx = null; decal = null; decalKey = ""
        held = name; info = parse(assets, name)
    }

    private fun decode(assets: AssetManager, path: String, config: Bitmap.Config): Bitmap? {
        if (path in missing) return null
        val opts = BitmapFactory.Options().apply { inPreferredConfig = config; inScaled = false }
        val b = try { assets.open(path).use { BitmapFactory.decodeStream(it, null, opts) } } catch (e: java.io.IOException) { null }
        if (b == null) missing.add(path)
        return b
    }

    /** The plate's lights.json: the eye line, the lamps, and the house boxes gathered into house fronts (boxes that
     *  touch are one house), the one nearest the middle first and then outwards; [Info.door] is the box nearest the
     *  middle, where the door path goes. */
    private fun parse(assets: AssetManager, name: String): Info? {
        val text = try { assets.open("streets/${name}_lights.json").bufferedReader().use { it.readText() } } catch (e: java.io.IOException) { return null }
        val m = try { com.logie.brink.engine.Json.parse(text) as? Map<*, *> } catch (e: Exception) { null } ?: return null
        fun nums(v: Any?): List<Float> = (v as? List<*>)?.mapNotNull { (it as? Number)?.toFloat() } ?: emptyList()
        val eye = (m["eye_line"] as? Number)?.toFloat() ?: (H * 0.457f)
        val lamps = (m["lamps"] as? List<*>)?.map { nums(it) }?.filter { it.size >= 3 }?.map { it.toFloatArray() } ?: emptyList()
        val boxes = ((m["houses"] as? List<*>)?.map { nums(it) }?.filter { it.size >= 4 }
            ?.map { Rect(it[0].toInt(), it[1].toInt(), it[2].toInt(), it[3].toInt()) } ?: emptyList()).sortedBy { it.left }
        val groups = ArrayList<MutableList<Rect>>()
        for (b in boxes) { val g = groups.lastOrNull(); if (g != null && b.left - g.last().right <= 3) g.add(b) else groups.add(mutableListOf(b)) }
        val door = boxes.minByOrNull { abs(it.exactCenterX() - W / 2f) }
        val ordered = groups.sortedBy { g -> if (door != null && g.any { it === door }) -1f else g.minOf { abs(it.exactCenterX() - W / 2f) } }
        return Info(eye, lamps, ordered, door)
    }

    // ---- drawing
    private val platePaint = Paint(Paint.FILTER_BITMAP_FLAG)
    private val lightPaint = Paint(Paint.FILTER_BITMAP_FLAG)
    private val snowPaint = Paint().apply { isFilterBitmap = false }
    private val maskPaint = Paint().apply { isFilterBitmap = false; xfermode = PorterDuffXfermode(PorterDuff.Mode.DST_IN) }
    private val addPaint = Paint().apply { xfermode = PorterDuffXfermode(PorterDuff.Mode.ADD) }
    private val poolPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val decalPaint = Paint().apply { isFilterBitmap = false }
    private val haloPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val shaderMatrix = Matrix()
    private val box = RectF()
    private val maskSrc = Rect()
    private val maskDst = RectF()
    /** At midnight with snow lying the plate is brightened under it. */
    private val bright = ColorMatrixColorFilter(ColorMatrix().apply { setScale(1.22f, 1.22f, 1.22f, 1f) })

    /** A ramp of the snow's colours (RGB): in light, in shade, and slush for what is pressed into it. */
    private class Ramp(val lit: IntArray, val shade: IntArray, val slush: IntArray)
    private val EVENING = Ramp(intArrayOf(204, 194, 222), intArrayOf(134, 126, 174), intArrayOf(112, 102, 134))
    private val DAY = Ramp(intArrayOf(243, 246, 251), intArrayOf(168, 190, 226), intArrayOf(140, 144, 158))
    private val MIDNIGHT = Ramp(intArrayOf(80, 92, 130), intArrayOf(36, 44, 78), intArrayOf(34, 38, 60))
    private fun ramp(l: StreetLight) = when (l) { StreetLight.EVENING -> EVENING; StreetLight.MIDNIGHT -> MIDNIGHT; else -> DAY }
    /** The mask's grey through the ramp, and its alpha to settled snow or to a dusting. */
    private fun matrix(r: Ramp, dust: Boolean) = ColorMatrixColorFilter(ColorMatrix(floatArrayOf(
        (r.lit[0] - r.shade[0]) / 255f, 0f, 0f, 0f, r.shade[0].toFloat(),
        (r.lit[1] - r.shade[1]) / 255f, 0f, 0f, 0f, r.shade[1].toFloat(),
        (r.lit[2] - r.shade[2]) / 255f, 0f, 0f, 0f, r.shade[2].toFloat(),
        0f, 0f, 0f, if (dust) 8f else 4f, if (dust) -1600f else 0f)))
    private val filters = HashMap<Int, ColorMatrixColorFilter>()
    private fun filter(l: StreetLight, dust: Boolean): ColorMatrixColorFilter {
        val r = ramp(l); val k = (if (r === EVENING) 0 else if (r === DAY) 1 else 2) * 2 + if (dust) 1 else 0
        return filters.getOrPut(k) { matrix(r, dust) }
    }

    /**
     * Draws the street for house [place] in [state] at [tod] under [o] into [dst] (plate pixels scaled to it), with
     * what [facts] says of the place. False when there is no picture for it.
     */
    fun draw(c: Canvas, dst: RectF, assets: AssetManager, place: Int, state: RoomState, tod: TimeOfDay, o: Outlook, facts: StreetFacts?): Boolean {
        val f = facts ?: StreetFacts.NONE
        hold(assets, name(place, state, f.open))
        val l = light(tod, o)
        if (plateLight != l) { plate?.recycle(); plate = decode(assets, "streets/$held${l.suffix}.webp", Bitmap.Config.RGB_565); plateLight = l }
        val p = plate ?: return false
        val sx = dst.width() / W; val sy = dst.height() / H
        val snowy = o.cover != Cover.NONE
        val night = l == StreetLight.MIDNIGHT
        platePaint.colorFilter = if (night && snowy) bright else null
        c.drawBitmap(p, null, dst, platePaint)
        if (night && f.lit.any { it }) lit(c, dst, assets, f, sx, sy)
        if (snowy) lying(c, dst, assets, l, o.cover == Cover.DUSTING, f, sx, sy)
        return true
    }

    /** The lit windows of the house fronts [f] says are lit, each clipped to its box. */
    private fun lit(c: Canvas, dst: RectF, assets: AssetManager, f: StreetFacts, sx: Float, sy: Float) {
        val info = info ?: return
        val layer = lights ?: decode(assets, "streets/${held}_lights.webp", Bitmap.Config.ARGB_8888)?.also { lights = it } ?: return
        for ((i, g) in info.groups.withIndex()) {
            if (f.lit.getOrNull(i) != true) continue
            for (b in g) { box.set(dst.left + b.left * sx, dst.top + b.top * sy, dst.left + b.right * sx, dst.top + b.bottom * sy); c.drawBitmap(layer, b, box, lightPaint) }
        }
    }

    /** Lying snow from the plate's mask (shovelled where somebody lives), through the ramp of the picture shown. */
    private fun lying(c: Canvas, dst: RectF, assets: AssetManager, l: StreetLight, dust: Boolean, f: StreetFacts, sx: Float, sy: Float) {
        val key = held + if (f.lived) "_snow_shovelled" else "_snow"
        if (key != snowKey) {
            snow?.recycle(); decal?.recycle(); decal = null; decalKey = ""; snowPx = null
            snow = decode(assets, "streets/$key.webp", Bitmap.Config.ARGB_8888); snowKey = key
        }
        val m = snow ?: return
        maskSrc.set(0, 0, m.width, m.height)
        maskDst.set(dst.left, dst.top, dst.left + m.width * 4 * sx, dst.top + m.height * 4 * sy)
        snowPaint.colorFilter = filter(l, dust); snowPaint.alpha = if (dust) 191 else 255
        c.drawBitmap(m, maskSrc, maskDst, snowPaint)
        if (l == StreetLight.MIDNIGHT) pools(c, dst, m, sx, sy)
        prints(c, l, dust, f)
    }

    /** At midnight each lamp's pool of light on the snow: a squashed radial gradient, added, only where snow lies. */
    private fun pools(c: Canvas, dst: RectF, m: Bitmap, sx: Float, sy: Float) {
        val info = info ?: return
        if (info.lamps.isEmpty()) return
        val layer = c.saveLayer(dst, addPaint)
        for (lamp in info.lamps) {
            val tall = lamp[2] - lamp[1]
            val rx = (0.42f * tall + 6f) * sx; val ry = (0.12f * tall + 2f) * sy
            val cx = dst.left + lamp[0] * sx; val cy = dst.top + lamp[2] * sy
            pool(c, cx, cy, rx, ry, true); pool(c, cx, cy, rx, ry * 0.5f, false)
        }
        maskPaint.colorFilter = snowPaint.colorFilter; maskPaint.alpha = snowPaint.alpha
        c.drawBitmap(m, maskSrc, maskDst, maskPaint)
        c.restoreToCount(layer)
    }

    /** Half a pool: exp(-(dx/rx)^2 - (dy/ry)^2) of (96,70,30), below the ground point or above it. */
    private fun pool(c: Canvas, cx: Float, cy: Float, rx: Float, ry: Float, below: Boolean) {
        if (rx <= 0f || ry <= 0f) return
        val reach = POOL_REACH
        val g = RadialGradient(cx, cy, rx * reach, POOL_COLOURS, POOL_STOPS, Shader.TileMode.CLAMP)
        shaderMatrix.reset(); shaderMatrix.setScale(1f, ry / rx, cx, cy); g.setLocalMatrix(shaderMatrix)
        poolPaint.shader = g
        if (below) c.drawRect(cx - rx * reach, cy, cx + rx * reach, cy + ry * reach, poolPaint)
        else c.drawRect(cx - rx * reach, cy - ry * reach, cx + rx * reach, cy, poolPaint)
    }
    private const val POOL_REACH = 2.2f
    private val POOL_STOPS = floatArrayOf(0f, 0.15f, 0.3f, 0.45f, 0.6f, 0.8f, 1f)
    private val POOL_COLOURS = IntArray(POOL_STOPS.size) { i ->
        val d = POOL_STOPS[i] * POOL_REACH; val a = (kotlin.math.exp(-(d * d)) * 255f).toInt().coerceIn(0, 255)
        (a shl 24) or 0x60461E }

    // ---- footprints
    /** A line of prints on the ground from ([x0], [z0]) to ([x1], [z1]) metres (aside, ahead), [age] old. */
    private data class Walk(val x0: Float, val z0: Float, val x1: Float, val z1: Float, val age: Age)

    /** The walks [f] calls for: in at the door (and out again), along the sidewalk, and the party's own. */
    private fun walks(f: StreetFacts): List<Walk> {
        val info = info ?: return emptyList()
        val out = ArrayList<Walk>()
        val d = info.door
        if (d != null && f.prints != Prints.UNTOUCHED) {
            val by = max(d.bottom.toFloat(), info.eye + FOCAL * CAM_H / FARTHEST)
            val ze = FOCAL * CAM_H / (by - info.eye); val xe = (d.exactCenterX() - W / 2f) * ze / FOCAL
            if (f.prints == Prints.INSIDE) out += Walk(0f, NEAREST, xe, ze, Age.FRESH)
            else { out += Walk(-APART, NEAREST, xe - APART, ze, Age.HOURS); out += Walk(xe + APART, ze, APART, NEAREST, Age.FRESH) }
        }
        f.sidewalk?.let { out += Walk(-SIDEWALK_X, SIDEWALK_Z, SIDEWALK_X, SIDEWALK_Z, it) }
        for ((x, z) in f.own) if (z > NEAREST + STRIDE) out += Walk(x, NEAREST - 0.6f, x, z - 0.2f, Age.FRESH)
        return out
    }

    private fun prints(c: Canvas, l: StreetLight, dust: Boolean, f: StreetFacts) {
        val walks = walks(f)
        if (walks.isEmpty()) return
        val key = "$snowKey/$l/$dust/$walks"
        if (key != decalKey) { decal?.recycle(); decal = build(walks, ramp(l), dust); decalKey = key }
        decal?.let { c.drawBitmap(it, maskSrc, maskDst, decalPaint) }
    }

    /** The prints at the mask's size (a quarter of the plate), only where its snow lies, in the ramp's slush. */
    private fun build(walks: List<Walk>, r: Ramp, dust: Boolean): Bitmap? {
        val m = snow ?: return null; val info = info ?: return null
        val mw = m.width; val mh = m.height
        val mask = snowPx ?: IntArray(mw * mh).also { m.getPixels(it, 0, mw, 0, 0, mw, mh); snowPx = it }
        val px = IntArray(mw * mh)
        val slush = (r.slush[0] shl 16) or (r.slush[1] shl 8) or r.slush[2]
        val least = if (dust) 192 else 1               // a dusting is only where the mask's alpha is full
        for ((k, w) in walks.withIndex()) {
            val dx = w.x1 - w.x0; val dz = w.z1 - w.z0; val len = hypot(dx, dz)
            if (len < STRIDE) continue
            val ux = dx / len; val uz = dz / len; val vx = uz; val vz = -ux
            val a = w.age.ordinal
            val colour = ((OPACITY[a] * 255f).toInt() shl 24) or slush
            val grow = SIZE[a]; val keep = (KEEP[a] * 65536f).toInt()
            for (i in 0 until (len / STRIDE).toInt()) {
                val side = if (i % 2 == 0) -SPLAY else SPLAY; val along = i * STRIDE + STRIDE / 2f
                val cx = w.x0 + ux * along + vx * side; val cz = w.z0 + uz * along + vz * side
                if (cz < 0.5f) continue
                stamp(px, mask, mw, mh, info.eye, cx, cz, ux, uz, grow, keep, colour, least, k * 7919 + i)
            }
        }
        return Bitmap.createBitmap(px, mw, mh, Bitmap.Config.ARGB_8888)
    }

    /** One print centred at ([cx], [cz]) heading ([ux], [uz]): a sole and a heel, tested pixel by pixel on the ground. */
    private fun stamp(px: IntArray, mask: IntArray, mw: Int, mh: Int, eye: Float, cx: Float, cz: Float, ux: Float, uz: Float,
                      grow: Float, keep: Int, colour: Int, least: Int, seed: Int) {
        val vx = uz; val vz = -ux
        val soleA = SOLE_L / 2f * grow; val soleB = SOLE_W / 2f * grow; val heelR = HEEL / 2f * grow
        val front = 0.05f * grow; val back = 0.10f * grow
        // the box the print can cover, from its four corners on the ground
        var x0 = Float.MAX_VALUE; var y0 = Float.MAX_VALUE; var x1 = -Float.MAX_VALUE; var y1 = -Float.MAX_VALUE
        for (s in 0 until 4) {
            val au = if (s < 2) front + soleA else -(back + heelR); val av = if (s % 2 == 0) soleB else -soleB
            val gx = cx + ux * au + vx * av; val gz = cz + uz * au + vz * av
            if (gz <= 0.2f) return
            val qx = (W / 2f + FOCAL * gx / gz) / 4f; val qy = (eye + FOCAL * CAM_H / gz) / 4f
            x0 = min(x0, qx); x1 = max(x1, qx); y0 = min(y0, qy); y1 = max(y1, qy)
        }
        val ia = floor(x0).toInt().coerceAtLeast(0); val ib = ceil(x1).toInt().coerceAtMost(mw - 1)
        val ja = floor(y0).toInt().coerceAtLeast(0); val jb = ceil(y1).toInt().coerceAtMost(mh - 1)
        for (j in ja..jb) {
            val fy = (j + 0.5f) * 4f - eye
            if (fy <= 0f) continue
            val z = FOCAL * CAM_H / fy
            for (i in ia..ib) {
                val n = j * mw + i
                if ((mask[n] ushr 24) < least) continue
                val x = ((i + 0.5f) * 4f - W / 2f) * z / FOCAL
                val rx = x - cx; val rz = z - cz
                val u = rx * ux + rz * uz; val v = rx * vx + rz * vz
                val su = (u - front) / soleA; val sv = v / soleB
                val hu = u + back
                if (su * su + sv * sv > 1f && hu * hu + v * v > heelR * heelR) continue
                if (hash(i, j, seed) >= keep) continue
                px[n] = colour
            }
        }
    }

    private fun hash(i: Int, j: Int, seed: Int): Int {
        var h = i * 73856093 xor (j * 19349663) xor (seed * 83492791)
        h = h xor (h ushr 13); h *= 0x5bd1e995; h = h xor (h ushr 15)
        return h and 0xFFFF
    }

    /** The prints' measures in metres: stride, step to either side, sole length and width, heel. */
    private const val STRIDE = 0.70f
    private const val SPLAY = 0.11f
    private const val SOLE_L = 0.17f
    private const val SOLE_W = 0.105f
    private const val HEEL = 0.085f
    /** Fresh, a few hours old, nearly gone: opacity, size, and the share of pixels kept. */
    private val OPACITY = floatArrayOf(0.92f, 0.55f, 0.30f)
    private val SIZE = floatArrayOf(1.0f, 1.15f, 1.35f)
    private val KEEP = floatArrayOf(1.0f, 0.80f, 0.55f)
    /** Where the walks run: from just below the frame, at most this far, the two ways of a door path this far apart,
     *  and the sidewalk across the picture at this depth. */
    private const val NEAREST = 3.6f
    private const val FARTHEST = 40f
    private const val APART = 0.4f
    private const val SIDEWALK_Z = 6f
    private const val SIDEWALK_X = 9f

    // ---- fog
    private val HALO_COLOURS = intArrayOf(0x90FFE6B4.toInt(), 0x40FFE0AA, 0x00FFE0AA)
    private val HALO_STOPS = floatArrayOf(0f, 0.35f, 1f)

    /**
     * In fog after dark, a halo round each lamp of the plate last drawn: [at] gives where a plate point lands on [c],
     * and [k] screen pixels per plate pixel. Drawn over the fog.
     */
    fun halos(c: Canvas, tod: TimeOfDay, o: Outlook, at: (Float, Float) -> FloatArray, k: Float) {
        if (!o.fog) return
        val l = light(tod, o)
        if (l != StreetLight.EVENING && l != StreetLight.MIDNIGHT) return
        val info = info ?: return
        for (lamp in info.lamps) {
            val p = at(lamp[0], lamp[1]); val r = (0.5f * (lamp[2] - lamp[1]) + 24f) * k
            if (r <= 0f) continue
            haloPaint.shader = RadialGradient(p[0], p[1], r, HALO_COLOURS, HALO_STOPS, Shader.TileMode.CLAMP)
            c.drawCircle(p[0], p[1], r, haloPaint)
        }
    }
}
