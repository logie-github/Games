package com.logie.psx

import android.app.Application

class PsxApp : Application() {
    override fun onCreate() {
        super.onCreate()
        CrashLog.install(this)
        // First-run defaults for DuckStation. Everything stays changeable in its settings screen.
        val p = androidx.preference.PreferenceManager.getDefaultSharedPreferences(this)
        if (!p.contains("GPU/ResolutionScale")) p.edit().putString("GPU/ResolutionScale", "4").apply()
    }
}
