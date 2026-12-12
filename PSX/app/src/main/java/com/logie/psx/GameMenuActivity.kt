package com.logie.psx

import android.app.Activity
import android.content.Context
import android.content.Intent
import android.graphics.Color
import android.graphics.Typeface
import android.os.Bundle
import android.view.Gravity
import android.view.InputDevice
import android.view.View
import android.widget.Button
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import java.io.File
import kotlin.math.min

/**
 * Pause menu. A separate translucent activity in the game process, so opening it pauses the game
 * through the normal activity lifecycle. Settings are written to the same prefs the game reads;
 * state saves, state loads, disc changes and eject are returned to the game as a result.
 */
class GameMenuActivity : Activity() {
    companion object {
        const val EXTRA_DISCS = "discs"
        const val EXTRA_DISC = "disc"
        const val EXTRA_CORE = "core"
        const val RESULT_ACTION = "action"
        const val RESULT_SLOT = "slot"
        const val RESULT_DISC = "disc"
    }

    private val prefs by lazy { getSharedPreferences("play", Context.MODE_PRIVATE) }
    private var gameKey = "game"
    private var chosenDisc = -1

    private fun dp(v: Int) = (v * resources.displayMetrics.density).toInt()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        Paths.init(this)
        gameKey = intent.getStringExtra(GameActivity.EXTRA_KEY) ?: "game"
        val discs = intent.getIntExtra(EXTRA_DISCS, 0)
        val disc = intent.getIntExtra(EXTRA_DISC, 0)

