package com.logie.psx

import android.app.Activity
import android.content.Intent
import android.graphics.Color
import android.os.Bundle
import android.view.Gravity
import android.view.View
import android.widget.Button
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast

class MainActivity : Activity() {
    private lateinit var shelf: ShelfView
    private lateinit var info: LinearLayout
    private lateinit var infoText: TextView
    private lateinit var status: TextView
    private lateinit var accessBtn: Button
    private val PICK = 1
    private val PICK_DIR = 2

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        Paths.init(this)
        val root = FrameLayout(this).apply { setBackgroundColor(Color.BLACK) }
        shelf = ShelfView(this).apply {
            onLaunch = { g -> startGame(g) }
        }
        root.addView(shelf, FrameLayout.LayoutParams(-1, -1))

        infoText = TextView(this).apply { setTextColor(0xFFE8EAEE.toInt()); textSize = 17f; gravity = Gravity.CENTER; setPadding(0, 0, 0, 32) }
        info = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL; gravity = Gravity.BOTTOM or Gravity.CENTER_HORIZONTAL; setPadding(48, 48, 48, 150)
            addView(infoText)
            addView(Button(context).apply { text = "Add files"; setOnClickListener { pick() } })
            addView(Button(context).apply { text = "Add folder"; setOnClickListener { pickDir() } })
        }
        root.addView(info, FrameLayout.LayoutParams(-1, -1))

        root.addView(LinearLayout(this).apply {
            addView(Button(context).apply { text = "+ Files"; setOnClickListener { pick() } })
            addView(Button(context).apply { text = "+ Folder"; setOnClickListener { pickDir() } })
            accessBtn = Button(context).apply { text = "Use roms/ps1"; setOnClickListener { Ui.requestStorageAccess(this@MainActivity) } }
            addView(accessBtn)
        }, FrameLayout.LayoutParams(-2, -2, Gravity.TOP or Gravity.START).apply { setMargins(16, 16, 16, 16) })

        status = TextView(this).apply {
            setTextColor(Color.WHITE); setBackgroundColor(0xDD000000.toInt()); gravity = Gravity.CENTER
            textSize = 16f; visibility = View.GONE
        }
        root.addView(status, FrameLayout.LayoutParams(-1, -1))
        setContentView(root)
    }

    private fun reportLastCrash() {
        val java = CrashLog.take(this)
        var native: String? = null
        if (android.os.Build.VERSION.SDK_INT >= 30) {
            val prefs = getSharedPreferences("ui", MODE_PRIVATE)
            val seen = prefs.getLong("exit_seen", 0L)
            val am = getSystemService(android.app.ActivityManager::class.java)
            val e = am.getHistoricalProcessExitReasons(packageName, 0, 10).firstOrNull {
                it.processName.endsWith(":game") && it.timestamp > seen &&
                    (it.reason == android.app.ApplicationExitInfo.REASON_CRASH_NATIVE || it.reason == android.app.ApplicationExitInfo.REASON_CRASH ||
                        it.reason == android.app.ApplicationExitInfo.REASON_ANR || it.reason == android.app.ApplicationExitInfo.REASON_INITIALIZATION_FAILURE)
            }
            if (e != null) {
                prefs.edit().putLong("exit_seen", e.timestamp).apply()
                native = "Game process ended: reason ${e.reason}, status ${e.status}. ${e.description ?: ""}"
            }
        }
        val text = listOfNotNull(java, native).joinToString("\n\n")
        if (text.isNotEmpty()) {
            val body = TextView(this).apply {
                this.text = text; textSize = 11f; typeface = android.graphics.Typeface.MONOSPACE
                setTextIsSelectable(true); setPadding(40, 20, 40, 20)
            }
            android.app.AlertDialog.Builder(this).setTitle("The last game stopped unexpectedly")
                .setView(android.widget.ScrollView(this).apply { addView(body) })
                .setPositiveButton("OK", null)
                .setNeutralButton("Copy") { _, _ ->
                    getSystemService(android.content.ClipboardManager::class.java)
                        .setPrimaryClip(android.content.ClipData.newPlainText("PSX crash report", text))
                    Toast.makeText(this, "Copied", Toast.LENGTH_SHORT).show()
                }.show()
        }
    }

    override fun onResume() {
        super.onResume()
        reportLastCrash()
        shelf.reset()
        refresh()
    }

    private var unpacking = false

    private fun refresh() {
        // Zips found in the library (copied in by hand, or left from an older version) unpack themselves.
        if (Ui.hasStorageAccess(this)) Paths.shared.mkdirs()
        accessBtn.visibility = if (Ui.hasStorageAccess(this)) View.GONE else View.VISIBLE
        if (unpacking) return
        if (Importer.pendingZips().isNotEmpty()) {
            unpacking = true
            status.visibility = View.VISIBLE; status.text = "Unpacking…"
            Thread {
                Importer.extractLocalZips(this) { name, pct -> runOnUiThread { status.text = "Unpacking\n$name\n$pct%" } }
                runOnUiThread { unpacking = false; status.visibility = View.GONE; showShelf() }
            }.start()
            return
        }
        showShelf()
    }

    private fun showShelf() {
        Importer.adoptSharedBios()
        val games = GameScanner.scan()
        shelf.setGames(games)
        val needBios = !Paths.hasBios()
        info.visibility = if (games.isEmpty() || needBios) View.VISIBLE else View.GONE
        infoText.text = when {
            needBios && games.isEmpty() -> "Tap Add files and choose your BIOS and game, or allow file access and drop zips and discs into roms/ps1."
            needBios -> "Add your BIOS file to start playing."
            else -> "Add a game: for .cue discs choose the .cue and its .bin files together."
        }
        // With games present and a BIOS, the shelf shows; the overlay only blocks when something is missing.
        if (!needBios && games.isNotEmpty()) info.visibility = View.GONE
        info.isClickable = info.visibility == View.VISIBLE && games.isEmpty()
    }

    private fun pick() {
        startActivityForResult(Intent(Intent.ACTION_OPEN_DOCUMENT).apply {
            addCategory(Intent.CATEGORY_OPENABLE); type = "*/*"
            putExtra(Intent.EXTRA_ALLOW_MULTIPLE, true)
        }, PICK)
    }

    private fun pickDir() = startActivityForResult(Intent(Intent.ACTION_OPEN_DOCUMENT_TREE), PICK_DIR)

    @Deprecated("Deprecated in Java")
    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        super.onActivityResult(requestCode, resultCode, data)
        if ((requestCode != PICK && requestCode != PICK_DIR) || resultCode != RESULT_OK || data == null) return
        status.visibility = View.VISIBLE
        status.text = "Reading…"
        Thread {
            val items = if (requestCode == PICK_DIR) Importer.itemsOfTree(this, data.data!!) else Importer.itemsOf(this, buildList {
                data.data?.let { add(it) }
                data.clipData?.let { for (i in 0 until it.itemCount) add(it.getItemAt(i).uri) }
            }.distinct())
            val result = Importer.import(this, items) { name, pct -> runOnUiThread { status.text = "Importing\n$name\n$pct%" } }
            runOnUiThread {
                status.visibility = View.GONE
                Toast.makeText(this, result.ifEmpty { "Nothing imported" }, Toast.LENGTH_LONG).show()
                refresh()
            }
        }.start()
    }

    private fun startGame(g: Game) {
        if (!Paths.hasBios()) { Toast.makeText(this, "Add your BIOS first", Toast.LENGTH_LONG).show(); shelf.reset(); return }
        startActivity(Intent(this, GameActivity::class.java)
            .putExtra(GameActivity.EXTRA_PATH, g.file.path)
            .putExtra(GameActivity.EXTRA_TITLE, g.title)
            .putExtra(GameActivity.EXTRA_KEY, g.key)
            .putExtra(GameActivity.EXTRA_COLOR, g.color)
            .putExtra(GameActivity.EXTRA_COVER, g.coverFile?.path))
        @Suppress("DEPRECATION") overridePendingTransition(0, 0)
    }

    override fun onWindowFocusChanged(hasFocus: Boolean) {
        super.onWindowFocusChanged(hasFocus)
        if (hasFocus) Ui.immersive(this)
    }
}
