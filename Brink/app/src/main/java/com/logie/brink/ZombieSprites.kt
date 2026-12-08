package com.logie.brink

import android.content.res.AssetManager
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Rect
import com.logie.brink.engine.ActorModel
import com.logie.brink.engine.Json
import com.logie.brink.engine.Look
import kotlin.random.Random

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
    private val undressLuma: Map<String, List<FloatArray>>     // adults with undressed atlases (_u1.._u3): each one's part brightness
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
        undressLuma = list.filter { it["undress"] is List<*> }.associate { it["id"] as String to (it["undress"] as List<*>).map { l -> (l as List<*>).map { v -> (v as Double).toFloat() }.toFloatArray() } }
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
    fun canUndress(model: String) = model in undressLuma

    /** The look of [model] met in the world; one adult in [Look.UNDRESS_ODDS] turns up undressed. */
    fun rollLook(model: String, rng: Random): Look =
        if (!hasLooks(model)) Look() else Look.roll(rng, skins.keys.toList(), tops.keys.toList(), bottoms.keys.toList(), canUndress(model))

    /** [atlas] in a [look]. */
    fun atlas(model: String, pitch: String, look: Look): Bitmap = dressed(model, pitch, look, "")

    /** [poseAtlas] in a [look]. */
    fun poseAtlas(model: String, pitch: String, look: Look): Bitmap = dressed(model, pitch, look, "pose_")

    /**
     * An undressed look draws from its own atlases: `<model>_u<level>`, baked from the figure with a plain bare body
     * in place of its clothed torso and limbs (tools/bake_parts.py NudeRig).
     */
    private fun dressed(model: String, pitch: String, look: Look, kind: String): Bitmap {
        if (look.plain || !hasLooks(model)) return if (kind.isEmpty()) atlas(model, pitch) else poseAtlas(model, pitch)
        val u = if (canUndress(model)) look.undress.coerceIn(0, 3) else 0
        val base = if (u > 0) "${model}_u$u" else model
        val avg = if (u > 0) undressLuma.getValue(model)[u - 1] else luma.getValue(model)
        return cache.getOrPut("${base}_$kind$pitch#${look.skin}.${look.top}.${look.bottom}") { recolor("${base}_$kind$pitch", "${base}_${kind}mask_$pitch", avg, look) }
    }

    /**
     * An atlas with its skin, top and bottom pixels (red, green, blue in the mask atlas) given the look's colours. A
     * pixel keeps its shading: it becomes the new colour times its brightness over that part's average brightness.
     */
    private fun recolor(name: String, maskName: String, avg: FloatArray, look: Look): Bitmap {
        val opts = BitmapFactory.Options().apply { inScaled = false }
        val src = assets.open("$dir/$name.png").use { BitmapFactory.decodeStream(it, null, opts)!! }
        val mask = assets.open("$dir/$maskName.png").use { BitmapFactory.decodeStream(it, null, opts)!! }
        val w = src.width; val h = src.height
        val px = IntArray(w * h); val mk = IntArray(w * h)
        src.getPixels(px, 0, w, 0, 0, w, h); mask.getPixels(mk, 0, w, 0, 0, w, h)
        src.recycle(); mask.recycle()
        val colours = arrayOf(look.skin?.let { skins[it] }, look.top?.let { tops[it] }, look.bottom?.let { bottoms[it] })
        for (i in px.indices) {
            val p = px[i]
            if (p ushr 24 == 0) continue
            val c = mk[i]
            val part = when { (c shr 16 and 255) > 127 -> 0; (c shr 8 and 255) > 127 -> 1; (c and 255) > 127 -> 2; else -> continue }
            val to = colours[part] ?: continue
            if (avg[part] <= 0f) continue
            val l = 0.299f * (p shr 16 and 255) + 0.587f * (p shr 8 and 255) + 0.114f * (p and 255)
            val k = (l / avg[part]).coerceIn(0.2f, 1.9f)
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
