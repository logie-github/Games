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
            runCatching { f.writeText(report(t, e)) }
            previous?.uncaughtException(t, e)
        }
    }

    /** Root cause first, then every exception in the chain with its first frames. */
    fun report(t: Thread, e: Throwable): String {
        val chain = generateSequence(e) { it.cause }.toList()
        val sb = StringBuilder("Build ${BuildConfig.VERSION_NAME}\nThread: ${t.name}\nROOT CAUSE: ${chain.last()}\n")
        chain.last().stackTrace.take(12).forEach { sb.append("    at $it\n") }
        sb.append("\nFull chain:\n")
        chain.forEachIndexed { i, c ->
            sb.append(if (i == 0) "" else "Caused by: ").append(c.toString()).append('\n')
            val mine = c.stackTrace.filter { it.className.startsWith("com.logie") || it.className.startsWith("com.swordfish") }
            (c.stackTrace.take(4) + mine.take(8)).distinct().forEach { sb.append("    at $it\n") }
        }
        return sb.toString().take(6000)
    }

    fun take(ctx: Context): String? = runCatching { file(ctx).takeIf { it.exists() }?.readText()?.also { file(ctx).delete() } }.getOrNull()
}
