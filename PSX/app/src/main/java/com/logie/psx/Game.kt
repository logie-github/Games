package com.logie.psx

import android.graphics.Color
import java.io.File

data class Game(val file: File, val title: String, val color: Int) {
    /** Filesystem-safe key for per-game states. */
    val key: String get() = file.nameWithoutExtension.replace(Regex("[^A-Za-z0-9._-]"), "_")
    val coverFile: File?
        get() = listOf("png", "jpg", "jpeg", "webp")
            .map { File(Paths.covers, file.nameWithoutExtension + "." + it) }
            .firstOrNull { it.exists() }
}

object GameScanner {
    private val EXT = setOf("cue", "chd", "pbp", "iso", "img", "m3u", "ecm")

    fun scan(): List<Game> {
        val all = Paths.games.walkTopDown().maxDepth(3).filter { it.isFile && it.extension.lowercase() in EXT }.toList()
        // Files listed inside a playlist belong to that playlist's entry.
        val inPlaylists = all.filter { it.extension.lowercase() == "m3u" }.flatMap { m3u ->
            runCatching { m3u.readLines() }.getOrDefault(emptyList())
                .map { it.trim() }.filter { it.isNotEmpty() && !it.startsWith("#") }
                .map { File(m3u.parentFile, it).canonicalPath }
        }.toSet()
        // A .cue or .chd with the same name as another format wins over raw images.
        return all
            .filter { it.canonicalPath !in inPlaylists }
            .groupBy { it.parentFile.path + "/" + it.nameWithoutExtension }
            .map { (_, v) -> v.minBy { pri(it) } }
            .map { f ->
                val title = cleanTitle(f.nameWithoutExtension)
                Game(f, title, colorFor(title))
            }
            .sortedBy { it.title.lowercase() }
    }

    private fun pri(f: File) = when (f.extension.lowercase()) { "m3u" -> 0; "cue" -> 1; "chd" -> 2; "pbp" -> 3; else -> 4 }

    /** "Game Name (USA) (Disc 1) [!]" -> "Game Name (Disc 1)" */
    fun cleanTitle(name: String): String {
        val disc = Regex("\\((Disc \\d+)\\)", RegexOption.IGNORE_CASE).find(name)?.value
        val base = name.replace(Regex("\\s*[\\(\\[][^\\)\\]]*[\\)\\]]"), "").trim().ifEmpty { name }
        return if (disc != null) "$base $disc" else base
    }

    private fun colorFor(title: String): Int {
        val hue = ((title.hashCode().toLong() and 0x7fffffff) % 360).toFloat()
        return Color.HSVToColor(floatArrayOf(hue, 0.55f, 0.85f))
    }
}
