package com.logie.psx

import java.io.File

/** Writes uncaught Java exceptions to last-crash.txt so the shelf can show what went wrong. */
object CrashLog {
    private val file get() = File(Paths.root, "last-crash.txt")

    fun install() {
        val previous = Thread.getDefaultUncaughtExceptionHandler()
        Thread.setDefaultUncaughtExceptionHandler { t, e ->
            runCatching { file.writeText("${android.os.Process.myPid()} ${t.name}\n${e.stackTraceToString().take(4000)}") }
            previous?.uncaughtException(t, e)
        }
    }

    fun take(): String? = runCatching { file.takeIf { it.exists() }?.readText()?.also { file.delete() } }.getOrNull()
}
