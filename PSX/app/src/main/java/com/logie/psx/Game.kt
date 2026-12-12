package com.logie.psx

import android.graphics.Color
import java.io.File

data class Game(val file: File, val title: String, val color: Int, val discs: Int = 1) {
    /** Filesystem-safe key for per-game states. */
    val key: String get() = file.nameWithoutExtension.replace(Regex("[^A-Za-z0-9._-]"), "_")
    val coverFile: File?
        get() = listOf("png", "jpg", "jpeg", "webp")
            .map { File(Paths.covers, file.nameWithoutExtension + "." + it) }
            .firstOrNull { it.exists() }
}

object GameScanner {
    private val EXT = setOf("cue", "chd", "pbp", "iso", "img", "m3u", "ecm")
    // "(Disc 2)", "(Disc 2 of 3)", "(CD2)" anywhere, or " Disc 2" / " CD2" at the end of the name.
    private val DISC = Regex("""\s*\((?:disc|disk|cd)\s*(\d+)(?:\s*of\s*\d+)?\)|[\s_-]+(?:disc|disk|cd)\s*(\d+)$""", RegexOption.IGNORE_CASE)

    fun scan(): List<Game> {
        val all = Paths.libraries().flatMap { lib -> lib.walkTopDown().maxDepth(3).filter { it.isFile && it.extension.lowercase() in EXT }.toList() }
        // Files listed inside a playlist belong to that playlist's entry.
        val inPlaylists = all.filter { it.extension.lowercase() == "m3u" }.flatMap { m3u ->
            runCatching { m3u.readLines() }.getOrDefault(emptyList())
                .map { it.trim() }.filter { it.isNotEmpty() && !it.startsWith("#") }
                .map { File(m3u.parentFile, it).canonicalPath }
        }.toSet()
        // One file per name: a .cue or .chd wins over other formats of the same disc.
        val files = all
            .filter { it.canonicalPath !in inPlaylists }
            .groupBy { it.parentFile.path + "/" + it.nameWithoutExtension }
            .map { (_, v) -> v.minBy { pri(it) } }

        // Numbered discs of one game in one folder become a single entry backed by a generated playlist.
        class Entry(val file: File, val base: String, val num: Int?)
        val entries = files.map { f ->
            val m = DISC.find(f.nameWithoutExtension)
            Entry(f, if (m != null) baseName(f.nameWithoutExtension, m.range) else f.nameWithoutExtension,
                m?.let { (it.groupValues[1].ifEmpty { it.groupValues[2] }).toIntOrNull() })
        }
        val games = ArrayList<Game>()
        val numbered = entries.filter { it.num != null }.groupBy { it.file.parentFile.path + "/" + it.base.lowercase() }
        for ((_, g) in numbered) {
            val discs = g.sortedBy { it.num }
            if (discs.size < 2) {
                val f = discs[0].file; val t = cleanTitle(f.nameWithoutExtension)
                games.add(Game(f, t, colorFor(t)))
                continue
            }
            val base = discs[0].base
            val m3u = File(File(Paths.root, "playlists").apply { mkdirs() }, base.replace(Regex("[^A-Za-z0-9._ ()\\[\\]-]"), "_") + ".m3u")
            val text = discs.joinToString("\n") { it.file.absolutePath } + "\n"
            if (!m3u.exists() || m3u.readText() != text) m3u.writeText(text)
            val t = cleanTitle(base)
            games.add(Game(m3u, t, colorFor(t), discs.size))
        }
        for (e in entries.filter { it.num == null }) {
            val t = cleanTitle(e.file.nameWithoutExtension)
            games.add(Game(e.file, t, colorFor(t)))
        }
        return games.sortedBy { it.title.lowercase() }
    }

    /** Name without the disc token and without per-disc subtitles such as "(Arcade)" that follow it. */
    private fun baseName(name: String, disc: IntRange): String {
        val after = name.substring(disc.last + 1).replace(Regex("\\s*[\\(\\[][^\\)\\]]*[\\)\\]]"), "")
        return (name.substring(0, disc.first) + after).trim()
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
