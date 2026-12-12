package com.logie.psx

import android.content.Context
import android.net.Uri
import android.provider.OpenableColumns
import java.io.File

/** Copies picked files into app storage. A 512 KiB .bin is the BIOS; everything else is a game file. */
object Importer {
    fun nameOf(ctx: Context, uri: Uri): String =
        ctx.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use {
            if (it.moveToFirst()) it.getString(0) else null
        } ?: uri.lastPathSegment?.substringAfterLast('/') ?: "file"

    private fun sizeOf(ctx: Context, uri: Uri): Long =
        ctx.contentResolver.query(uri, arrayOf(OpenableColumns.SIZE), null, null, null)?.use {
            if (it.moveToFirst() && !it.isNull(0)) it.getLong(0) else -1L
        } ?: -1L

    class Item(val uri: Uri, val name: String, val size: Long)

    private val GAME_EXT = setOf("cue", "bin", "chd", "pbp", "iso", "img", "m3u", "ecm")

    fun itemsOf(ctx: Context, uris: List<Uri>) = uris.map { Item(it, nameOf(ctx, it), sizeOf(ctx, it)) }

    /** Every game file and BIOS candidate under a picked folder, any depth. */
    fun itemsOfTree(ctx: Context, tree: Uri): List<Item> {
        val out = ArrayList<Item>()
        fun walk(d: androidx.documentfile.provider.DocumentFile) {
            for (f in d.listFiles()) {
                if (f.isDirectory) { walk(f); continue }
                val n = f.name ?: continue
                val ext = n.substringAfterLast('.', "").lowercase()
                if (ext in GAME_EXT || f.length() == Paths.BIOS_SIZE) out.add(Item(f.uri, n, f.length()))
            }
        }
        androidx.documentfile.provider.DocumentFile.fromTreeUri(ctx, tree)?.let { walk(it) }
        return out
    }

    /** Returns a one-line summary. [progress] gets (file name, percent) from the worker thread. */
    fun import(ctx: Context, items: List<Item>, progress: (String, Int) -> Unit): String {
        var bios = 0; var games = 0; var failed = 0; var skipped = 0
        for (it in items) {
            val name = it.name.replace('/', '_'); val size = it.size; val uri = it.uri
            val isBios = size == Paths.BIOS_SIZE && name.substringAfterLast('.', "").lowercase() in setOf("bin", "rom", "")
            val dest = File(if (isBios) Paths.bios else Paths.games, name)
            if (dest.exists() && dest.length() == size) { skipped++; continue } // already imported
            try {
                ctx.contentResolver.openInputStream(uri)!!.use { input ->
                    dest.outputStream().use { out ->
                        val buf = ByteArray(1 shl 20)
                        var done = 0L
                        while (true) {
                            val n = input.read(buf); if (n < 0) break
                            out.write(buf, 0, n); done += n
                            if (size > 0) progress(name, (done * 100 / size).toInt())
                        }
                    }
                }
                if (isBios) bios++ else games++
            } catch (e: Exception) { dest.delete(); failed++ }
        }
        return buildList {
            if (bios > 0) add("BIOS added")
            if (games > 0) add("$games file${if (games > 1) "s" else ""} added")
            if (skipped > 0) add("$skipped already there")
            if (failed > 0) add("$failed failed")
        }.joinToString(", ")
    }
}
