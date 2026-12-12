package com.logie.psx

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Typeface
import android.hardware.input.InputManager
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.os.Process
import android.os.SystemClock
import android.view.Gravity
import android.view.InputDevice
import android.view.KeyEvent
import android.view.MotionEvent
import android.view.View
import android.view.WindowManager
import android.widget.Button
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.window.layout.FoldingFeature
import androidx.window.layout.WindowInfoTracker
import androidx.lifecycle.lifecycleScope
import com.swordfish.libretrodroid.GLRetroView
import com.swordfish.libretrodroid.GLRetroViewData
import com.swordfish.libretrodroid.Variable
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import java.io.File
import kotlin.math.min

/** Runs one disc. Lives in the ":game" process, which ends when the disc is ejected. */
class GameActivity : ComponentActivity() {
    companion object {
        const val EXTRA_PATH = "path"
        const val EXTRA_TITLE = "title"
        const val EXTRA_KEY = "key"
        const val EXTRA_COLOR = "color"
        const val EXTRA_COVER = "cover"

        private const val CORE = "libswanstation_libretro_android.so"
        private const val RES_KEY = "swanstation_GPU_ResolutionScale"
        val RESOLUTIONS = listOf(1, 2, 3, 4, 6, 8)
        val SPEEDS = listOf(1, 2, 3, 4, 8)
        private val SLOTS = listOf(1, 2, 3, 4)
        /** Buttons a gesture can be assigned to. 0 means "does nothing". */
        val BUTTONS = listOf(
            "Cross" to PadView.CROSS, "Circle" to PadView.CIRCLE, "Square" to PadView.SQUARE, "Triangle" to PadView.TRIANGLE,
            "L1" to KeyEvent.KEYCODE_BUTTON_L1, "R1" to KeyEvent.KEYCODE_BUTTON_R1,
            "L2" to KeyEvent.KEYCODE_BUTTON_L2, "R2" to KeyEvent.KEYCODE_BUTTON_R2,
            "Start" to KeyEvent.KEYCODE_BUTTON_START, "Select" to KeyEvent.KEYCODE_BUTTON_SELECT, "Nothing" to 0,
        )
        /** Gesture name, prefs key, default button. */
        val GESTURES = listOf(
            Triple("Tap", "g_tap", PadView.CROSS), Triple("Hold", "g_hold", PadView.CIRCLE),
            Triple("Double tap", "g_double", PadView.SQUARE), Triple("Tap, then hold", "g_taphold", PadView.TRIANGLE),
        )
    }

    private lateinit var retro: GLRetroView
    private lateinit var root: FrameLayout
    private lateinit var pad: PadView
    private lateinit var gestures: GestureView
    private var menu: View? = null
    private var gameKey = "game"
    private var firstFrame = false
    private var tabletop = false
    private var foldTop = 0
    private var foldBottom = 0

    private val prefs by lazy { getSharedPreferences("play", Context.MODE_PRIVATE) }
    private var resolution: Int get() = prefs.getInt("res", 4); set(v) { prefs.edit().putInt("res", v).apply() }
    private var speed: Int get() = prefs.getInt("speed", 1); set(v) { prefs.edit().putInt("speed", v).apply() }
    private var gesturesOn: Boolean get() = prefs.getBoolean("gestures", true); set(v) { prefs.edit().putBoolean("gestures", v).apply() }
    private fun gestureKey(pref: String, def: Int) = prefs.getInt(pref, def)
    private fun applyGestureMap() {
        gestures.tapKey = gestureKey("g_tap", PadView.CROSS); gestures.holdKey = gestureKey("g_hold", PadView.CIRCLE)
        gestures.doubleKey = gestureKey("g_double", PadView.SQUARE); gestures.tapHoldKey = gestureKey("g_taphold", PadView.TRIANGLE)
        gestures.swipeDpad = prefs.getBoolean("g_swipe", true)
    }
    private var padOn: Boolean get() = prefs.getBoolean("pad", !hasGamepad()); set(v) { prefs.edit().putBoolean("pad", v).apply() }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        Ui.immersive(this)
        // 60 fps content paces evenly on a 120 Hz panel.
        window.attributes = window.attributes.also { it.preferredRefreshRate = 120f }
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        Paths.init(this)

