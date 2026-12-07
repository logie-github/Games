package com.logie.brink

import android.content.res.AssetManager
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Rect
import com.logie.brink.engine.ActorModel
import com.logie.brink.engine.Json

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