        val padDefault = InputDevice.getDeviceIds().none {
            val d = InputDevice.getDevice(it)
            d != null && !d.isVirtual && (d.sources and InputDevice.SOURCE_GAMEPAD) == InputDevice.SOURCE_GAMEPAD
        }
        val panel = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(0xEE14161B.toInt())
            setPadding(dp(20), dp(14), dp(20), dp(14))
        }
        panel.addView(TextView(this).apply {
            text = intent.getStringExtra(GameActivity.EXTRA_TITLE); setTextColor(Color.WHITE); textSize = 18f; typeface = Typeface.DEFAULT_BOLD
        })
        // The running game keeps its core; a changed core is used the next time a disc is started.
        val running = intent.getStringExtra(EXTRA_CORE) ?: "pcsx"
        val res = GameActivity.resolutions(running)
        panel.addView(chips("Resolution", res.map { "${it}x" }, res.indexOf(prefs.getInt(GameActivity.resPref(running), GameActivity.resDefault(running)))) { i ->
            prefs.edit().putInt(GameActivity.resPref(running), res[i]).apply()
        })
        panel.addView(chips("Core (next start)", listOf("Standard", "High-res 8x"), if (prefs.getString("core", "pcsx") == "swan") 1 else 0) { i ->
            prefs.edit().putString("core", if (i == 1) "swan" else "pcsx").apply()
        })
        val spd = GameActivity.SPEEDS
        panel.addView(chips("Speed", spd.map { "${it}x" }, spd.indexOf(prefs.getInt("speed", 1))) { i -> prefs.edit().putInt("speed", spd[i]).apply() })
        if (discs > 1) panel.addView(chips("Disc", (1..discs).map { "$it" }, disc.coerceIn(0, discs - 1)) { i -> chosenDisc = i })
        panel.addView(chips("Gestures", listOf("On", "Off"), if (prefs.getBoolean("gestures", true)) 0 else 1) { i -> prefs.edit().putBoolean("gestures", i == 0).apply() })
        panel.addView(TextView(this).apply { text = "Gesture buttons (tap a row to change)"; setTextColor(0xFFB0B6C2.toInt()); textSize = 13f; setPadding(0, dp(12), 0, 0) })
        for ((label, key, def) in GameActivity.GESTURES) {
            panel.addView(cycleRow(label, GameActivity.BUTTONS.map { it.first }, GameActivity.BUTTONS.indexOfFirst { it.second == prefs.getInt(key, def) }.coerceAtLeast(0)) { i ->
                prefs.edit().putInt(key, GameActivity.BUTTONS[i].second).apply()
            })
        }
        panel.addView(cycleRow("Swipe", listOf("D-pad", "Nothing"), if (prefs.getBoolean("g_swipe", true)) 0 else 1) { i -> prefs.edit().putBoolean("g_swipe", i == 0).apply() })
        panel.addView(chips("Touch pad", listOf("On", "Off"), if (prefs.getBoolean("pad", padDefault)) 0 else 1) { i -> prefs.edit().putBoolean("pad", i == 0).apply() })
        panel.addView(slots("Save state", false))
        panel.addView(slots("Load state", true))
        panel.addView(LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            setPadding(0, dp(10), 0, 0)
            addView(button("Resume") { done(null, null) })
            addView(button("Eject disc") { done("eject", null) })
        })

        val scroll = ScrollView(this).apply { addView(panel) }
        setContentView(FrameLayout(this).apply {
            setBackgroundColor(0x99000000.toInt())
            setOnClickListener { done(null, null) }
            addView(scroll, FrameLayout.LayoutParams(min(dp(520), resources.displayMetrics.widthPixels - dp(24)), -2, Gravity.CENTER))
        })
    }

    private fun done(action: String?, slot: String?) {
        setResult(RESULT_OK, Intent().apply {
            action?.let { putExtra(RESULT_ACTION, it) }
            slot?.let { putExtra(RESULT_SLOT, it) }
            if (chosenDisc >= 0) putExtra(RESULT_DISC, chosenDisc)
        })
        finish()
        @Suppress("DEPRECATION") overridePendingTransition(0, 0)
    }

    @Deprecated("Deprecated in Java")
    override fun onBackPressed() = done(null, null)

    private fun button(label: String, enabled: Boolean = true, onClick: () -> Unit) = Button(this).apply {
        text = label; isEnabled = enabled; setOnClickListener { onClick() }
        layoutParams = LinearLayout.LayoutParams(0, -2, 1f).apply { setMargins(dp(3), 0, dp(3), 0) }
        minHeight = dp(40); minimumHeight = dp(40)
    }

    private fun rowOf(label: String): LinearLayout = LinearLayout(this).apply {
        orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL
        setPadding(0, dp(8), 0, 0)
        addView(TextView(context).apply { text = label; setTextColor(0xFFB0B6C2.toInt()); textSize = 14f; layoutParams = LinearLayout.LayoutParams(dp(110), -2) })
    }

    /** One button that steps through [options] each time it is tapped. */
    private fun cycleRow(label: String, options: List<String>, start: Int, onPick: (Int) -> Unit): View {
        val row = rowOf(label)
        var i = start
        row.addView(button(options[i]) {}.also { b ->
            b.setOnClickListener { i = (i + 1) % options.size; b.text = options[i]; onPick(i) }
        })
        return row
    }

    private fun chips(label: String, options: List<String>, selected: Int, onPick: (Int) -> Unit): View {
        val row = rowOf(label)
        val bs = ArrayList<Button>()
        options.forEachIndexed { i, o ->
            bs.add(button(o) {
                bs.forEachIndexed { j, b -> b.alpha = if (j == i) 1f else 0.45f }
                onPick(i)
            }.also { it.alpha = if (i == selected) 1f else 0.45f })
            row.addView(bs.last())
        }
        return row
    }

    private fun slots(label: String, load: Boolean): View {
        val row = rowOf(label)
        val names = GameActivity.SLOTS.map { it.toString() } + if (load) listOf("auto") else emptyList()
        for (n in names) {
            row.addView(button(if (n == "auto") "Auto" else n, enabled = !load || File(Paths.states, "$gameKey.$n.state").exists()) {
                done(if (load) "load" else "save", n)
            })
        }
        return row
    }

    override fun onWindowFocusChanged(hasFocus: Boolean) {
        super.onWindowFocusChanged(hasFocus)
        if (hasFocus) Ui.immersive(this)
    }
}
