package com.logie.psx

import android.app.Application

class PsxApp : Application() {
    override fun onCreate() {
        super.onCreate()
        CrashLog.install(this)
    }
}
