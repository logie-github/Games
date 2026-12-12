package com.logie.psx

import android.content.Context
import android.content.Intent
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
import com.swordfish.libretrodroid.ShaderConfig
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

        // "pcsx": PCSX-ReARMed, the PS1 core Lemuroid ships with this same LibretroDroid version.
        // "swan": SwanStation, hardware renderer with up to 8x internal resolution (experimental here).
        fun coreFile(core: String) = if (core == "swan") "libswanstation_libretro_android.so" else "libpcsx_rearmed_libretro_android.so"
        fun resolutions(core: String) = if (core == "swan") RESOLUTIONS else listOf(1, 2)
        fun resPref(core: String) = if (core == "swan") "res" else "res_pcsx"
        fun resDefault(core: String) = if (core == "swan") 4 else 2
        const val RES_KEY = "swanstation_GPU_ResolutionScale"
        val RESOLUTIONS = listOf(1, 2, 3, 4, 6, 8)
        val SPEEDS = listOf(1, 2, 3, 4, 8)
        val SLOTS = listOf(1, 2, 3, 4)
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
    private var gameKey = "game"
    private var firstFrame = false
    private var tabletop = false
    private var foldTop = 0
    private var foldBottom = 0

    private val prefs by lazy { getSharedPreferences("play", Context.MODE_PRIVATE) }
    private var core = "pcsx" // fixed for the life of this game process
    private val resolution: Int get() = prefs.getInt(resPref(core), resDefault(core))
    private fun resolutionVariable() =
        if (core == "swan") Variable(RES_KEY, resolution.toString())
        else Variable("pcsx_rearmed_neon_enhancement_enable", if (resolution >= 2) "enabled" else "disabled")
    private fun sramFile() = File(Paths.saves, "$gameKey.srm")
    private fun saveSram() {
        if (core == "swan") return // SwanStation writes its own memory card files
        runCatching { retro.serializeSRAM().takeIf { it.isNotEmpty() }?.let { sramFile().writeBytes(it) } }
    }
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
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        Paths.init(this)

        val path = intent.getStringExtra(EXTRA_PATH) ?: run { finish(); return }
        if (!File(path).exists()) { Toast.makeText(this, "Disc file not found", Toast.LENGTH_LONG).show(); finish(); return }
        val title = intent.getStringExtra(EXTRA_TITLE) ?: "PSX"
        val color = intent.getIntExtra(EXTRA_COLOR, Color.GRAY)
        gameKey = intent.getStringExtra(EXTRA_KEY) ?: "game"
        val cover = intent.getStringExtra(EXTRA_COVER)?.let { BitmapFactory.decodeFile(it) }

        core = prefs.getString("core", "pcsx") ?: "pcsx"
        // PCSX-ReARMed has a built-in BIOS replacement; SwanStation needs the real one.
        if (core == "swan" && !Paths.hasBios()) { Toast.makeText(this, "The High-res core needs a BIOS file", Toast.LENGTH_LONG).show(); finish(); return }
        // Same GLRetroViewData set-up as Lemuroid's GameViewModelRetroGameView.buildRetroViewData.
        val data = GLRetroViewData(this).apply {
            coreFilePath = "${applicationInfo.nativeLibraryDir}/${coreFile(core)}"
            gameFilePath = path
            systemDirectory = Paths.bios.path
            savesDirectory = Paths.saves.path
            variables = if (core == "swan") arrayOf(
                resolutionVariable(),
                Variable("swanstation_BIOS_PatchFastBoot", "false"), // keep the BIOS start-up logo
            ) else arrayOf(
                Variable("pcsx_rearmed_drc", "disabled"),            // Lemuroid's default for this core
                Variable("pcsx_rearmed_show_bios_bootlogo", "enabled"),
                resolutionVariable(),
            )
            if (core != "swan") sramFile().takeIf { it.exists() }?.let { saveRAMState = it.readBytes() }
            shader = ShaderConfig.Default
            preferLowLatencyAudio = true
            rumbleEventsEnabled = false
            skipDuplicateFrames = false
        }
        retro = GLRetroView(this, data)
        retro.isFocusable = true
        lifecycle.addObserver(retro)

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
            runCatching { WindowInfoTracker.getOrCreate(this@GameActivity).windowLayoutInfo(this@GameActivity).collect { info ->
                val f = info.displayFeatures.filterIsInstance<FoldingFeature>()
                    .firstOrNull { it.state == FoldingFeature.State.HALF_OPENED && it.orientation == FoldingFeature.Orientation.HORIZONTAL }
                if (f != null) {
                    val loc = IntArray(2); root.getLocationOnScreen(loc)
                    foldTop = f.bounds.top - loc[1]; foldBottom = f.bounds.bottom - loc[1]
                }
                tabletop = f != null
                relayout()
            } }
        }

        val t0 = SystemClock.uptimeMillis()
        lifecycleScope.launch {
            retro.getGLRetroEvents().first { it is GLRetroView.GLRetroEvents.FrameRendered }
            firstFrame = true
            if (speed != 1) retro.frameSpeed = speed // only once the core exists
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
        // -1 (match parent) for the plain landscape case, so it follows later window size changes.
        val gameH: Int; val padH: Int
        when {
            tabletop && foldTop > 0 -> { gameH = foldTop; padH = h - foldBottom }
            h > w * 1.1f -> { gameH = (w * 3 / 4f).toInt(); padH = h - gameH }
            else -> { gameH = -1; padH = -1 }
        }
        val g = retro.layoutParams as FrameLayout.LayoutParams
        val q = pad.layoutParams as FrameLayout.LayoutParams
        if (g.height != gameH || q.height != padH) {
            // Posted: changing layout params from inside a layout pass is dropped by the framework.
            root.post {
                g.height = gameH; g.gravity = Gravity.TOP
                q.height = padH; q.gravity = Gravity.BOTTOM
                retro.layoutParams = g; pad.layoutParams = q
            }
        }
    }

    private fun hasGamepad(): Boolean = InputDevice.getDeviceIds().any {
        val d = InputDevice.getDevice(it)
        d != null && !d.isVirtual && (d.sources and InputDevice.SOURCE_GAMEPAD) == InputDevice.SOURCE_GAMEPAD
    }

    // ---- Input -------------------------------------------------------------------------------

    override fun dispatchKeyEvent(e: KeyEvent): Boolean {
        if (e.keyCode == KeyEvent.KEYCODE_BACK) {
            if (e.action == KeyEvent.ACTION_UP) showMenu()
            return true
        }
        if ((KeyEvent.isGamepadButton(e.keyCode) || e.keyCode in KeyEvent.KEYCODE_DPAD_UP..KeyEvent.KEYCODE_DPAD_CENTER)) {
            return when (e.action) {
                KeyEvent.ACTION_DOWN -> retro.onKeyDown(e.keyCode, e)
                KeyEvent.ACTION_UP -> retro.onKeyUp(e.keyCode, e)
                else -> false
            }
        }
        return super.dispatchKeyEvent(e)
    }

    override fun dispatchGenericMotionEvent(ev: MotionEvent): Boolean {
        if ((ev.source and InputDevice.SOURCE_JOYSTICK) == InputDevice.SOURCE_JOYSTICK) {
            return retro.onGenericMotionEvent(ev)
        }
        return super.dispatchGenericMotionEvent(ev)
    }

    // ---- Menu --------------------------------------------------------------------------------
    // The menu is its own translucent activity, so the game is paused through the normal activity
    // lifecycle that LibretroDroid is built around.

    private val REQ_MENU = 7

    private fun showMenu() {
        if (!firstFrame) return
        val discs = runCatching { retro.getAvailableDisks() }.getOrDefault(0)
        val disc = runCatching { retro.getCurrentDisk() }.getOrDefault(0)
        @Suppress("DEPRECATION")
        startActivityForResult(Intent(this, GameMenuActivity::class.java)
            .putExtra(EXTRA_TITLE, intent.getStringExtra(EXTRA_TITLE))
            .putExtra(EXTRA_KEY, gameKey)
            .putExtra(GameMenuActivity.EXTRA_CORE, core)
            .putExtra(GameMenuActivity.EXTRA_DISCS, discs)
            .putExtra(GameMenuActivity.EXTRA_DISC, disc), REQ_MENU)
        @Suppress("DEPRECATION") overridePendingTransition(0, 0)
    }

    @Deprecated("Deprecated in Java")
    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        super.onActivityResult(requestCode, resultCode, data)
        if (requestCode != REQ_MENU) return
        // Settings changed in the menu are in prefs; apply them.
        retro.updateVariables(resolutionVariable())
        retro.frameSpeed = speed
        pad.visibility = if (padOn) View.VISIBLE else View.GONE
        gestures.visibility = if (gesturesOn) View.VISIBLE else View.GONE
        applyGestureMap()
        val d = data ?: return
        d.getIntExtra(GameMenuActivity.RESULT_DISC, -1).takeIf { it >= 0 }?.let { runCatching { retro.changeDisk(it) } }
        when (d.getStringExtra(GameMenuActivity.RESULT_ACTION)) {
            "save" -> saveState(d.getStringExtra(GameMenuActivity.RESULT_SLOT) ?: "1")
            "load" -> loadState(d.getStringExtra(GameMenuActivity.RESULT_SLOT) ?: "1")
            "eject" -> eject()
        }
    }

    private fun stateFile(slot: String) = File(Paths.states, "$gameKey.$slot.state")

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
        saveSram()
        finish()
        @Suppress("DEPRECATION") overridePendingTransition(0, 0)
    }

    override fun onStop() {
        if (firstFrame) saveSram()
        if (firstFrame && !isFinishing) saveState("auto")
        super.onStop()
    }

    override fun onDestroy() {
        super.onDestroy()
        // Cores hold global state, so the process is ended after a short delay that lets the core
        // flush its memory card.
        Handler(Looper.getMainLooper()).postDelayed({ Process.killProcess(Process.myPid()) }, 800)
    }

    override fun onWindowFocusChanged(hasFocus: Boolean) {
        super.onWindowFocusChanged(hasFocus)
        if (hasFocus) Ui.immersive(this)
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
