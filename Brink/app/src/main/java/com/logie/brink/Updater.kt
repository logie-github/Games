package com.logie.brink

import android.app.Activity
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.pm.PackageInstaller
import android.os.Build
import android.util.Log
import java.io.File
import java.net.HttpURLConnection
import java.net.URL
import kotlin.concurrent.thread

/**
 * Self-update from the rolling `brink-latest` GitHub release. On launch the build number in the release's
 * version.txt is compared with the installed versionCode; a newer APK is downloaded to the cache and handed to
 * the system package installer, which shows its own "Do you want to update this app?" dialog. Any failure (no
 * network, release being replaced, declined dialog) just leaves the installed build running.
 */
object Updater {
    private const val TAG = "BrinkUpdater"
    private const val BASE = "https://github.com/logie-github/Games/releases/download/brink-latest/"
    const val ACTION_STATUS = "com.logie.brink.UPDATE_STATUS"
    /** One check per process, so declining the dialog is not followed by another one on the next resume. */
    @Volatile private var checked = false

    fun check(activity: Activity) {
        if (checked) return
        checked = true
        val app = activity.applicationContext
        thread(name = "brink-update", isDaemon = true) {
            try {
                val installed = installedVersion(app)
                val latest = String(open(BASE + "version.txt").use { it.inputStream.readBytes() }).trim().toLong()
                Log.i(TAG, "installed $installed, latest $latest")
                if (latest <= installed) { cacheDir(app).deleteRecursively(); return@thread }
                val apk = download(app, latest)
                val info = app.packageManager.getPackageArchiveInfo(apk.path, 0)
                if (info == null || info.packageName != app.packageName || versionOf(info) <= installed) { apk.delete(); return@thread }
                install(app, apk)
            } catch (e: Exception) {
                Log.w(TAG, "update check failed", e)
            }
        }
    }

    private fun installedVersion(c: Context) = versionOf(c.packageManager.getPackageInfo(c.packageName, 0))

    @Suppress("DEPRECATION")
    private fun versionOf(p: android.content.pm.PackageInfo): Long =
        if (Build.VERSION.SDK_INT >= 28) p.longVersionCode else p.versionCode.toLong()

    private fun cacheDir(c: Context) = File(c.cacheDir, "update")

    private class Response(val conn: HttpURLConnection) : AutoCloseable {
        val inputStream get() = conn.inputStream
        override fun close() = conn.disconnect()
    }

    private fun open(url: String): Response {
        val conn = URL(url).openConnection() as HttpURLConnection
        conn.connectTimeout = 10_000; conn.readTimeout = 30_000
        conn.instanceFollowRedirects = true
        val code = conn.responseCode
        if (code != 200) { conn.disconnect(); throw java.io.IOException("HTTP $code for $url") }
        return Response(conn)
    }

    /** Downloads the APK for [version], reusing a finished download from an earlier launch. */
    private fun download(c: Context, version: Long): File {
        val dir = cacheDir(c).apply { mkdirs() }
        val apk = File(dir, "brink-$version.apk")
        if (apk.exists()) return apk
        dir.listFiles()?.forEach { it.delete() }
        val part = File(dir, "brink-$version.part")
        open(BASE + "brink.apk").use { r -> part.outputStream().use { r.inputStream.copyTo(it, 1 shl 16) } }
        if (!part.renameTo(apk)) throw java.io.IOException("could not move the download into place")
        return apk
    }

    /** Stages the APK in a package-installer session; the system then asks the user to confirm. */
    private fun install(c: Context, apk: File) {
        val installer = c.packageManager.packageInstaller
        val params = PackageInstaller.SessionParams(PackageInstaller.SessionParams.MODE_FULL_INSTALL)
        params.setAppPackageName(c.packageName)
        params.setSize(apk.length())
        val id = installer.createSession(params)
        installer.openSession(id).use { session ->
            session.openWrite("brink.apk", 0, apk.length()).use { out ->
                apk.inputStream().use { it.copyTo(out, 1 shl 16) }
                session.fsync(out)
            }
            val flags = PendingIntent.FLAG_UPDATE_CURRENT or (if (Build.VERSION.SDK_INT >= 31) PendingIntent.FLAG_MUTABLE else 0)
            val status = Intent(c, UpdateReceiver::class.java).setAction(ACTION_STATUS)
            session.commit(PendingIntent.getBroadcast(c, id, status, flags).intentSender)
        }
    }
}

/** Receives the installer session's progress; opens the system confirmation dialog when it is wanted. */
class UpdateReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val status = intent.getIntExtra(PackageInstaller.EXTRA_STATUS, PackageInstaller.STATUS_FAILURE)
        if (status == PackageInstaller.STATUS_PENDING_USER_ACTION) {
            @Suppress("DEPRECATION")
            val confirm = intent.getParcelableExtra<Intent>(Intent.EXTRA_INTENT) ?: return
            try { context.startActivity(confirm.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }
            catch (e: Exception) { Log.w("BrinkUpdater", "could not open the install dialog", e) }
        } else {
            Log.i("BrinkUpdater", "install status $status: ${intent.getStringExtra(PackageInstaller.EXTRA_STATUS_MESSAGE)}")
        }
    }
}
