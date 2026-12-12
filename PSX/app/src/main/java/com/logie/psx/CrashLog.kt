package com.logie.psx

import android.content.Context
import java.io.File

/** Writes uncaught Java exceptions to last-crash.txt so the shelf can show what went wrong. */
object CrashLog {
    private fun file(ctx: Context) = File(ctx.getExternalFilesDir(null) ?: ctx.filesDir, "last-crash.txt")

    /** Installed from the Application, so every process (shelf and game) is covered from its first line. */
    fun install(ctx: Context) {
        val f = file(ctx)
        val previous = Thread.getDefaultUncaughtExceptionHandler()
        Thread.setDefaultUncaughtExceptionHandler { t, e ->
            runCatching { f.writeText("${t.name}\n${e.stackTraceToString().take(4000)}") }
            previous?.uncaughtException(t, e)
        }
    }

    fun take(ctx: Context): String? = runCatching { file(ctx).takeIf { it.exists() }?.readText()?.also { file(ctx).delete() } }.getOrNull()
}
