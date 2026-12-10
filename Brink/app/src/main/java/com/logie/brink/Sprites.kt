package com.logie.brink

import android.app.ActivityManager
import android.content.ComponentCallbacks2
import android.content.Context
import android.content.res.AssetManager
import android.content.res.Configuration
import android.util.LruCache
import java.util.WeakHashMap

/**
 * The app's sprites, in one place: one [ZombieSprites] per sheet (zombies, humans, npcs) shared by every view, and one
 * cache of decoded atlases for all of them, kept within a budget in bytes. An atlas is kept as a [SpriteSheet] per
 * heading, cut down to the pixels its frames have, since a figure shows one heading at a time: everything drawn in the
 * busiest frame of a long session comes to about 4 MB.
 *
 * The budget is an eighth of the heap the system gives the app ([ActivityManager.getMemoryClass]), no more than
 * [MAX_BUDGET] and no less than [MIN_BUDGET]. The least recently drawn rows go first. When the system asks for
 * memory back ([ComponentCallbacks2.onTrimMemory], [ComponentCallbacks2.onLowMemory]) the cache is cut down or emptied.
 *
 * An atlas that leaves the cache is only let go of, never recycled: a view may be in the middle of drawing it, or a
 * display list waiting to be drawn may still hold it, and the garbage collector frees it once nothing does.
 */
object Sprites {
    const val MIN_BUDGET = 16 shl 20
    const val MAX_BUDGET = 48 shl 20

    /** The budget for a heap of [memoryClassMb] megabytes. */
    fun budgetFor(memoryClassMb: Int): Int = ((memoryClassMb.toLong() shl 20) / 8).coerceIn(MIN_BUDGET.toLong(), MAX_BUDGET.toLong()).toInt()

    private val sets = WeakHashMap<AssetManager, HashMap<String, ZombieSprites>>()
    private var cache = sized(MAX_BUDGET)
    private var watched: Context? = null

    /** The most bytes the cache has held at once, and how many atlases have been decoded, since [resetStats]. */
    var peakBytes = 0L; private set
    var decodes = 0; private set
    /** Bytes held now, and the budget. */
    val bytes: Int get() = cache.size()
    val budget: Int get() = cache.maxSize()

    fun zombies(context: Context) = of(context, "zombies", "zombies.json")
    fun humans(context: Context) = of(context, "humans", "humans.json")
    fun npcs(context: Context) = of(context, "npcs", "npcs.json")

    /** The one sprite set read from `assets/[dir]/[index]`. */
    fun of(context: Context, dir: String, index: String): ZombieSprites {
        watch(context)
        val assets = context.assets
        return sets.getOrPut(assets) { HashMap() }.getOrPut("$dir/$index") { ZombieSprites(assets, dir, index) }
    }

    /**
     * Row [row] of the atlas whose rows are kept as [keys]. When it is not in the cache the atlas is decoded by [load]
     * and the row goes in; so do the atlas's other rows, should the figure turn, as far as they fit without putting
     * out anything else.
     */
    internal fun row(keys: Array<String>, row: Int, load: () -> List<SpriteSheet>): SpriteSheet {
        cache.get(keys[row])?.let { return it }
        val rows = load()
        decodes++
        cache.put(keys[row], rows[row])
        // (Letting them put rows out, of figures still being drawn, could start a run of decodes.)
        for (i in rows.indices) if (i != row && cache.get(keys[i]) == null && cache.size() + rows[i].bytes <= cache.maxSize()) cache.put(keys[i], rows[i])
        if (cache.size() > peakBytes) peakBytes = cache.size().toLong()
        return rows[row]
    }

    /** Lets go of every atlas (none is recycled; see the class). */
    fun clear() = cache.evictAll()

    fun resetStats() { peakBytes = cache.size().toLong(); decodes = 0 }

    /** Sizes the budget from the heap the app is given, and listens for the system asking for memory back. Once per process. */
    private fun watch(context: Context) {
        if (watched != null) return
        val app = context.applicationContext ?: context
        watched = app
        val memoryClass = try { (app.getSystemService(Context.ACTIVITY_SERVICE) as ActivityManager?)?.memoryClass } catch (e: RuntimeException) { null }
        if (memoryClass != null && memoryClass > 0) budgetFor(memoryClass).let { if (it != cache.maxSize()) cache.resize(it) }
        try { app.registerComponentCallbacks(trimmer) } catch (e: RuntimeException) { }
    }

    @Suppress("DEPRECATION")
    private val trimmer = object : ComponentCallbacks2 {
        override fun onTrimMemory(level: Int) = trim(level)
        override fun onLowMemory() = clear()
        override fun onConfigurationChanged(newConfig: Configuration) {}
    }

    /** What [ComponentCallbacks2.onTrimMemory] asks: in the background, or short of memory, everything goes; a little short, half. */
    @Suppress("DEPRECATION")
    fun trim(level: Int) {
        when {
            level >= ComponentCallbacks2.TRIM_MEMORY_UI_HIDDEN || level >= ComponentCallbacks2.TRIM_MEMORY_RUNNING_CRITICAL -> clear()
            level >= ComponentCallbacks2.TRIM_MEMORY_RUNNING_LOW -> cache.trimToSize(cache.maxSize() / 2)
        }
    }

    private fun sized(bytes: Int) = object : LruCache<String, SpriteSheet>(bytes) {
        override fun sizeOf(key: String, value: SpriteSheet) = value.bytes.coerceAtLeast(1)
    }
}
