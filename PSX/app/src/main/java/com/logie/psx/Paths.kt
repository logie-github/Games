package com.logie.psx

import android.content.Context
import java.io.File

/** App-private storage: no permissions needed. Files arrive through the in-app "Add files" picker. */
object Paths {
    lateinit var root: File
        private set
    val games get() = File(root, "roms/ps1")
    val bios get() = File(root, "bios")
    val saves get() = File(root, "saves")   // memory cards (written by the core)
    val states get() = File(root, "states") // save states
    val covers get() = File(root, "covers")

    /** The phone's own roms/ps1 folder. Only usable once file access is granted. */
    val shared get() = File(android.os.Environment.getExternalStorageDirectory(), "roms/ps1")

    /** App library plus the shared folder when it can be read. */
    fun libraries(): List<File> = listOfNotNull(games, shared.takeIf { it.isDirectory && it.canRead() })

    fun init(ctx: Context) {
        root = ctx.getExternalFilesDir(null) ?: ctx.filesDir
        // Earlier builds kept discs in games/.
        val old = File(root, "games")
        if (old.isDirectory && !games.exists()) { games.parentFile?.mkdirs(); old.renameTo(games) }
        for (d in listOf(games, bios, saves, states, covers)) d.mkdirs()
    }

    /** A PS1 BIOS image is exactly 512 KiB. */
    const val BIOS_SIZE = 524_288L
    fun hasBios(): Boolean = bios.listFiles()?.any { it.isFile && it.length() == BIOS_SIZE } == true
}
