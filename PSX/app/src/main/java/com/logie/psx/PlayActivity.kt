package com.logie.psx

import android.app.AlertDialog
import android.os.Bundle
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import com.github.stenzek.duckstation.AndroidHostInterface
import com.github.stenzek.duckstation.EmulationActivity

/**
 * DuckStation's emulation screen plus the gesture layer.
 * Touches on the on-screen pad go to the pad; touches anywhere else are gestures.
 */
class PlayActivity : EmulationActivity() {
    private val prefs by lazy { getSharedPreferences("play", MODE_PRIVATE) }
    private var gestures: GestureView? = null

    private val names = mapOf(
        GestureView.CROSS to "Cross", GestureView.CIRCLE to "Circle", GestureView.SQUARE to "Square", GestureView.TRIANGLE to "Triangle",
        GestureView.UP to "Up", GestureView.DOWN to "Down", GestureView.LEFT to "Left", GestureView.RIGHT to "Right",
        GestureView.L1 to "L1", GestureView.R1 to "R1", GestureView.L2 to "L2", GestureView.R2 to "R2",
        GestureView.START to "Start", GestureView.SELECT to "Select")
    private val choices = listOf(GestureView.CROSS, GestureView.CIRCLE, GestureView.SQUARE, GestureView.TRIANGLE,
        GestureView.L1, GestureView.R1, GestureView.L2, GestureView.R2, GestureView.START, GestureView.SELECT, 0)
    private val rows = listOf(
        Triple("Tap", "g_tap", GestureView.CROSS), Triple("Hold", "g_hold", GestureView.CIRCLE),
        Triple("Double tap", "g_double", GestureView.SQUARE), Triple("Tap, then hold", "g_taphold", GestureView.TRIANGLE))

    private fun key(pref: String, def: Int) = prefs.getInt(pref, def).let { if (it in choices) it else def }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        if (isFinishing) return
        val g = GestureView(this)
        g.onKey = { k, down -> press(k, down) }
        g.passThrough = { x, y -> onPad(x, y) }
        addContentView(g, FrameLayout.LayoutParams(-1, -1))
        gestures = g
        applyGestures()
    }

    private fun applyGestures() {
        val g = gestures ?: return
        g.visibility = if (prefs.getBoolean("gestures", true)) View.VISIBLE else View.GONE
        g.tapKey = key("g_tap", GestureView.CROSS); g.holdKey = key("g_hold", GestureView.CIRCLE)
        g.doubleKey = key("g_double", GestureView.SQUARE); g.tapHoldKey = key("g_taphold", GestureView.TRIANGLE)
        g.swipeDpad = prefs.getBoolean("g_swipe", true)
    }

    private fun press(k: Int, down: Boolean) {
        val name = names[k] ?: return
        if (!AndroidHostInterface.hasInstance()) return
        val type = androidx.preference.PreferenceManager.getDefaultSharedPreferences(this).getString("Controller1/Type", "DigitalController") ?: "DigitalController"
        val code = AndroidHostInterface.getControllerButtonCode(type, name)
        if (code >= 0) AndroidHostInterface.getInstance().setControllerButtonState(0, code, down)
    }

    /** True when the point is on a visible control of DuckStation's touch pad. */
    private fun onPad(x: Float, y: Float): Boolean {
        val pad = mTouchscreenController ?: return false
        val loc = IntArray(2)
        fun hit(v: View): Boolean {
            if (v.visibility != View.VISIBLE) return false
            if (v is ViewGroup) { for (i in 0 until v.childCount) if (hit(v.getChildAt(i))) return true; return false }
            if (v.width == 0 || v.height == 0 || !v.javaClass.simpleName.startsWith("TouchscreenController")) return false
            v.getLocationOnScreen(loc)
            return x >= loc[0] && x <= loc[0] + v.width && y >= loc[1] && y <= loc[1] + v.height
        }
        return hit(pad)
    }

    override fun onGesturesClicked() {
        val on = prefs.getBoolean("gestures", true)
        val items = ArrayList<String>()
        items.add("Gestures: " + if (on) "On" else "Off")
        for ((label, pref, def) in rows) items.add("$label: " + (names[key(pref, def)] ?: "Nothing"))
        items.add("Swipe: " + if (prefs.getBoolean("g_swipe", true)) "D-pad" else "Off")
        AlertDialog.Builder(this).setTitle("Gestures")
            .setItems(items.toTypedArray()) { _, i ->
                when (i) {
                    0 -> prefs.edit().putBoolean("gestures", !on).apply()
                    in 1..rows.size -> { val (_, pref, def) = rows[i - 1]; prefs.edit().putInt(pref, choices[(choices.indexOf(key(pref, def)) + 1) % choices.size]).apply() }
                    else -> prefs.edit().putBoolean("g_swipe", !prefs.getBoolean("g_swipe", true)).apply()
                }
                applyGestures()
                onGesturesClicked()
            }
            .setPositiveButton("Done") { _, _ -> resumeFromMenu() }
            .setOnCancelListener { resumeFromMenu() }
            .show()
    }
}
