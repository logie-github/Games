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

    /** Returns a one-line summary. [progress] gets (file name, percent) from the worker thread. */
    fun import(ctx: Context, uris: List<Uri>, progress: (String, Int) -> Unit): String {
        var bios = 0; var games = 0; var failed = 0
        for (uri in uris) {
            val name = nameOf(ctx, uri).replace('/', '_')
            val size = sizeOf(ctx, uri)
            val isBios = size == Paths.BIOS_SIZE && name.substringAfterLast('.', "").lowercase() in setOf("bin", "rom", "")
            val dest = File(if (isBios) Paths.bios else Paths.games, name)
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
            if (failed > 0) add("$failed failed")
        }.joinToString(", ")
    }
}
