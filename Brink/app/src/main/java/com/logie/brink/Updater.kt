package com.logie.brink

import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.pm.PackageInstaller
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.util.Log
import java.io.File
import java.net.HttpURLConnection
import java.net.URL
import kotlin.concurrent.thread

/**
 * Self-update from the rolling `brink-latest` GitHub release, step by step and in view: the build number in the
 * release's version.txt is compared with the installed versionCode; a newer one is announced ([Phase.AVAILABLE],
 * with the release notes from notes.txt), downloaded on request with a progress figure, and then handed to the
 * system package installer, which asks "Do you want to update this app?". [UpdateOverlay] draws it all. Failures
 * (no network, release being replaced, declined dialog) leave the installed build running and are reported.
 */
object Updater {
    private const val TAG = "BrinkUpdater"
    private const val BASE = "https://github.com/logie-github/Games/releases/download/brink-latest/"
    const val ACTION_STATUS = "com.logie.brink.UPDATE_STATUS"
    /** How soon a returning player triggers another look at the release. */
    private const val RECHECK_MS = 15 * 60 * 1000L

    enum class Phase { IDLE, CHECKING, UP_TO_DATE, AVAILABLE, DOWNLOADING, READY, INSTALLING, FAILED }

    class State(val phase: Phase = Phase.IDLE, val installed: Long = 0, val latest: Long = 0, val received: Long = 0, val total: Long = 0,
                val notes: List<String> = emptyList(), val error: String? = null) {
        val progress get() = if (total > 0) (received.toFloat() / total).coerceIn(0f, 1f) else 0f
        /** An update is known about and the player has something to do about it. */
        val pending get() = phase == Phase.AVAILABLE || phase == Phase.DOWNLOADING || phase == Phase.READY || phase == Phase.INSTALLING || phase == Phase.FAILED
        fun with(phase: Phase = this.phase, received: Long = this.received, total: Long = this.total, error: String? = null) =
            State(phase, installed, latest, received, total, notes, error)
    }

    @Volatile var state = State()
        private set
    /** Told of every change, on the main thread. */
    @Volatile var listener: ((State) -> Unit)? = null
    private val main = Handler(Looper.getMainLooper())
    private var lastCheck = 0L

    private fun set(s: State) { state = s; main.post { listener?.invoke(s) } }

    /** Looks at the release (at most every quarter hour unless [force]d) and announces a newer build. */
    fun check(context: Context, force: Boolean = false) {
        synchronized(this) {
            if (state.phase == Phase.CHECKING || state.phase == Phase.DOWNLOADING || state.phase == Phase.INSTALLING) return
            val now = SystemClock.elapsedRealtime()
            if (!force && lastCheck != 0L && now - lastCheck < RECHECK_MS) return
            lastCheck = now
        }
        val app = context.applicationContext
        val installed = installedVersion(app)
        val before = state
        set(State(Phase.CHECKING, installed))
        thread(name = "brink-update-check", isDaemon = true) {
            try {
                val latest = String(open(BASE + "version.txt").use { it.inputStream.readBytes() }).trim().toLong()
                Log.i(TAG, "installed $installed, latest $latest")
                if (latest <= installed) { cacheDir(app).deleteRecursively(); set(State(Phase.UP_TO_DATE, installed, latest)); return@thread }
                val notes = try {
                    String(open(BASE + "notes.txt").use { it.inputStream.readBytes() }).lines().map { it.trim() }.filter { it.isNotEmpty() }.take(6)
                } catch (e: Exception) { emptyList() }
                val apk = File(cacheDir(app), "brink-$latest.apk")
                val have = apk.exists() && valid(app, apk, installed)
                set(State(if (have) Phase.READY else Phase.AVAILABLE, installed, latest, notes = notes))
            } catch (e: Exception) {
                // No network or no release right now: say nothing, and keep whatever was already known.
                Log.w(TAG, "update check failed", e)
                set(if (before.pending) before else State(Phase.IDLE, installed))
            }
        }
    }

