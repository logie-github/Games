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

    private class Counting(i: java.io.InputStream) : java.io.FilterInputStream(i) {
        var count = 0L
        override fun read(): Int = super.read().also { if (it >= 0) count++ }
        override fun read(b: ByteArray, off: Int, len: Int): Int = super.read(b, off, len).also { if (it > 0) count += it }
    }

    /**
     * Extracts a zip into roms/ps1/<zip name>/ so all its discs share one folder and group together.
     * Returns the number of game files written, or -1 if this exact zip was extracted before.
     */
    fun extractZip(ctx: Context, item: Item, progress: (String, Int) -> Unit, base: File = Paths.games): Int {
        val folder = File(base, item.name.substringBeforeLast('.').replace(Regex("[\\\\/:*?\"<>|]"), "_").trim().ifEmpty { "game" })
        val marker = File(folder, ".zip-size")
        if (marker.exists() && marker.readText().trim() == item.size.toString()) return -1
        folder.mkdirs()
        // Fast path: random access to the zip, entries inflated on several cores at once.
        // Works for real files and for picker files whose descriptor is seekable.
        val pfd = if (item.uri.scheme == "file") null else runCatching { ctx.contentResolver.openFileDescriptor(item.uri, "r") }.getOrNull()
        val path = if (item.uri.scheme == "file") item.uri.path else pfd?.let { "/proc/self/fd/${it.fd}" }
        val fast = if (path == null) null else runCatching { extractParallel(path, folder, progress) }.getOrNull()
        pfd?.close()
        val n = fast ?: extractStreaming(ctx, item, folder, progress)
        if (n == 0 && folder.listFiles().isNullOrEmpty()) folder.delete() else marker.writeText(item.size.toString())
        return n
    }

    private fun isBios(dest: File, ext: String) =
        ext == "bin" && dest.length() == Paths.BIOS_SIZE && Regex("(?i)scph|bios").containsMatchIn(dest.name)

    private fun extractParallel(path: String, folder: File, progress: (String, Int) -> Unit): Int {
        java.util.zip.ZipFile(path).use { zf ->
            val root = folder.canonicalPath + File.separator
            val entries = zf.entries().asSequence().filter { e ->
                !e.isDirectory && e.name.replace('\\', '/').substringAfterLast('.', "").lowercase() in ZIP_EXT &&
                    File(folder, e.name.replace('\\', '/').trimStart('/')).canonicalPath.startsWith(root) // zip-slip guard
            }.sortedByDescending { it.size }.toList()
            if (entries.isEmpty()) return 0
            val total = entries.sumOf { maxOf(it.size, 0L) }.coerceAtLeast(1L)
            val done = java.util.concurrent.atomic.AtomicLong()
            val count = java.util.concurrent.atomic.AtomicInteger()
            val lock = Any(); var last = 0L
            val pool = java.util.concurrent.Executors.newFixedThreadPool(minOf(entries.size, Runtime.getRuntime().availableProcessors().coerceIn(2, 8)))
            try {
                entries.map { e ->
                    pool.submit {
                        val rel = e.name.replace('\\', '/').trimStart('/')
                        val dest = File(folder, rel)
                        dest.parentFile?.mkdirs()
                        zf.getInputStream(e).use { input ->
                            java.io.BufferedOutputStream(dest.outputStream(), 8 shl 20).use { out ->
                                val buf = ByteArray(1 shl 20)
                                while (true) {
                                    val r = input.read(buf); if (r < 0) break
                                    out.write(buf, 0, r)
                                    val d = done.addAndGet(r.toLong())
                                    synchronized(lock) {
                                        val now = System.nanoTime()
                                        if (now - last > 250_000_000L) { last = now; progress(rel.substringAfterLast('/'), (d * 100 / total).toInt().coerceAtMost(100)) }
                                    }
                                }
                            }
                        }
                        if (isBios(dest, rel.substringAfterLast('.', "").lowercase())) {
                            dest.copyTo(File(Paths.bios, dest.name), overwrite = true); dest.delete()
                        } else count.incrementAndGet()
                    }
                }.forEach { it.get() } // rethrows any failure so the caller can fall back
            } finally { pool.shutdownNow() }
            return count.get()
        }
    }

    private fun extractStreaming(ctx: Context, item: Item, folder: File, progress: (String, Int) -> Unit): Int {
        var n = 0
        ctx.contentResolver.openInputStream(item.uri)!!.use { raw ->
            val counting = Counting(raw)
            java.util.zip.ZipInputStream(java.io.BufferedInputStream(counting, 1 shl 20), Charsets.UTF_8).use { zin ->
                while (true) {
                    val e = zin.nextEntry ?: break
                    if (e.isDirectory) continue
                    val rel = e.name.replace('\\', '/').trimStart('/')
                    val ext = rel.substringAfterLast('.', "").lowercase()
                    if (ext !in ZIP_EXT) continue
                    val dest = File(folder, rel)
                    if (!dest.canonicalPath.startsWith(folder.canonicalPath + File.separator)) continue // zip-slip guard
                    dest.parentFile?.mkdirs()
                    // ZipInputStream hands back a few hundred bytes per read; batching the writes into
                    // 8 MB blocks avoids millions of tiny writes to shared storage.
                    java.io.BufferedOutputStream(dest.outputStream(), 8 shl 20).use { out ->
                        val buf = ByteArray(1 shl 20)
                        var lastReport = 0L
                        while (true) {
                            val r = zin.read(buf); if (r < 0) break
                            out.write(buf, 0, r)
                            val now = System.nanoTime()
                            if (item.size > 0 && now - lastReport > 250_000_000L) {
                                lastReport = now
                                progress(rel.substringAfterLast('/'), (counting.count * 100 / item.size).toInt().coerceAtMost(100))
                            }
                        }
                    }
                    if (ext == "bin" && dest.length() == Paths.BIOS_SIZE && Regex("(?i)scph|bios").containsMatchIn(dest.name)) {
                        dest.copyTo(File(Paths.bios, dest.name), overwrite = true); dest.delete()
                    } else n++
                }
            }
        }
        return n
    }

    /** A PS1 BIOS dropped into the shared roms/ps1 folder (or roms/ps1/bios) is picked up automatically. */
    fun adoptSharedBios() {
        if (!Paths.shared.isDirectory) return
        Paths.shared.walkTopDown().maxDepth(2).filter { it.isFile && it.length() == Paths.BIOS_SIZE && Regex("(?i)scph|bios").containsMatchIn(it.name) }
            .forEach { f -> File(Paths.bios, f.name).takeIf { !it.exists() }?.let { f.copyTo(it) } }
    }

    private fun zipsIn(): List<File> =
        Paths.libraries().flatMap { lib -> lib.walkTopDown().filter { it.isFile && it.extension.equals("zip", true) }.toList() }

    private fun targetFolder(z: File) = File(z.parentFile, z.nameWithoutExtension.replace(Regex("[\\\\/:*?\"<>|]"), "_").trim().ifEmpty { "game" })

    /** Zips in the library whose folder has not been unpacked yet. */
    fun pendingZips(): List<File> = zipsIn().filter { z ->
        val m = File(targetFolder(z), ".zip-size")
        !(m.exists() && m.readText().trim() == z.length().toString())
    }

    /**
     * Unpacks zips found in the library next to themselves: roms/ps1/Game.zip -> roms/ps1/Game/.
     * Zips in the shared roms/ps1 folder are left in place; copies in app storage are removed.
     */
    fun extractLocalZips(ctx: Context, progress: (String, Int) -> Unit): Int {
        var done = 0
        for (z in pendingZips()) {
            runCatching { extractZip(ctx, Item(Uri.fromFile(z), z.name, z.length()), progress, z.parentFile!!) }
                .onSuccess { done++; if (z.path.startsWith(Paths.games.path)) z.delete() }
        }
        // Zips in app storage that were already unpacked are redundant.
        zipsIn().filter { it.path.startsWith(Paths.games.path) }.forEach { it.delete() }
        return done
    }

    class Item(val uri: Uri, val name: String, val size: Long)

    private val GAME_EXT = setOf("cue", "bin", "chd", "pbp", "iso", "img", "m3u", "ecm", "zip")
    private val ZIP_EXT = setOf("cue", "bin", "chd", "pbp", "iso", "img", "m3u", "ecm", "sbi", "ppf", "sub")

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
        var bios = 0; var games = 0; var failed = 0; var skipped = 0; var zips = 0
        for (it in items) {
            if (it.name.endsWith(".zip", true)) {
                try { if (extractZip(ctx, it, progress) >= 0) zips++ else skipped++ } catch (e: Exception) { failed++ }
                continue
            }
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
            if (zips > 0) add("$zips zip${if (zips > 1) "s" else ""} extracted")
            if (games > 0) add("$games file${if (games > 1) "s" else ""} added")
            if (skipped > 0) add("$skipped already there")
            if (failed > 0) add("$failed failed")
        }.joinToString(", ")
    }
}
