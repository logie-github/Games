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

class MainActivity : Activity() {
    private lateinit var shelf: ShelfView
    private lateinit var info: LinearLayout
    private lateinit var infoText: TextView
    private lateinit var infoButton: Button
    private lateinit var biosNote: TextView

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val root = FrameLayout(this).apply { setBackgroundColor(Color.BLACK) }
        shelf = ShelfView(this).apply {
            onLaunch = { g -> startGame(g) }
        }
        root.addView(shelf, FrameLayout.LayoutParams(-1, -1))

        infoText = TextView(this).apply { setTextColor(0xFFE8EAEE.toInt()); textSize = 16f; gravity = Gravity.CENTER }
        infoButton = Button(this)
        info = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL; gravity = Gravity.CENTER; setPadding(48, 48, 48, 48)
            addView(infoText); addView(infoButton)
        }
        root.addView(info, FrameLayout.LayoutParams(-1, -1))

        biosNote = TextView(this).apply {
            setTextColor(0xFFFFB86B.toInt()); textSize = 13f; setPadding(32, 24, 32, 0)
            text = "No BIOS found. Copy a PS1 BIOS image (for example scph5501.bin) into ${Paths.bios.path}"
            visibility = View.GONE
        }
        root.addView(biosNote, FrameLayout.LayoutParams(-1, -2, Gravity.TOP))
        setContentView(root)
    }

    override fun onResume() {
        super.onResume()
        Ui.immersive(this)
        shelf.reset()
        refresh()
    }

    private fun refresh() {
        if (!Ui.hasStorageAccess(this)) {
            showInfo("PSX keeps discs, saves and states in ${Paths.root.path}.\nFile access is needed to read them.", "Allow file access") { Ui.requestStorageAccess(this) }
            return
        }
        Paths.ensure()
        val games = GameScanner.scan()
        shelf.setGames(games)
        biosNote.visibility = if (Paths.hasBios()) View.GONE else View.VISIBLE
        if (games.isEmpty()) {
            showInfo("No discs found.\nCopy .cue/.bin, .chd, .iso or .pbp files into\n${Paths.games.path}", "Rescan") { refresh() }
        } else {
            info.visibility = View.GONE
        }
    }

    private fun showInfo(msg: String, button: String, action: () -> Unit) {
        infoText.text = msg
        infoButton.text = button
        infoButton.setOnClickListener { action() }
        info.visibility = View.VISIBLE
    }

    private fun startGame(g: Game) {
        startActivity(Intent(this, GameActivity::class.java)
            .putExtra(GameActivity.EXTRA_PATH, g.file.path)
            .putExtra(GameActivity.EXTRA_TITLE, g.title)
            .putExtra(GameActivity.EXTRA_KEY, g.key)
            .putExtra(GameActivity.EXTRA_COLOR, g.color)
            .putExtra(GameActivity.EXTRA_COVER, g.coverFile?.path))
        @Suppress("DEPRECATION") overridePendingTransition(0, 0)
    }
}