    /** Downloads the announced build, reporting progress. */
    fun download(context: Context) {
        val s = state
        if (s.phase != Phase.AVAILABLE && s.phase != Phase.FAILED) return
        val app = context.applicationContext
        set(s.with(Phase.DOWNLOADING, 0L, 0L))
        thread(name = "brink-update-download", isDaemon = true) {
            try {
                val dir = cacheDir(app).apply { mkdirs() }
                val apk = File(dir, "brink-${s.latest}.apk")
                dir.listFiles()?.filter { it != apk }?.forEach { it.delete() }
                val part = File(dir, "brink-${s.latest}.part")
                open(BASE + "brink.apk").use { r ->
                    val total = r.conn.contentLengthLong
                    var got = 0L; var reported = 0L
                    r.inputStream.use { input ->
                        part.outputStream().use { out ->
                            val buf = ByteArray(1 shl 16)
                            while (true) {
                                val n = input.read(buf); if (n < 0) break
                                out.write(buf, 0, n); got += n
                                val now = SystemClock.elapsedRealtime()
                                if (now - reported > 100) { reported = now; set(state.with(Phase.DOWNLOADING, got, total)) }
                            }
                        }
                    }
                }
                if (!part.renameTo(apk)) throw java.io.IOException("could not move the download into place")
                if (!valid(app, apk, s.installed)) { apk.delete(); throw java.io.IOException("the download is not a newer build of this game") }
                set(state.with(Phase.READY))
            } catch (e: Exception) {
                Log.w(TAG, "download failed", e)
                set(state.with(Phase.FAILED, error = "The download did not finish: ${e.message ?: e.javaClass.simpleName}"))
            }
        }
    }

    /** Hands the downloaded build to the system installer, which shows its own confirmation. */
    fun install(context: Context) {
        val s = state
        if (s.phase != Phase.READY) return
        val app = context.applicationContext
        set(s.with(Phase.INSTALLING))
        thread(name = "brink-update-install", isDaemon = true) {
            try { install(app, File(cacheDir(app), "brink-${s.latest}.apk")) }
            catch (e: Exception) { Log.w(TAG, "install failed", e); set(state.with(Phase.FAILED, error = "Could not start the install: ${e.message ?: e.javaClass.simpleName}")) }
        }
    }

    /** After a failure: try the step that failed again. */
    fun retry(context: Context) {
        val s = state
        when {
            s.latest > s.installed && File(cacheDir(context), "brink-${s.latest}.apk").exists() -> { set(s.with(Phase.READY)); install(context) }
            s.latest > s.installed -> download(context)
            else -> check(context, force = true)
        }
    }

    /** The installer was dismissed without installing. */
    internal fun declined() { set(state.with(Phase.READY, error = "The install was cancelled.")) }
    internal fun failed(message: String?) { set(state.with(Phase.FAILED, error = message ?: "The installer refused the update.")) }

    private fun valid(c: Context, apk: File, installed: Long): Boolean {
        val info = c.packageManager.getPackageArchiveInfo(apk.path, 0) ?: return false
        return info.packageName == c.packageName && versionOf(info) > installed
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
        val message = intent.getStringExtra(PackageInstaller.EXTRA_STATUS_MESSAGE)
        when (status) {
            PackageInstaller.STATUS_PENDING_USER_ACTION -> {
                @Suppress("DEPRECATION")
                val confirm = intent.getParcelableExtra<Intent>(Intent.EXTRA_INTENT) ?: return
                try { context.startActivity(confirm.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }
                catch (e: Exception) { Log.w("BrinkUpdater", "could not open the install dialog", e); Updater.failed("Could not open the install dialog.") }
            }
            PackageInstaller.STATUS_SUCCESS -> Log.i("BrinkUpdater", "installed")      // the app is replaced and restarts
            PackageInstaller.STATUS_FAILURE_ABORTED -> Updater.declined()
            else -> { Log.i("BrinkUpdater", "install status $status: $message"); Updater.failed(message) }
        }
    }
}