        val path = intent.getStringExtra(EXTRA_PATH) ?: run { finish(); return }
        val title = intent.getStringExtra(EXTRA_TITLE) ?: "PSX"
        val color = intent.getIntExtra(EXTRA_COLOR, Color.GRAY)
        gameKey = intent.getStringExtra(EXTRA_KEY) ?: "game"
        val cover = intent.getStringExtra(EXTRA_COVER)?.let { BitmapFactory.decodeFile(it) }

        val data = GLRetroViewData(this).apply {
            coreFilePath = "${applicationInfo.nativeLibraryDir}/$CORE"
            gameFilePath = path
            systemDirectory = Paths.bios.path
            savesDirectory = Paths.saves.path
            variables = arrayOf(
                Variable(RES_KEY, resolution.toString()),
                Variable("swanstation_BIOS_PatchFastBoot", "false"), // keep the BIOS start-up logo
            )
            preferLowLatencyAudio = true
        }
        retro = GLRetroView(this, data)
        retro.isFocusable = true
        lifecycle.addObserver(retro)
        retro.frameSpeed = speed

        pad = PadView(this).apply {
            visibility = if (padOn) View.VISIBLE else View.GONE
            onKey = { k, down ->
                retro.sendKeyEvent(if (down) KeyEvent.ACTION_DOWN else KeyEvent.ACTION_UP, k, 0)
            }
            onMenu = { showMenu() }
        }
                gestures = GestureView(this).apply {
            visibility = if (gesturesOn) View.VISIBLE else View.GONE
            onKey = { k, down -> retro.sendKeyEvent(if (down) KeyEvent.ACTION_DOWN else KeyEvent.ACTION_UP, k, 0) }
        }
        applyGestureMap()
        val loading = LoadingView(this, title, color, cover)

        root = FrameLayout(this).apply { setBackgroundColor(Color.BLACK) }
        root.addView(retro, FrameLayout.LayoutParams(-1, -1))
        root.addView(gestures, FrameLayout.LayoutParams(-1, -1))
        root.addView(pad, FrameLayout.LayoutParams(-1, -1))
        root.addView(loading, FrameLayout.LayoutParams(-1, -1))
        setContentView(root)
        root.addOnLayoutChangeListener { _, _, _, _, _, _, _, _, _ -> relayout() }
        lifecycleScope.launch {
            WindowInfoTracker.getOrCreate(this@GameActivity).windowLayoutInfo(this@GameActivity).collect { info ->
                val f = info.displayFeatures.filterIsInstance<FoldingFeature>()
                    .firstOrNull { it.state == FoldingFeature.State.HALF_OPENED && it.orientation == FoldingFeature.Orientation.HORIZONTAL }
                if (f != null) {
                    val loc = IntArray(2); root.getLocationOnScreen(loc)
                    foldTop = f.bounds.top - loc[1]; foldBottom = f.bounds.bottom - loc[1]
                }
                tabletop = f != null
                relayout()
            }
        }

