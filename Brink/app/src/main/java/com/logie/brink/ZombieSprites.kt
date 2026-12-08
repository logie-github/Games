package com.logie.brink

import android.content.res.AssetManager
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Rect
import com.logie.brink.engine.ActorModel
import com.logie.brink.engine.Json
import com.logie.brink.engine.Look
import kotlin.random.Random

private const val BARE_SHADE = 0.4f      // as tools/bake_parts.py

/**
 * Pre-rendered zombie atlases (tools/bake_zombies.py). One PNG per model and lens pitch:
 * 8 heading rows x (8 walk frames + 1 standing frame). Atlases decode on first use.
 */
class ZombieSprites(private val assets: AssetManager, private val dir: String = "zombies", index: String = "zombies.json") {
    val frameW: Int
    val frameH: Int
    /** Pixel inside a frame where the feet touch the ground. */
    val anchorX: Float
    val anchorY: Float
    val models: List<ActorModel>
    /** Static poses (columns of the `_pose_` atlases), when the set has them. */
    val poses: List<String>
    private val bodyPx: Map<String, Float>
    /** Looks a set offers (tools/bake_parts.py): colours by name, and each model's average brightness of skin, top, bottom. */
    val skins: Map<String, IntArray>
    val tops: Map<String, IntArray>
    val bottoms: Map<String, IntArray>
    private val luma: Map<String, FloatArray>
    private val ownSkin: Map<String, IntArray>      // models with undressed versions: their own skin colour as baked
    private val band: Set<String>                   // those that keep a chest band with the top off
    // Few atlases are on screen at once; keep the most recent ones and recycle the rest.
    private val cache = object : LinkedHashMap<String, Bitmap>(8, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, Bitmap>) = size > 12
    }

    init {
        @Suppress("UNCHECKED_CAST")
        val m = Json.parse(assets.open("$dir/$index").bufferedReader().use { it.readText() }) as Map<String, Any?>
        val f = m["frame"] as List<*>; val a = m["anchor"] as List<*>
        frameW = (f[0] as Double).toInt(); frameH = (f[1] as Double).toInt()
        anchorX = (a[0] as Double).toFloat(); anchorY = (a[1] as Double).toFloat()
        bodyPx = (m["bodyPx"] as Map<*, *>).entries.associate { it.key as String to (it.value as Double).toFloat() }
        poses = (m["poses"] as List<*>?)?.map { it as String } ?: emptyList()
        fun table(key: String) = (m[key] as Map<*, *>?)?.entries?.associate { e -> e.key as String to (e.value as List<*>).map { (it as Double).toInt() }.toIntArray() } ?: emptyMap()
        skins = table("skins"); tops = table("tops"); bottoms = table("bottoms")
        luma = (m["models"] as List<*>).mapNotNull { it as Map<*, *>; (it["luma"] as List<*>?)?.let { l -> it["id"] as String to l.map { v -> (v as Double).toFloat() }.toFloatArray() } }.toMap()
        val list = (m["models"] as List<*>).map { it as Map<*, *> }
        ownSkin = list.filter { it["undress"] == true }.associate { it["id"] as String to (it["skinRgb"] as List<*>).map { v -> (v as Double).toInt() }.toIntArray() }
        band = list.filter { it["band"] == true }.map { it["id"] as String }.toSet()
        models = (m["models"] as List<*>).map { it as Map<*, *>; ActorModel(it["id"] as String, (it["walkSeconds"] as Double).toFloat()) }
    }

    /** Sprite pixels spanned by a standing body at this pitch; scales frames to the scene. */
    fun bodyPx(pitch: String) = bodyPx.getValue(pitch)

    fun atlas(model: String, pitch: String): Bitmap = cache.getOrPut("${model}_$pitch") {
        val opts = BitmapFactory.Options().apply { inScaled = false }
        assets.open("$dir/${model}_$pitch.png").use { BitmapFactory.decodeStream(it, null, opts)!! }
    }

    fun poseAtlas(model: String, pitch: String): Bitmap = cache.getOrPut("${model}_pose_$pitch") {
        val opts = BitmapFactory.Options().apply { inScaled = false }
        assets.open("$dir/${model}_pose_$pitch.png").use { BitmapFactory.decodeStream(it, null, opts)!! }
    }

    /** True when [model] can be recoloured (some figures keep their one look). */
    fun hasLooks(model: String) = luma[model]?.any { it > 0f } == true

    /** True when [model] is an adult with undressed versions. */
    fun canUndress(model: String) = model in ownSkin

    /** The look of [model] met in the world; one adult in [Look.UNDRESS_ODDS] turns up undressed. */
    fun rollLook(model: String, rng: Random): Look =
        if (!hasLooks(model)) Look() else Look.roll(rng, skins.keys.toList(), tops.keys.toList(), bottoms.keys.toList(), canUndress(model))

    /** [atlas] in a [look]. */
    fun atlas(model: String, pitch: String, look: Look): Bitmap =
        if (look.plain || !hasLooks(model)) atlas(model, pitch) else cache.getOrPut("${model}_$pitch#${look.key}") { recolor(model, "${model}_$pitch", "${model}_mask_$pitch", look) }

    /** [poseAtlas] in a [look]. */
    fun poseAtlas(model: String, pitch: String, look: Look): Bitmap =
        if (look.plain || !hasLooks(model)) poseAtlas(model, pitch) else cache.getOrPut("${model}_pose_$pitch#${look.key}") { recolor(model, "${model}_pose_$pitch", "${model}_pose_mask_$pitch", look) }

    /**
     * An atlas with its skin, top and bottom pixels given the look's colours. The mask atlas says what each pixel is:
     * red skin, green top, blue bottom, yellow top on the chest band, cyan top over the hips, magenta bottom over the
     * hips. A pixel keeps its shading: it becomes the new colour times its brightness over that part's average
     * brightness. An undressed look turns the garment pixels it bares to skin, with the cloth's folds toned down.
     */
    private fun recolor(model: String, name: String, maskName: String, look: Look): Bitmap {
        val opts = BitmapFactory.Options().apply { inScaled = false }
        val src = assets.open("$dir/$name.png").use { BitmapFactory.decodeStream(it, null, opts)!! }
        val mask = assets.open("$dir/$maskName.png").use { BitmapFactory.decodeStream(it, null, opts)!! }
        val w = src.width; val h = src.height
        val px = IntArray(w * h); val mk = IntArray(w * h)
        src.getPixels(px, 0, w, 0, 0, w, h); mask.getPixels(mk, 0, w, 0, 0, w, h)
        src.recycle(); mask.recycle()
        val avg = luma.getValue(model)
        val u = if (canUndress(model)) look.undress else 0
        val skin = look.skin?.let { skins[it] }
        val bareSkin = skin ?: ownSkin[model]
        val part = intArrayOf(-1, 0, 1, 2, 1, 1, 2)                       // class -> skin, top or bottom
        val bare = BooleanArray(7)
        bare[2] = u >= 1; bare[4] = u >= 1 && (u == 3 || model !in band); bare[5] = u == 3; bare[3] = u >= 2; bare[6] = u == 3
        val colours = arrayOf(skin, look.top?.let { tops[it] }, look.bottom?.let { bottoms[it] })
        for (i in px.indices) {
            val p = px[i]
            if (p ushr 24 == 0) continue
            val c = mk[i]
            val r = (c shr 16 and 255) > 127; val g = (c shr 8 and 255) > 127; val b = (c and 255) > 127
            val cls = when { r && g -> 4; g && b -> 5; r && b -> 6; r -> 1; g -> 2; b -> 3; else -> continue }
            val to = (if (bare[cls]) bareSkin else colours[part[cls]]) ?: continue
            val a = avg[part[cls]]
            if (a <= 0f) continue
            val l = 0.299f * (p shr 16 and 255) + 0.587f * (p shr 8 and 255) + 0.114f * (p and 255)
            var k = l / a
            if (bare[cls]) k = 1f + (k - 1f) * BARE_SHADE
            k = k.coerceIn(0.2f, 1.9f)
            px[i] = (p and 0xFF000000.toInt()) or ((to[0] * k).toInt().coerceAtMost(255) shl 16) or ((to[1] * k).toInt().coerceAtMost(255) shl 8) or (to[2] * k).toInt().coerceAtMost(255)
        }
        return Bitmap.createBitmap(px, w, h, Bitmap.Config.ARGB_8888)
    }

    /** Frame of a static pose; false when this set has no such pose. */
    fun poseFrame(heading: Int, pose: String, out: Rect): Boolean {
        val col = poses.indexOf(pose)
        if (col < 0) return false
        out.set(col * frameW, heading * frameH, (col + 1) * frameW, (heading + 1) * frameH)
        return true
    }

    fun frame(heading: Int, walking: Boolean, phase: Float, out: Rect) {
        val col = if (walking) (phase * 8).toInt().coerceIn(0, 7) else 8
        out.set(col * frameW, heading * frameH, (col + 1) * frameW, (heading + 1) * frameH)
    }
}
