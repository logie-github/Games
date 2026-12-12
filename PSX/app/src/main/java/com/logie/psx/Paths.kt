package com.logie.psx

import android.os.Environment
import java.io.File

/** Everything the user touches lives under /sdcard/PSX so it can be copied in and backed up. */
object Paths {
    val root: File get() = File(Environment.getExternalStorageDirectory(), "PSX")
    val games: File get() = File(root, "games")
    val bios: File get() = File(root, "bios")
    val saves: File get() = File(root, "saves")   // memory cards (written by the core)
    val states: File get() = File(root, "states") // save states
    val covers: File get() = File(root, "covers") // optional <disc name>.png / .jpg label art

    fun ensure() {
        for (d in listOf(games, bios, saves, states, covers)) d.mkdirs()
    }

    fun hasBios(): Boolean =
        bios.listFiles()?.any { it.isFile && it.extension.lowercase() == "bin" && it.length() in 400_000..600_000 } == true
}