        val t0 = SystemClock.uptimeMillis()
        lifecycleScope.launch {
            retro.getGLRetroEvents().first { it is GLRetroView.GLRetroEvents.FrameRendered }
            firstFrame = true
            val wait = (1500 - (SystemClock.uptimeMillis() - t0)).coerceAtLeast(0)
            loading.animate().alpha(0f).setStartDelay(wait).setDuration(500).withEndAction { root.removeView(loading) }.start()
        }
        lifecycleScope.launch {
            retro.getGLRetroErrors().collect { code ->
                Toast.makeText(this@GameActivity, "Core error $code. Check that the BIOS was added", Toast.LENGTH_LONG).show()
                finish()
            }
        }
    }

    /**
     * Landscape: game fills the screen, pad floats over it. Portrait or unfolded near-square inner
     * display: the 4:3 picture sits on top, the pad gets the area below. Half-folded (tabletop):
     * the picture takes the half above the hinge and the pad the half below.
     */
    private fun relayout() {
        val w = root.width; val h = root.height
        if (w == 0 || h == 0) return
        val gameH: Int; val padTop: Int
        when {
            tabletop && foldTop > 0 -> { gameH = foldTop; padTop = foldBottom }
            h > w * 1.1f -> { gameH = (w * 3 / 4f).toInt(); padTop = gameH }
            else -> { gameH = h; padTop = 0 }
        }
        val g = retro.layoutParams as FrameLayout.LayoutParams
        val q = pad.layoutParams as FrameLayout.LayoutParams
        if (g.height != gameH || q.height != h - padTop) {
            g.height = gameH; g.gravity = Gravity.TOP
            q.height = h - padTop; q.gravity = Gravity.BOTTOM
            retro.layoutParams = g; pad.layoutParams = q
        }
    }

    private fun hasGamepad(): Boolean = InputDevice.getDeviceIds().any {
        val d = InputDevice.getDevice(it)
        d != null && !d.isVirtual && (d.sources and InputDevice.SOURCE_GAMEPAD) == InputDevice.SOURCE_GAMEPAD
    }

    // ---- Input -------------------------------------------------------------------------------

    override fun dispatchKeyEvent(e: KeyEvent): Boolean {
        if (e.keyCode == KeyEvent.KEYCODE_BACK) {
            if (e.action == KeyEvent.ACTION_UP) if (menu != null) hideMenu() else showMenu()
            return true
        }
        if (menu == null && (KeyEvent.isGamepadButton(e.keyCode) || e.keyCode in KeyEvent.KEYCODE_DPAD_UP..KeyEvent.KEYCODE_DPAD_CENTER)) {
            return when (e.action) {
                KeyEvent.ACTION_DOWN -> retro.onKeyDown(e.keyCode, e)
                KeyEvent.ACTION_UP -> retro.onKeyUp(e.keyCode, e)
                else -> false
            }
        }
        return super.dispatchKeyEvent(e)
    }

    override fun dispatchGenericMotionEvent(ev: MotionEvent): Boolean {
        if (menu == null && (ev.source and InputDevice.SOURCE_JOYSTICK) == InputDevice.SOURCE_JOYSTICK) {
            return retro.onGenericMotionEvent(ev)
        }
        return super.dispatchGenericMotionEvent(ev)
    }

    // ---- Menu --------------------------------------------------------------------------------

    private fun dp(v: Int) = (v * resources.displayMetrics.density).toInt()

    private fun showMenu() {
        if (menu != null || !firstFrame) return
        retro.onPause()
        pad.visibility = View.GONE
        gestures.visibility = View.GONE

        val panel = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(0xEE14161B.toInt())
            setPadding(dp(20), dp(14), dp(20), dp(14))
        }
        panel.addView(TextView(this).apply {
            text = intent.getStringExtra(EXTRA_TITLE); setTextColor(Color.WHITE); textSize = 18f; typeface = Typeface.DEFAULT_BOLD
        })
        panel.addView(chips("Resolution", RESOLUTIONS.map { "${it}x" }, RESOLUTIONS.indexOf(resolution)) { i ->
            resolution = RESOLUTIONS[i]
            retro.updateVariables(Variable(RES_KEY, resolution.toString()))
        })
        panel.addView(chips("Speed", SPEEDS.map { "${it}x" }, SPEEDS.indexOf(speed)) { i ->
            speed = SPEEDS[i]; retro.frameSpeed = speed
        })
        val discs = runCatching { retro.getAvailableDisks() }.getOrDefault(0)
        if (discs > 1) panel.addView(chips("Disc", (1..discs).map { "$it" }, retro.getCurrentDisk().coerceIn(0, discs - 1)) { i -> retro.changeDisk(i) })
        panel.addView(chips("Gestures", listOf("On", "Off"), if (gesturesOn) 0 else 1) { i -> gesturesOn = i == 0; gestures.visibility = if (gesturesOn) View.VISIBLE else View.GONE })
        panel.addView(TextView(this).apply { text = "Gesture buttons (tap a row to change)"; setTextColor(0xFFB0B6C2.toInt()); textSize = 13f; setPadding(0, dp(12), 0, 0) })
        for ((label, key, def) in GESTURES) {
            panel.addView(cycleRow(label, BUTTONS.map { it.first }, BUTTONS.indexOfFirst { it.second == gestureKey(key, def) }.coerceAtLeast(0)) { i ->
                prefs.edit().putInt(key, BUTTONS[i].second).apply(); applyGestureMap()
            })
        }
        panel.addView(cycleRow("Swipe", listOf("D-pad", "Nothing"), if (prefs.getBoolean("g_swipe", true)) 0 else 1) { i ->
            prefs.edit().putBoolean("g_swipe", i == 0).apply(); applyGestureMap()
        })
        panel.addView(chips("Touch pad", listOf("On", "Off"), if (padOn) 0 else 1) { i -> padOn = i == 0 })
        panel.addView(slots("Save state", false))
        panel.addView(slots("Load state", true))
        panel.addView(LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            setPadding(0, dp(10), 0, 0)
            addView(button("Resume") { hideMenu() })
            addView(button("Eject disc") { eject() })
        })

        val scroll = ScrollView(this).apply { addView(panel) }
        menu = FrameLayout(this).apply {
            setBackgroundColor(0x99000000.toInt())
            isClickable = true
            addView(scroll, FrameLayout.LayoutParams(min(dp(520), resources.displayMetrics.widthPixels - dp(24)), -2, Gravity.CENTER))
        }
        root.addView(menu, FrameLayout.LayoutParams(-1, -1))
    }

    private fun hideMenu() {
        menu?.let { root.removeView(it) }
        menu = null
        pad.visibility = if (padOn) View.VISIBLE else View.GONE
        gestures.visibility = if (gesturesOn) View.VISIBLE else View.GONE
        retro.onResume()
    }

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

    private fun stateFile(slot: String) = File(Paths.states, "$gameKey.$slot.state")

    private fun slots(label: String, load: Boolean): View {
        val row = rowOf(label)
        val names = if (load) SLOTS.map { it.toString() } + "auto" else SLOTS.map { it.toString() }
        for (n in names) {
            row.addView(button(if (n == "auto") "Auto" else n, enabled = !load || stateFile(n).exists()) {
                if (load) loadState(n) else saveState(n)
                hideMenu()
            })
        }
        return row
    }

    private fun saveState(slot: String) {
        runCatching { stateFile(slot).writeBytes(retro.serializeState()) }
            .onSuccess { if (slot != "auto") Toast.makeText(this, "Saved to slot $slot", Toast.LENGTH_SHORT).show() }
            .onFailure { Toast.makeText(this, "Save failed: ${it.message}", Toast.LENGTH_LONG).show() }
    }

    private fun loadState(slot: String) {
        runCatching {
            if (!retro.unserializeState(stateFile(slot).readBytes())) error("core rejected the state")
        }.onSuccess { Toast.makeText(this, "Loaded slot $slot", Toast.LENGTH_SHORT).show() }
            .onFailure { Toast.makeText(this, "Load failed: ${it.message}", Toast.LENGTH_LONG).show() }
    }

    private fun eject() {
        saveState("auto")
        finish()
        @Suppress("DEPRECATION") overridePendingTransition(0, 0)
    }

    override fun onStop() {
        if (firstFrame && !isFinishing) saveState("auto")
        super.onStop()
    }

    override fun onDestroy() {
        super.onDestroy()
        // Cores hold global state, so the process is ended after a short delay that lets the core
        // flush its memory card.
        Handler(Looper.getMainLooper()).postDelayed({ Process.killProcess(Process.myPid()) }, 800)
    }

    /** Spinning disc in a closed console, shown until the first frame arrives. */
    private class LoadingView(ctx: Context, val title: String, val color: Int, val cover: Bitmap?) : View(ctx) {
        private var spin = 0f
        private var last = 0L
        override fun onDraw(c: Canvas) {
            val w = width.toFloat(); val h = height.toFloat()
            val cx = w / 2; val cy = h * 0.42f; val r = min(h * 0.28f, w * 0.17f)
            val now = System.nanoTime()
            if (last != 0L) spin = (spin + 900f * (now - last) / 1e9f) % 360f
            last = now
            Menus.load(context)
            Menus.background(c, w, h, now / 1e9f)
            DiscArt.console(c, cx, cy, r, 1f)
            DiscArt.spindle(c, cx, cy, r, 1f)
            DiscArt.disc(c, cx, cy, r, spin, title, color, cover, 1f)
            DiscArt.lid(c, cx, cy, r, 1f)
            postInvalidateOnAnimation()
        }
    }
}
