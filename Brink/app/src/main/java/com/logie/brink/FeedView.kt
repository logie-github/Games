package com.logie.brink

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.BitmapShader
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.ColorMatrix
import android.graphics.ColorMatrixColorFilter
import android.graphics.RadialGradient
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.Path
import android.graphics.Rect
import android.graphics.RectF
import android.graphics.Shader
import android.graphics.Typeface
import android.os.SystemClock
import android.view.MotionEvent
import android.view.View
import com.logie.brink.engine.Actor
import com.logie.brink.engine.ActorState
import com.logie.brink.engine.Look
import com.logie.brink.engine.Sighting
import com.logie.brink.engine.Survivor
import com.logie.brink.engine.Camera
import com.logie.brink.engine.Limb
import com.logie.brink.engine.Polygon
import com.logie.brink.engine.Simulation
import com.logie.brink.engine.Vec2
import com.logie.brink.engine.ZombieRoster
import com.logie.brink.engine.ZombieTide
import com.logie.brink.engine.World
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Locale
import java.util.Random
import kotlin.math.hypot
import kotlin.math.min
import kotlin.math.sqrt

/**
 * The security monitor. Each feed is composited the way pre-rendered adventure games do it:
 *   1. the background plate,
 *   2. actors, farthest first, projected from their place on the ground into this lens,
 *   3. after each actor, every foreground cut-out that actor is standing behind,
 *      repainted from the plate itself through a BitmapShader.
 */
class FeedView(context: Context, private val set: String = "feeds", private val background: Boolean = false, private val onBack: () -> Unit) : View(context) {
    /** Room views (assets/rooms) are plain interior shots: no lens, no monitor effects, no infrared. */
    private val interior = set != "feeds"
    /** Rooms of a house being explored (assets/house_rooms): empty but for the player, who walks where the floor is tapped. */
    private val explore = set == "house_rooms"
    private val lensK = if (interior) 0f else LENS_K
    // Normalised at the corners: the bent picture reaches every corner of the screen and bulges past the edges
    // (cropped there), so the lens leaves no black border.
    private val lensNorm = 1f - lensK * 2f
    private val times = TimeOfDay.values().filter { interior || it != TimeOfDay.NIGHTLIGHT }
    private val world = World.parse(context.assets.open("$set/world.json").bufferedReader().use { it.readText() })
    /** Zombies roam outside; only humans are inside. */
    private val sprites = if (interior) ZombieSprites(context.assets, "humans", "humans.json") else ZombieSprites(context.assets)
    private val roster = ZombieRoster(sprites.models.map { it.id })
    /** The zombies of the house rooms: their own sprite set beside the player's. */
    private val lurkSprites = if (explore) ZombieSprites(context.assets) else null
    private val lurkers = ArrayList<Actor>()
    /** The survivors of the house rooms: the npcs set, each in a look of their own; children are drawn smaller. */
    private val folkSprites = if (explore) ZombieSprites(context.assets, "npcs", "npcs.json") else null
    private class Folk(val look: Look, val scale: Float)
    private val folk = HashMap<Actor, Folk>()
    /** Called when the player and one of the room's survivors meet; the argument is true when they came to the player. */
    var onMeet: ((approached: Boolean) -> Unit)? = null
    /** Called with the model id of a room's zombie the player has walked into. */
    var onBump: ((String) -> Unit)? = null
    /** Seconds before a zombie can be bumped into again (after running from one). */
    private var calm = 0f
    /** What it is like outside, for the cameras to show: how many of the dead, the rain, and anybody armed passing. */
    var outlook: com.logie.brink.engine.Outlook = com.logie.brink.engine.Outlook.calm
        set(v) { field = v; if (!interior) { tideTimer = 0f; if (!v.raiders) { gang.forEach { sim.actors.remove(it); folk.remove(it) }; gang.clear() } } }
    /** The fenced yard: nothing wanders into it while the fence holds. */
    var yardShut = true
        set(v) { field = v; if (!interior) sim.closed = if (v) setOf("back") else emptySet() }
    /** The cameras mark the worst of the dead in green. */
    var scanner = false
    /** What the camera screen says of whoever is out front. */
    var lurkLine = "Somebody is standing out front. Tap them to go out."
    private var marked: Actor? = null
    private val greenPaint = Paint().apply { isFilterBitmap = false; colorFilter = android.graphics.PorterDuffColorFilter(0xFF40FF70.toInt(), android.graphics.PorterDuff.Mode.SRC_IN) }
    /** The cameras have been fitted to see in the dark. */
    var optics = false
    /** What the cameras caught overnight, shown under the reading in the morning. */
    var log: List<String> = emptyList()
    /** What the cameras make of the marks in the snow about the house, shown under the reading. */
    var tracks: List<String> = emptyList()
    /** The marks themselves, each with whose they are, how old, and the area and cameras they lie in. The cameras
     *  that look at them show them pressed into the ground out front ([drawTrails]). */
    var trails: List<com.logie.brink.engine.Trail> = emptyList()
    /** Whether the street can be made out; when not, the reading says so. */
    var vague = false
    /** Somebody standing out front with an interest in the house; tapping them sends the player out of the front door
     *  to them, and [onConfront] is called when the two meet. */
    var lurker = false
        set(v) {
            if (v == field || interior) { field = v; return }
            field = v
            stalker?.let { sim.actors.remove(it); folk.remove(it) }; stalker = null; recall()
            if (v) {
                val area = world.area("front"); val at = area.exits["kerb"] ?: area.nav.randomPoint(rnd)
                val m = gangSprites.models[rnd.nextInt(gangSprites.models.size)]
                val a = sim.spawnAt(area.id, at, autonomous = false, model = m)
                area.exits["door"]?.let { d -> val v2 = d - a.pos; val l = v2.length(); if (l > 1e-3f) a.facing = v2 * (1f / l) }
                folk[a] = Folk(gangSprites.rollLook(m.id, kotlin.random.Random(rnd.nextLong())), 1f); stalker = a
            }
        }
    var onConfront: (() -> Unit)? = null
    private var stalker: Actor? = null

    // ---- more from the cameras: what each base camera adds to the reading, cameras that are out, placed cameras,
    // and the figures that go with them (the dead on the fence, bodies in the street, people keeping out of sight,
    // one of the five going by)
    /** Lines for each base camera (by number, from 1) beyond the street's reading. Setting them counts as a fresh look. */
    var notes: Map<Int, List<String>> = emptyMap()
        set(v) { field = v; lookedAt = -1 }
    /** Base cameras (by number) that are out: static and no picture. */
    var dark: Set<Int> = emptySet()
    /** Told the number of each base camera as it comes up on the monitor with a picture. */
    var onLook: ((Int) -> Unit)? = null
    private var lookedAt = -1
    /** The cameras put up at other houses; they follow the base's own in the cycle. */
    var placed: List<PlacedCam> = emptyList()
        set(v) { field = v; if (extra >= v.size) extra = -1 }
    /** Which of [placed] is on the monitor, or -1 for one of the base's own. */
    private var extra = -1
    /** Puts placed camera [index] on the monitor. */
    fun showPlaced(index: Int) { if (index in placed.indices) { extra = index; burst() } }
    private val isDark: Boolean get() = extra < 0 && (current + 1) in dark
    private val sceneRect = RectF()
    /** People the cameras show who are neither the dead nor whoever is out front: nobody goes for them. */
    private val bystanders = HashSet<Actor>()
    private val fenceDead = ArrayList<Actor>()
    private val streetDead = ArrayList<Actor>()
    private val hiders = ArrayList<Actor>()
    private var walker: Actor? = null
    private var walkerTurn = 0f
    /** Figures put on the cameras by hand; the crowd of the dead is kept up beside them. */
    private val staged: Int get() = fenceDead.size + streetDead.size + hiders.size + (if (walker != null) 1 else 0)
    /** How many of the dead stand pressed against the side fence. */
    var fence = 0
        set(v) {
            if (v == field || interior) { field = v; return }
            field = v
            fenceDead.forEach { sim.actors.remove(it) }; fenceDead.clear()
            val area = world.area("side"); val gate = area.exits["gate"] ?: return
            repeat(v) {
                val at = gate + Vec2((rnd.nextFloat() - 0.5f) * 260f, (rnd.nextFloat() - 0.2f) * 140f)
                fenceDead.add(sim.spawnAt(area.id, at, autonomous = false).also { z -> val d = gate - z.pos; val l = d.length(); if (l > 1e-3f) z.facing = d * (1f / l) })
            }
        }
    /** Bodies lying in the street out front. A tap on one sends the player's figure out of the front door to it, and
     *  [onSearch] is called when the two meet. */
    var bodies = 0
        set(v) {
            if (v == field || interior) { field = v; return }
            field = v
            if (quarry != null) recall()
            streetDead.forEach { sim.actors.remove(it); corpses.remove(it) }; streetDead.clear()
            val area = world.area("front"); val spots = listOf("kerb", "street_e", "apron", "lawn_e").mapNotNull { area.exits[it] }
            if (spots.isEmpty()) return
            repeat(v) { i ->
                val a = sim.spawnAt(area.id, spots[i % spots.size] + Vec2((rnd.nextFloat() - 0.5f) * 3f, (rnd.nextFloat() - 0.5f) * 2f), autonomous = false)
                corpses[a] = null; streetDead.add(a)
            }
        }
    var onSearch: (() -> Unit)? = null
    /** The body the player's figure is walking out to. */
    private var quarry: Actor? = null
    private val bodyBoxes = HashMap<Actor, RectF>()
    private val bodiesShown = HashSet<Actor>()
    /** The body under a touch, as this camera shows it this frame. */
    private fun bodyAt(x: Float, y: Float): Actor? {
        if (bodiesShown.isEmpty() || current < 0) return null
        val cam = feeds[current].cam; val n = unlens(x, y); val px = (n[0] + 1f) / 2f * cam.width; val py = (n[1] + 1f) / 2f * cam.height
        return bodiesShown.firstOrNull { bodyBoxes[it]?.contains(px, py) == true }
    }
    /** People keeping out of sight of the door: the base camera (by number) that has them in view, and how many. */
    var hidden: Pair<Int, Int>? = null
        set(v) {
            if (v == field || interior) { field = v; return }
            field = v
            hiders.forEach { sim.actors.remove(it); folk.remove(it); bystanders.remove(it) }; hiders.clear()
            if (v == null) return
            val cam = feeds.getOrNull(v.first - 1)?.cam ?: return
            val area = world.area(cam.area); val at = area.exits[if (cam.area == "back") "lawn" else "far"] ?: area.nav.randomPoint(rnd)
            repeat(v.second) {
                val m = gangSprites.models[rnd.nextInt(gangSprites.models.size)]
                val a = sim.spawnAt(area.id, at + Vec2((rnd.nextFloat() - 0.5f) * 160f, (rnd.nextFloat() - 0.5f) * 90f), autonomous = false, model = m)
                folk[a] = Folk(gangSprites.rollLook(m.id, kotlin.random.Random(rnd.nextLong())), 1f); hiders.add(a); bystanders.add(a)
            }
        }
    /** One of the five going by on the street before they are met: their id in the humans set, or null. */
    var passer: String? = null
        set(v) {
            if (v == field || interior) { field = v; return }
            field = v
            walker?.let { sim.actors.remove(it); bystanders.remove(it) }; walker = null
            val m = heroSprites.models.firstOrNull { it.id == v } ?: return
            val area = world.area("front"); val from = area.exits["street_w"] ?: return
            walker = sim.spawnAt(area.id, from, autonomous = false, model = m).also { it.pace = 0.9f; bystanders.add(it) }; walkerTurn = 0f
        }
    /** Keeps the one going by walking: up the street, and back down it. */
    private fun stage(dt: Float) {
        val w = walker ?: return
        walkerTurn -= dt
        if (w.state != ActorState.IDLE || walkerTurn > 0f) return
        walkerTurn = 3f
        listOfNotNull(w.area.exits["street_far"], w.area.exits["street_w"]).maxByOrNull { it.dist(w.pos) }?.let { sim.walkTo(w, it) }
    }
    /** The camera before or after the one on the monitor: the base's own in order, then the placed ones. */
    private fun step(by: Int) {
        if (interior || placed.isEmpty()) { switchTo(current + by); return }
        val count = feeds.size + placed.size; val at = Math.floorMod((if (extra >= 0) feeds.size + extra else current) + by, count)
        if (at < feeds.size) { extra = -1; switchTo(at) } else { extra = at - feeds.size; burst() }
    }
    private val stalkerBox = RectF()
    private var stalkerSeen = 0L
    private val heroSprites by lazy { ZombieSprites(context.assets, "humans", "humans.json") }
    private var outHero: Actor? = null
    /** Takes the player's figure back off the street. */
    fun recall() { outHero?.let { sim.actors.remove(it) }; outHero = null; quarry = null }
    /** Out of the front door and over to whoever is standing there, or to the body [to]. */
    private fun goOut(to: Actor? = null) {
        val s = to ?: stalker ?: return
        if (outHero != null) return
        val area = world.area("front"); val door = area.exits["door"] ?: return
        val m = heroSprites.models.firstOrNull { it.id == hero } ?: heroSprites.models.firstOrNull() ?: return
        quarry = to
        outHero = sim.spawnAt(area.id, door, autonomous = false, model = m).also { it.pace = 1f; if (!sim.walkTo(it, s.pos)) heroOff = true }
    }
    private val gangSprites by lazy { ZombieSprites(context.assets, "npcs", "npcs.json") }
    private val gang = ArrayList<Actor>()
    private val downed = HashMap<Actor, Float>()
    private var gangTimer = 0f
    /** Armed people working along the street: they go for whichever of the dead is nearest and put it down, and what
     *  they put down lies there a while. */
    private fun raiders(dt: Float) {
        val iter = downed.entries.iterator()
        while (iter.hasNext()) { val e = iter.next(); e.setValue(e.value - dt); if (e.value <= 0f) { sim.actors.remove(e.key); corpses.remove(e.key); iter.remove() } }
        if (!outlook.raiders) { marked = if (!outlook.special) null else marked?.takeIf { it in sim.actors } ?: sim.actors.firstOrNull { it !in corpses && !it.leaving && it !== stalker && it !== outHero && it !in bystanders }; return }
        if (gang.isEmpty()) {
            // they come up the street: never over the fence into a yard that is shut
            val area = world.area(feeds[if (current >= 0) current else 0].cam.area.takeIf { it !in sim.closed } ?: "front")
            val at = area.nav.randomPoint(rnd)
            repeat(3) {
                val m = gangSprites.models[rnd.nextInt(gangSprites.models.size)]
                val a = sim.spawnAt(area.id, at + Vec2(rnd.nextFloat() - 0.5f, rnd.nextFloat() - 0.5f), autonomous = true, model = m).also { it.pace = 0.7f }
                gang.add(a); folk[a] = Folk(gangSprites.rollLook(m.id, kotlin.random.Random(rnd.nextLong())), 1f)
            }
        }
        val dead = sim.actors.filter { it !in gang && it !in corpses && !it.leaving && it !== stalker && it !== outHero && it !in bystanders }
        marked = if (!outlook.special) null else marked?.takeIf { it in sim.actors } ?: dead.firstOrNull()
        for (g in gang) dead.firstOrNull { sim.touching(g, it) }?.let { z ->
            sim.actors.remove(z)
            val body = sim.spawnAt(z.area.id, z.pos, autonomous = false, model = z.model)
            corpses[body] = null; downed[body] = 45f
        }
        gangTimer -= dt
        if (gangTimer <= 0f) { gangTimer = 1.5f
            for (g in gang) dead.filter { it.area === g.area && it in sim.actors }.minByOrNull { it.pos.dist(g.pos) }?.let { sim.walkTo(g, it.pos) } }
    }
    private var bumped = false
    private fun tideTarget(): Int {
        val c = Calendar.getInstance()
        return (ZombieTide.target(c.get(Calendar.HOUR_OF_DAY) + c.get(Calendar.MINUTE) / 60f, SystemClock.uptimeMillis() / 1000f) * outlook.crowd).toInt().coerceIn(1, 14) + staged
    }
    private val sim = Simulation(world, sprites.models).apply {
        if (explore) speed = 1.1f
        // nobody is in the base until [household] says who lives there
        else if (interior) { speed = 1.1f; uniqueModels = true; spacing = APART }
        else {
            // The zombies come and go: the faces are the roster of the moment, the crowd swells at night, and each one
            // leaves for good after a while to be replaced by somebody else. The fenced yard starts shut.
            closed = setOf("back")
            modelFilter = { it.id in roster.activeAt(System.currentTimeMillis()) }
            target = tideTarget()
            repeat(target) { spawnAnywhere().lifespan = 15f + kotlin.random.Random.nextFloat() * 110f }
        }
    }
    private var tideTimer = 0f
    private var lastTide = 0L
    private val rnd = Random()

    /**
     * One camera. Its plate is the evening shot; the other times of day are graded copies
     * (tools/grade_plates.py) next to it. Only the plate on screen is kept in memory.
     */
    private inner class Feed(val cam: Camera) {
        var plate: Bitmap? = null
        var plateTod: TimeOfDay? = null
        /** Paints plate pixels; used to redraw cut-outs in image coordinates. */
        var platePaint = Paint(Paint.ANTI_ALIAS_FLAG)
        val cutouts = cam.occluders.map { pathOf(it.poly) }
        /** Ground that is both walkable and actually visible: walk areas minus obstacles and cut-outs. */
        val groundPath = Path().apply {
            cam.walk.forEach { op(pathOf(it), Path.Op.UNION) }
            cam.holes.forEach { op(pathOf(it), Path.Op.DIFFERENCE) }
            cutouts.forEach { op(it, Path.Op.DIFFERENCE) }
        }

        fun load(tod: TimeOfDay): Bitmap {
            plate?.let { if (plateTod == tod) return it }
            val opts = BitmapFactory.Options().apply { inPreferredConfig = Bitmap.Config.RGB_565; inScaled = false }
            val name = if (tod.suffix.isEmpty()) cam.image else cam.image.substringBeforeLast('.') + tod.suffix + ".webp"
            val bmp = context.assets.open("$set/$name").use { BitmapFactory.decodeStream(it, null, opts)!! }
            plate = bmp; plateTod = tod
            platePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { shader = BitmapShader(bmp, Shader.TileMode.CLAMP, Shader.TileMode.CLAMP) }
            return bmp
        }

        fun unload() { plate = null; plateTod = null }
    }

    private val feeds = world.cameras.map { Feed(it) }
    private var tod = TimeOfDay.EVENING
    /** Shows the rooms as they are at this time of day. */
    fun setTime(t: TimeOfDay) { if (t in times && t != tod) { tod = t; invalidate() } }

    private var current = if (interior) 0 else 2            // exterior starts on the porch feed
    private var showLayers = false
    private var puppet: Actor? = null  // tap-to-walk test figure, layers mode only
    /** The model id of the character the player controls: the figure walked about a house's rooms, and the one who
     *  is always in the base room being looked at. */
    var hero: String? = null
        set(v) { field = v; if (current >= 0) select(feeds[current].cam.id) }
    /** Who lives in the base, by model id: each of them other than [hero] goes about the rooms on their own, and
     *  nobody else is in the house. Leon alone at the start of a run. */
    var household: Set<String> = emptySet()
        set(v) { if (field == v) return; field = v
            if (!interior || explore) return
            sim.actors.removeAll { it.model.id !in v }
            for (m in sprites.models) if (m.id in v && m.id != hero && sim.actors.none { it.model === m })
                world.areas.random().let { sim.spawnAt(it.id, sim.freePoint(it), autonomous = true, model = m) }
            if (current >= 0) select(feeds[current].cam.id) }
    private fun heroModel() = sprites.models.firstOrNull { it.id == hero }
    /** Puts the controlled character in the base room on show: coming in through the doorway from the area [from]
     *  when this room has one, otherwise standing where they are put. */
    private fun bringHero(from: String? = null) {
        if (!interior || explore || current < 0) return
        val m = heroModel() ?: return; val area = world.area(feeds[current].cam.area)
        val there = sim.actors.firstOrNull { it.model === m }
        if (there != null && there.area === area) return
        there?.let { sim.actors.remove(it) }
        val door = from?.let { area.exits[it] }
        val a = sim.spawnAt(area.id, door ?: sim.freePoint(area), autonomous = false, model = m)
        if (door != null) stepIn(a)
    }
    /** Which way each party member is maimed, by model id: their figure is drawn with a bandaged stump. */
    var maimed: (String) -> Set<Limb> = { emptySet() }

    // ---- walking out: the figure heads for the way out before the picture changes, and comes in on the matching side
    private var outDone: (() -> Unit)? = null
    private var outWho: Actor? = null
    private val outClock = android.os.Handler(android.os.Looper.getMainLooper())
    private val outEnd = Runnable { endWalk() }
    /** Walks the player's figure to the way out of the room on show named [exit] (the door of a house room when null),
     *  quicker than a stroll, then calls [done]: on arrival, after [WALK_OUT] seconds at most, or at once on [skipWalk],
     *  or when there is no figure or no such way. A walk already on is finished first. */
    fun walkOut(exit: String?, done: () -> Unit) {
        endWalk()
        val area = feeds.getOrNull(current)?.cam?.area?.let { world.area(it) }
        val m = heroModel()
        val p = if (explore) puppet else if (m == null) null else sim.actors.firstOrNull { it.model === m && it.area === area }
        val at = area?.exits?.get(exit ?: "door")
        if (area == null || p == null || at == null || p.area !== area || p.state == ActorState.SEATED) { done(); return }
        val t = area.nav.snap(at); val d = p.pos.dist(t)
        onArrive = null
        if (d < 0.3f || !sim.walkTo(p, t)) { done(); return }
        p.pace = (d / (sim.speed * WALK_OUT)).coerceIn(1.4f, 3.2f)
        outWho = p; outDone = done
        outClock.postDelayed(outEnd, (WALK_OUT * 1000f).toLong())
    }
    /** Cuts a walk out short: [walkOut]'s callback runs now. */
    fun skipWalk() = endWalk()
    private fun endWalk() {
        outClock.removeCallbacks(outEnd)
        outWho?.pace = 1f; outWho = null
        val f = outDone; outDone = null; f?.invoke()
    }
    /** Drops a walk out without its callback (a fight or a meeting got in the way). */
    private fun dropWalk() { outClock.removeCallbacks(outEnd); outWho?.pace = 1f; outWho = null; outDone = null }
    /** A few steps into the room from where [p] stands (the doorway just come through), at an ordinary pace. */
    private fun stepIn(p: Actor) {
        var best: Vec2? = null
        repeat(12) { val q = p.area.nav.randomPoint(rnd); val b = best
            if (sim.crowded(p.area, q, p)) return@repeat     // not onto somebody already in the room
            if (b == null || kotlin.math.abs(q.dist(p.pos) - STEP_IN) < kotlin.math.abs(b.dist(p.pos) - STEP_IN)) best = q }
        best?.let { sim.walkTo(p, it) }
    }
    private var lastFrame = 0L
    private var staticUntil = 0L

    private val feedRect = RectF()
    /** Touch area of the "Back" label in the bottom-left; takes priority over the edge tap. */
    private val backRect = RectF()
    /** Debug time-of-day buttons, shown with the layer overlay. */
    private val todRects = times.map { RectF() }
    private val irPaint = Paint()
    /** The composited frame, drawn into at plate resolution and then bent through the lens mesh. */
    private var scene: Bitmap? = null
    private var sceneCanvas: Canvas? = null
    private val meshVerts = FloatArray((MESH_COLS + 1) * (MESH_ROWS + 1) * 2)
    private val meshPaint = Paint().apply { isFilterBitmap = true }
    private val vignette = Paint()
    private var downAt = 0L
    private var downX = 0f
    private var downY = 0f
    private val spriteMatrix = Matrix()
    private val actorBounds = RectF()
    private val frameSrc = Rect()
    private val frameDst = RectF()

    private val plainPaint = Paint()
    private val shadowPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0x66000000 }
    private val hud = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0xFFE8E6F0.toInt(); typeface = Typeface.MONOSPACE }
    private val fill = Paint(Paint.ANTI_ALIAS_FLAG)
    private val stroke = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE }
    private val scanPaint = Paint().apply {
        val tile = Bitmap.createBitmap(1, 4, Bitmap.Config.ARGB_8888).apply { setPixel(0, 3, 0x30000000) }
        shader = BitmapShader(tile, Shader.TileMode.REPEAT, Shader.TileMode.REPEAT)
    }
    private val noise = Bitmap.createBitmap(160, 120, Bitmap.Config.ARGB_8888).apply {
        val px = IntArray(width * height) { val v = rnd.nextInt(256); Color.argb(255, v, v, v) }
        setPixels(px, 0, width, 0, 0, width, height)
    }
    private val noisePaint = Paint().apply { isFilterBitmap = false }
    private val clock = SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.US)
    private val clockTime = Calendar.getInstance()

    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
        // The plates are 4:3; fill the screen and letterbox whatever is left over.
        val cam = feeds[0].cam
        val s = if (cover) kotlin.math.max(w / cam.width.toFloat(), h / cam.height.toFloat()) else min(w / cam.width.toFloat(), h / cam.height.toFloat())
        val fw = cam.width * s; val fh = cam.height * s
        feedRect.set((w - fw) / 2, (h - fh) / 2, (w + fw) / 2, (h + fh) / 2)
        val u = feedRect.height() / 28f
        backRect.set(0f, feedRect.bottom - u * 3f, feedRect.left + u * 6f, h.toFloat())
        val bw = u * (if (times.size > 4) 6.4f else 5.4f); val gapB = u * 0.4f; val bx = feedRect.centerX() - (bw * todRects.size + gapB * (todRects.size - 1)) / 2
        todRects.forEachIndexed { i, r -> r.set(bx + i * (bw + gapB), feedRect.bottom - u * 4.2f, bx + i * (bw + gapB) + bw, feedRect.bottom - u * 2.4f) }
        for (j in 0..MESH_ROWS) for (i in 0..MESH_COLS) {
            val o = lens(2f * i / MESH_COLS - 1f, 2f * j / MESH_ROWS - 1f)
            val k = (j * (MESH_COLS + 1) + i) * 2
            meshVerts[k] = feedRect.centerX() + o[0] * feedRect.width() / 2
            meshVerts[k + 1] = feedRect.centerY() + o[1] * feedRect.height() / 2
        }
        val rad = hypot(feedRect.width(), feedRect.height()) / 2
        irPaint.shader = RadialGradient(feedRect.centerX(), feedRect.centerY(), rad * 0.8f,
            intArrayOf(0x38FFFFFF, 0x00FFFFFF), floatArrayOf(0f, 1f), Shader.TileMode.CLAMP)
        vignette.shader = RadialGradient(feedRect.centerX(), feedRect.centerY(), rad,
            intArrayOf(0x00000000, 0x00000000, if (interior) 0x5C000000 else 0x99000000.toInt()), floatArrayOf(0f, if (interior) 0.6f else 0.55f, 1f), Shader.TileMode.CLAMP)   // rooms get a gentler one than the cameras
    }

    /** Fisheye: maps a point of the flat frame (-1..1 each way) to where the lens puts it. */
    private fun lens(u: Float, v: Float): FloatArray {
        val h = (1f - lensK * (u * u + v * v)) / lensNorm
        return floatArrayOf(u * h, v * h)
    }

    /** Where a point of a street view (plate pixels, `StreetPicture.W` x `H`) drawn over the whole frame lands on screen through the lens. */
    private fun streetToScreen(x: Float, y: Float): FloatArray {
        val o = lens(2f * x / StreetPicture.W - 1f, 2f * y / StreetPicture.H - 1f)
        return floatArrayOf(feedRect.centerX() + o[0] * feedRect.width() / 2, feedRect.centerY() + o[1] * feedRect.height() / 2)
    }

    /** Inverse of [lens] for a screen point; used to turn a tap into plate pixels. */
    private fun unlens(x: Float, y: Float): FloatArray {
        val ou = (x - feedRect.centerX()) / (feedRect.width() / 2)
        val ov = (y - feedRect.centerY()) / (feedRect.height() / 2)
        val ro = sqrt(ou * ou + ov * ov)
        if (ro < 1e-4f) return floatArrayOf(ou, ov)
        var lo = 0f; var hi = 1.45f          // r * (1 - K r^2) / (1 - K) rises monotonically over this range
        repeat(24) { val m = (lo + hi) / 2; if (m * (1f - lensK * m * m) / lensNorm < ro) lo = m else hi = m }
        val r = (lo + hi) / 2
        return floatArrayOf(ou / ro * r, ov / ro * r)
    }

    /** Shows the feed with this camera id (a room, in the room views). */
    fun select(id: String) {
        val i = feeds.indexOfFirst { it.cam.id == id }   // -1 for a room with no shot
        val was = feeds.getOrNull(current)?.cam?.area
        if (i != current) { current = i; staticUntil = 0L }
        if (explore) {
            onArrive = null; dropWalk()
            // the player comes in at the room's door, and a few steps into the room
            puppet?.let { sim.actors.remove(it) }
            puppet = if (i < 0) null else world.area(feeds[i].cam.area).exits["door"]?.let { sim.spawnAt(feeds[i].cam.area, it, autonomous = false, model = heroModel()) }
            puppet?.let { stepIn(it) }
        } else { onArrive = null; bringHero(was) }
    }

    private var onArrive: (() -> Unit)? = null

    /** Shows one of the cameras, picked at random. */
    fun selectRandom() = select(feeds[rnd.nextInt(feeds.size)].cam.id)

    /** Fill the whole screen with the picture, cropping what does not fit, in place of letterboxing it (the title
     *  screen, which has to look right on any shape of screen, either way up). */
    var cover = false
        set(v) { field = v; if (width > 0) onSizeChanged(width, height, width, height) }

    /** The title screen's look: the whole picture soaked red, as if seen through blood. */
    var bloodTint = false
    private val bloodPaint = Paint().apply { color = 0xFFD02020.toInt(); xfermode = android.graphics.PorterDuffXfermode(android.graphics.PorterDuff.Mode.MULTIPLY) }
    private val bloodGlow = Paint().apply { color = 0x30FF0000 }

    /** Puts the zombies with these model ids in the current room, away from the door, to shuffle about slowly. */
    fun setZombies(ids: List<String>) {
        lurkers.forEach { sim.actors.remove(it) }; lurkers.clear(); bumped = false; calm = 1f
        val all = lurkSprites?.models ?: return
        if (current < 0) return
        val area = world.area(feeds[current].cam.area); val door = puppet?.pos ?: area.exits["door"]
        for (id in ids) {
            val model = all.firstOrNull { it.id == id } ?: continue
            var best = area.nav.randomPoint(rnd)
            if (door != null) repeat(10) { val p = area.nav.randomPoint(rnd); if (p.dist(door) > best.dist(door) && rnd.nextFloat() < 0.8f) best = p }
            lurkers.add(sim.spawnAt(area.id, best, autonomous = true, model = model).also {
                it.pace = 0.35f; it.timer = rnd.nextFloat() * 4f
                val t = rnd.nextFloat() * 6.2832f; it.facing = Vec2(kotlin.math.cos(t), kotlin.math.sin(t))
            })
        }
    }

    /** The dead on this room's floor: figures that lie where they fell and do nothing. */
    private val corpses = HashMap<Actor, Folk?>()
    fun setBodies(bodies: List<com.logie.brink.engine.Body>) {
        corpses.keys.forEach { sim.actors.remove(it) }; corpses.clear()
        if (current < 0) return
        val area = world.area(feeds[current].cam.area)
        for (b in bodies) {
            val set = if (b.human) folkSprites else lurkSprites
            val model = set?.models?.firstOrNull { it.id == b.model } ?: continue
            val a = sim.spawnAt(area.id, Vec2(b.x, b.y), autonomous = false, model = model)
            corpses[a] = if (b.human) Folk(set.rollLook(b.model, kotlin.random.Random(b.look.toLong())), 1f) else null
        }
    }
    /** Where the zombie with model [id] is on the floor right now. */
    fun zombieSpot(id: String, skip: Int = 0): Vec2? = lurkers.filter { it.model.id == id }.getOrNull(skip)?.pos
    /** Where the room's people are standing, in the order they were put there. */
    fun peopleSpots(): List<Vec2> = folk.keys.sortedBy { it.id }.map { it.pos }

    /** Puts these survivors in the current room, standing about. */
    fun setPeople(people: List<Survivor>, approach: Boolean = false) {
        folk.keys.forEach { sim.actors.remove(it) }; folk.clear(); comer = null; chase = 0f
        val set = folkSprites ?: return
        if (current < 0) return
        val area = world.area(feeds[current].cam.area); val door = puppet?.pos ?: area.exits["door"]
        for (s in people) {
            val model = set.models.firstOrNull { it.id == s.modelId } ?: continue
            var best = area.nav.randomPoint(rnd)
            if (door != null) repeat(10) { val p = area.nav.randomPoint(rnd); if (p.dist(door) > best.dist(door) && rnd.nextFloat() < 0.8f) best = p }
            val a = sim.spawnAt(area.id, best, autonomous = true, model = model).also { it.pace = 0.3f; it.timer = 2f + rnd.nextFloat() * 6f }
            if (door != null) { val d = door - best; val l = d.length(); if (l > 1e-3f) a.facing = d * (1f / l) }
            if (approach && s.adult && comer == null) comer = a
            folk[a] = Folk(set.rollLook(s.modelId, kotlin.random.Random(s.lookSeed.toLong())), if (s.adult) 1f else 0.72f)
        }
    }

    /** The survivor who walks up to the player once they have seen them, if this room's people do that. */
    private var comer: Actor? = null
    private var chase = 0f
    /** The room's people stop coming over (the player walked away from the talk). */
    fun standDown() { comer?.pace = 0.3f; comer = null }

    /** Takes one zombie with model [id] out of the room (it has been put down). */
    fun removeZombie(id: String) { lurkers.firstOrNull { it.model.id == id }?.let { sim.actors.remove(it); lurkers.remove(it) } }

    /** Back from a fight: nothing can be bumped into for [seconds]. */
    fun resume(seconds: Float) { bumped = false; calm = seconds; lastFrame = 0L }

    // ---- a scene played on the picture (RaidScene): figures put down and walked by hand
    private val players = ArrayList<Actor>()
    private val sacks = HashSet<Actor>()
    private val sackPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    /** The ground the pictures stand on: the areas, their ways out and the doorways between them. */
    val layout: World get() = world
    /** Takes the scene's figures off the picture; indoors everybody else as well, so the scene has the floor to itself. */
    fun clearCast() {
        players.forEach { sim.actors.remove(it); folk.remove(it); bystanders.remove(it) }; players.clear(); sacks.clear()
        if (interior && !explore) sim.actors.clear()
    }
    /** Puts somebody down at [at] in [area] for a scene, facing [toward] when given: one of the party ([model] in the
     *  humans set, indoors only), or else somebody of the npcs set in the look rolled from [lookSeed]. */
    fun cast(area: String, at: Vec2, model: String, party: Boolean, lookSeed: Int = 0, toward: Vec2? = null): Actor? {
        if (party && !interior) return null
        val pick: com.logie.brink.engine.ActorModel? = if (party) { sprites.models.firstOrNull { it.id == model } }
            else { gangSprites.models.firstOrNull { it.id == model } ?: gangSprites.models.firstOrNull() }
        val m = pick ?: return null
        val a = sim.spawnAt(area, at, autonomous = false, model = m)
        if (toward != null) castFace(a, toward)
        if (!party) folk[a] = Folk(gangSprites.rollLook(m.id, kotlin.random.Random(lookSeed.toLong())), 1f)
        if (!interior) bystanders.add(a)
        players.add(a)
        return a
    }
    /** Walks [a] to [to] at [pace] times the usual speed; false when there is no way there. */
    fun castWalk(a: Actor, to: Vec2, pace: Float = 1f): Boolean { a.pace = pace; return sim.walkTo(a, a.area.nav.snap(to)) }
    /** Turns [a] to face [to]. */
    fun castFace(a: Actor, to: Vec2) { val d = to - a.pos; val l = d.length(); if (l > 1e-3f) a.facing = d * (1f / l) }
    /** [a] carries a sack over the shoulder from now on. */
    fun castSack(a: Actor) { sacks.add(a) }
    /** A sack over the shoulder of somebody carrying off what was taken: drawn in code, lit like the figures. */
    private fun drawSack(canvas: Canvas, foot: Vec2, up: Vec2, len: Float) {
        val side = Vec2(-up.y / len, up.x / len)
        val c = foot + up * 0.7f + side * (len * 0.13f)
        val rx = len * 0.12f; val ry = len * 0.14f
        sackPaint.colorFilter = spritePaint().colorFilter
        sackPaint.color = 0xFF6F5A3E.toInt(); canvas.drawOval(c.x - rx, c.y - ry, c.x + rx, c.y + ry, sackPaint)
        sackPaint.color = 0xFF8A7352.toInt(); canvas.drawOval(c.x - rx * 0.7f, c.y - ry * 0.75f, c.x + rx * 0.2f, c.y + ry * 0.1f, sackPaint)
        sackPaint.color = 0xFF4A3B27.toInt(); canvas.drawCircle(c.x + up.x * 0.15f, c.y + up.y * 0.15f, len * 0.03f, sackPaint)
    }

    /** The figure a tap moves: the player in a house's room, whoever leads in the base's room on show. */
    private fun mover(): Actor? {
        if (explore) return puppet
        if (!interior || current < 0) return null
        val m = heroModel() ?: return null; val area = feeds[current].cam.area
        return sim.actors.firstOrNull { it.model === m && it.area.id == area }
    }

    /** Walks the player's figure to [target] on the current room's floor, then calls [arrived] (at once when already
     *  there or when there is no way). A tap on the floor or a change of room before then cancels it. */
    fun walkTo(target: Vec2, arrived: () -> Unit) {
        val p = mover()
        if (p == null) { arrived(); return }
        val t = p.area.nav.snap(target)
        if (hypot(p.pos.x - t.x, p.pos.y - t.y) < 0.3f || !sim.walkTo(p, t)) { onArrive = null; arrived() } else onArrive = arrived
    }

    /** Walks whoever leads to the floor that looks nearest the point ([fx], [fy]) of the room's picture (fractions of
     *  its width and height: a thing in the room), then calls [arrived]; at once when there is no floor or no figure. */
    fun walkToPlate(fx: Float, fy: Float, arrived: () -> Unit) {
        val feed = feeds.getOrNull(current)
        if (feed == null) { arrived(); return }
        val cam = feed.cam; val at = Vec2(fx * cam.width, fy * cam.height)
        val spot = world.area(cam.area).nav.nearest { cam.toImage(it)?.dist(at) ?: Float.MAX_VALUE }
        if (spot == null) arrived() else walkTo(spot, arrived)
    }

    /** The base's rooms: a tap on the floor walks whoever leads there, as in a house. Off for every other room view. */
    var tapToWalk = false
    /** A tap landed on the doorway named [String] (the exits are named for the room they lead to): true when whoever
     *  shows the room takes the player through it, false to walk there as to any floor. */
    var onDoor: ((String) -> Boolean)? = null
    /** A tap on the floor of a base room: whoever leads walks there, or through the doorway tapped. */
    private fun steerHero(x: Float, y: Float) {
        val cam = feeds[current].cam; val area = world.area(cam.area)
        val n = unlens(x, y)
        val px = Vec2((n[0] + 1f) / 2f * cam.width, (n[1] + 1f) / 2f * cam.height)
        val ground = cam.toArea(px)
        val door = area.exits.entries.filter { it.value.dist(ground) < DOOR_TAP }.minByOrNull { it.value.dist(ground) }?.key
        if (door != null && onDoor?.invoke(door) == true) return
        if (!cam.sees(px, 60f)) return
        val p = mover() ?: return
        onArrive = null
        sim.walkTo(p, area.nav.snap(ground))
    }

    /** Sends the figure the player steers to the ground under a screen point, putting one there if there is none. */
    private fun steer(x: Float, y: Float, floorOnly: Boolean) {
        val cam = feeds[current].cam
        val n = unlens(x, y)
        val px = Vec2((n[0] + 1f) / 2f * cam.width, (n[1] + 1f) / 2f * cam.height)
        if (floorOnly && !cam.sees(px, 60f)) return
        onArrive = null
        val target = world.area(cam.area).nav.snap(cam.toArea(px))
        val p = puppet
        if (p == null || p.area.id != cam.area) {
            p?.let { sim.actors.remove(it) }
            puppet = sim.spawnAt(cam.area, target, autonomous = false, model = if (explore) heroModel() else null)
        } else sim.walkTo(p, target)
    }

    // ---- static: the picture breaks up for STATIC_MS with a burst of radio noise of the same length ----
    private val sounds: android.media.SoundPool? = if (background) null else try {
        android.media.SoundPool.Builder().setMaxStreams(1).setAudioAttributes(android.media.AudioAttributes.Builder()
            .setUsage(android.media.AudioAttributes.USAGE_GAME).setContentType(android.media.AudioAttributes.CONTENT_TYPE_SONIFICATION).build()).build()
    } catch (e: Exception) { null }
    private val staticSound = try { context.assets.openFd("sfx/static.mp3").use { sounds?.load(it, 1) } ?: 0 } catch (e: Exception) { 0 }
    private var staticStream = 0
    private val stopStatic = Runnable { sounds?.stop(staticStream) }

    private fun burst() {
        staticUntil = SystemClock.uptimeMillis() + STATIC_MS
        if (staticSound == 0) return
        removeCallbacks(stopStatic); sounds?.stop(staticStream)
        staticStream = sounds?.play(staticSound, 0.6f, 0.6f, 1, 0, 1f) ?: 0
        postDelayed(stopStatic, STATIC_MS)     // cut with the picture, whatever padding the file carries
    }

    private fun switchTo(index: Int) {
        current = (index + feeds.size) % feeds.size
        burst()
    }

    /**
     * Tap the left / right 10% of the screen for the previous / next camera.
     * Press and hold in the middle to toggle the layer overlay; while it is on, a tap on
     * the ground walks a test zombie there.
     */
    private var heroOff = false
    /** Whether a touch lands on the one standing out front, as this camera shows them. */
    private fun tapped(x: Float, y: Float): Boolean {
        val cam = feeds[current].cam; val n = unlens(x, y)
        return stalkerBox.contains((n[0] + 1f) / 2f * cam.width, (n[1] + 1f) / 2f * cam.height)
    }
    override fun onTouchEvent(e: MotionEvent): Boolean {
        when (e.actionMasked) {
            MotionEvent.ACTION_DOWN -> { downAt = e.eventTime; downX = e.x; downY = e.y }
            MotionEvent.ACTION_UP -> {
                if (hypot(e.x - downX, e.y - downY) > width * 0.04f) return true
                val held = e.eventTime - downAt >= 600
                when {
                    !background && backRect.contains(e.x, e.y) && backRect.contains(downX, downY) -> onBack()
                    !background && e.x < width * EDGE -> step(-1)
                    !background && e.x > width * (1 - EDGE) -> step(1)
                    !interior && !background && stalker != null && current >= 0 && SystemClock.uptimeMillis() - stalkerSeen < 300 && tapped(e.x, e.y) -> goOut()
                    !interior && !background && bodyAt(e.x, e.y) != null -> goOut(bodyAt(e.x, e.y))
                    explore -> if (current >= 0 && feedRect.contains(e.x, e.y)) steer(e.x, e.y, floorOnly = true)
                    held -> { showLayers = !showLayers; if (!showLayers) { puppet?.let { sim.actors.remove(it) }; puppet = null } }
                    showLayers && todRects.any { it.contains(e.x, e.y) } -> {
                        val t = times[todRects.indexOfFirst { it.contains(e.x, e.y) }]
                        if (t != tod) { tod = t; burst() }
                    }
                    tapToWalk && !showLayers && current >= 0 && feedRect.contains(e.x, e.y) -> steerHero(e.x, e.y)
                    showLayers && current >= 0 && feedRect.contains(e.x, e.y) -> steer(e.x, e.y, floorOnly = false)
                }
            }
        }
        return true
    }

    override fun onDraw(canvas: Canvas) {
        val now = SystemClock.uptimeMillis()
        // The property keeps living while the monitor is off: catch up on time spent away
        // (capped), in steps small enough for the walkers.
        var behind = if (lastFrame == 0L) 0f else min(if (explore) 0.25f else MAX_CATCH_UP, (now - lastFrame) / 1000f)
        lastFrame = now
        if (explore && !bumped) {
            calm -= behind
            val p = puppet
            if (calm <= 0f && p != null) lurkers.firstOrNull { sim.touching(it, p) }?.let { z ->
                bumped = true; onArrive = null; dropWalk(); sim.halt(p); sim.halt(z)
                val d = p.pos - z.pos; val l = d.length(); if (l > 1e-3f) { z.facing = d * (1f / l); p.facing = d * (-1f / l) }
                post { onBump?.invoke(z.model.id) }
            }
            // Someone who has the player in front of them comes over; once started they keep coming.
            val c = comer
            if (!bumped && calm <= 0f && p != null && c != null) {
                chase -= behind
                val d = p.pos - c.pos
                if (chase <= 0f && (c.pace > 0.5f || c.facing.x * d.x + c.facing.y * d.y > 0f)) { c.pace = 0.8f; sim.walkTo(c, p.pos); chase = 0.6f }
            }
            if (!bumped && calm <= 0f && p != null) folk.keys.firstOrNull { sim.touching(it, p) }?.let { z ->
                bumped = true; onArrive = null; dropWalk(); sim.halt(p); sim.halt(z)
                val d = p.pos - z.pos; val l = d.length(); if (l > 1e-3f) { z.facing = d * (1f / l); p.facing = d * (-1f / l) }
                val came = z === comer && z.pace > 0.5f
                post { onMeet?.invoke(came) }
            }
        }
        if (bumped) behind = 0f
        if (!interior) { tideTimer -= (now - (if (lastTide == 0L) now else lastTide)) / 1000f; lastTide = now; if (tideTimer <= 0f) { tideTimer = 5f; sim.target = tideTarget() } }
        val lapse = behind
        while (behind > 0f) { val dt = min(0.1f, behind); if (!interior) raiders(dt); sim.update(dt); behind -= dt }
        if (!interior) stage(lapse)
        outHero?.let { h -> val q = quarry; val s = q ?: stalker
            if (h.state == ActorState.WALKING) heroOff = true
            if (s == null) recall()
            else if (sim.touching(h, s) || (heroOff && h.state == ActorState.IDLE)) { heroOff = false; recall(); val f = if (q != null) onSearch else onConfront; post { f?.invoke() } } }
        if (onArrive != null && mover().let { it == null || it.state == ActorState.IDLE }) { val f = onArrive; onArrive = null; f?.invoke() }
        // a walk out that has got there ends after this frame, not inside it
        outWho?.let { if (it.state != ActorState.WALKING) { outClock.removeCallbacks(outEnd); outClock.post(outEnd) } }

        canvas.drawColor(0xFF0B0A10.toInt())
        if (current < 0) { if (showLayers) drawTimeButtons(canvas); postInvalidateOnAnimation(); return }   // a room with no shot
        val feed = feeds[current]; val cam = feed.cam
        feeds.forEach { if (it !== feed) it.unload() }
        val plate = feed.load(tod)
        val sc = scene?.takeIf { it.width == cam.width && it.height == cam.height }
            ?: Bitmap.createBitmap(cam.width, cam.height, Bitmap.Config.ARGB_8888).also { scene = it; sceneCanvas = Canvas(it) }
        val g = sceneCanvas!!                       // from here on: image pixel coordinates
        val far = if (interior) null else placed.getOrNull(extra)
        bodiesShown.clear()
        if (far != null) {
            // a placed camera: its street for the time and the weather, with its lights, snow and prints (StreetPicture)
            g.drawColor(Color.BLACK)
            sceneRect.set(0f, 0f, cam.width.toFloat(), cam.height.toFloat())
            StreetPicture.draw(g, sceneRect, context.assets, far.place, far.state, tod, outlook, far.facts)
        } else if (isDark) g.drawColor(Color.BLACK)     // a camera that is out shows nothing
        else {
            if (!interior && !background && lookedAt != current) { lookedAt = current; onLook?.invoke(current + 1) }
            g.drawBitmap(plate, 0f, 0f, plainPaint)
            if (!interior) drawTrails(g, feed)
            for (s in sim.visibleIn(cam)) drawActor(g, feed, s)
            if (showLayers) drawLayers(g, feed)
        }

        canvas.save()
        canvas.clipRect(feedRect)
        canvas.drawBitmapMesh(sc, MESH_COLS, MESH_ROWS, meshVerts, 0, null, 0, meshPaint)
        if (!interior) {
            if (tod == TimeOfDay.NIGHT) canvas.drawRect(feedRect, irPaint)     // the infrared lamp's hot spot
            if (far == null) RainFx.lying(canvas, feedRect, outlook.cover)      // a hint of snow on the ground; the street views have their own
            RainFx.draw(canvas, feedRect, outlook.rain, now)                    // the season's tint, snow coming down, rain
            if (outlook.cold) { fill.color = 0x30C8E0FF; canvas.drawRect(feedRect, fill) }
            if (outlook.fog) { fill.color = 0xD8B8BCC4.toInt(); canvas.drawRect(feedRect, fill) }
            if (far != null) StreetPicture.halos(canvas, tod, outlook, { x, y -> streetToScreen(x, y) }, feedRect.width() / StreetPicture.W)   // the street lamps through the fog
            // night: brighter with a cast of green once the optics are in, close to black before
            if (tod == TimeOfDay.NIGHT) { fill.color = if (optics) 0x2840FF70 else 0x90000000.toInt(); canvas.drawRect(feedRect, fill) }
        }
        canvas.drawRect(feedRect, vignette)
        canvas.restore()

        if (!interior) drawMonitorEffects(canvas, now)
        if (!background) { drawHud(canvas, cam, now); drawCameraStrip(canvas, now) }
        if (showLayers) drawTimeButtons(canvas)
        if (bloodTint) { canvas.drawRect(0f, 0f, width.toFloat(), height.toFloat(), bloodPaint); canvas.drawRect(feedRect, bloodGlow) }
        postInvalidateOnAnimation()
    }

    private val spritePaints = TimeOfDay.values().map { Paint().apply { isFilterBitmap = false; colorFilter = if (interior) it.indoorFilter else it.filter } }
    private fun spritePaint() = spritePaints[tod.ordinal]
    private val deadPaint = Paint().apply { isFilterBitmap = false; colorFilter = android.graphics.PorterDuffColorFilter(0x70000000, android.graphics.PorterDuff.Mode.SRC_ATOP) }

    private fun drawActor(canvas: Canvas, feed: Feed, s: Sighting) {
        val cam = feed.cam; val a = s.actor; val set = s.view.sprites
        val dead = a in corpses
        val who = folk[a] ?: corpses[a]
        if (a === stalker) { stalkerBox.set(s.view.foot.x - 60f, s.view.head.y - 20f, s.view.foot.x + 60f, s.view.foot.y + 20f); stalkerSeen = SystemClock.uptimeMillis() }
        val sprites = if (a === outHero || a === walker) heroSprites else if (who != null) (folkSprites ?: gangSprites) else if (lurkSprites != null && (dead || a in lurkers)) lurkSprites else this.sprites
        var foot = s.view.foot; var head = if (who == null || who.scale == 1f) s.view.head else foot + (s.view.head - foot) * who.scale
        // A seat can ask for a smaller figure (someone lying on a bed shorter than they are): shrunk about the middle
        // of the posed body, which lies a good third of a body above the frame's foot anchor, so it stays on the bed.
        val k = if (a.pose != null) a.seat?.scale ?: 1f else 1f
        if (k != 1f) { val pivot = foot + (head - foot) * 0.36f; head = pivot + (head - pivot) * k; foot = pivot + (foot - pivot) * k }
        val up = head - foot; val len = up.length()
        if (len < 3f) return
        if (dead && a in streetDead) { bodyBoxes.getOrPut(a) { RectF() }.set(foot.x - len * 0.25f, foot.y - len * 0.45f, foot.x + len, foot.y + len * 0.85f); bodiesShown.add(a) }
        // Affine map from frame pixels to the plate: the frame's foot anchor lands on the
        // actor's foot, and one body height above it lands on the projected head.
        val body = sprites.bodyPx(set)
        val ax = sprites.anchorX; val ay = sprites.anchorY
        val src = floatArrayOf(ax, ay, ax, ay - body, ax + body, ay)
        // the dead lie along the floor: the body runs across the picture, seen from above and so foreshortened
        val dst = if (dead) floatArrayOf(foot.x, foot.y, foot.x + len * 0.78f, foot.y - len * 0.06f, foot.x + len * 0.05f, foot.y + len * 0.7f)
            else floatArrayOf(foot.x, foot.y, head.x, head.y, foot.x - up.y, foot.y + up.x)
        spriteMatrix.setPolyToPoly(src, 0, dst, 0, 3)
        val halfW = len * 0.2f

        val pose = a.pose
        val posed = pose != null && sprites.poseFrame(s.heading, pose, frameSrc)
        if (dead) sprites.frame(2, false, 0f, frameSrc)
        else if (!posed) {
            canvas.drawOval(foot.x - halfW * 1.1f, foot.y - halfW * 0.3f, foot.x + halfW * 1.1f, foot.y + halfW * 0.3f, shadowPaint)
            sprites.frame(s.heading, a.state == ActorState.WALKING, a.phase, frameSrc)
        }
        frameDst.set(0f, 0f, sprites.frameW.toFloat(), sprites.frameH.toFloat())
        canvas.save(); canvas.concat(spriteMatrix)
        val sheet = if (who != null) (if (posed) sprites.poseAtlas(a.model.id, set, who.look) else sprites.atlas(a.model.id, set, who.look))
            else if (posed) sprites.poseAtlas(a.model.id, set) else sprites.atlas(a.model.id, set)
        if (a === marked && scanner && !dead) {
            // the scanner's mark: the figure again, a little larger and breathing, in irradiated green
            val k = 1.06f + 0.05f * kotlin.math.sin(SystemClock.uptimeMillis() / 260.0).toFloat()
            canvas.save(); canvas.scale(k, k, sprites.anchorX, sprites.anchorY - sprites.bodyPx(set) / 2f)
            greenPaint.alpha = 120; canvas.drawBitmap(sheet, frameSrc, frameDst, greenPaint); canvas.restore()
        }
        // one of the party who has lost a hand or a foot: the frame is drawn less it, with a dressing on the stump
        val lost = if (who == null && !dead && (sprites === heroSprites || (interior && sprites === this.sprites))) maimed(a.model.id) else emptySet()
        if (lost.isEmpty()) canvas.drawBitmap(sheet, frameSrc, frameDst, if (dead) deadPaint else spritePaint())
        else StumpPainter.draw(canvas, sheet, frameSrc, frameDst, spritePaint(), StumpPainter.of(lost, a.model.id, s.heading, frameSrc, sprites.frameW, body, if (posed) pose else null), sprites.anchorX, sprites.anchorY)
        canvas.restore()
        if (a in sacks) drawSack(canvas, foot, up, len)

        // Repaint whatever scenery this actor is standing behind.
        actorBounds.set(frameDst); spriteMatrix.mapRect(actorBounds)
        actorBounds.union(foot.x - halfW * 1.1f, foot.y - halfW * 0.3f, foot.x + halfW * 1.1f, foot.y + halfW * 0.3f)
        cam.occluders.forEachIndexed { i, o ->
            if (o.hides(foot, a.seat.takeIf { posed }) && actorBounds.intersects(o.minX, o.minY, o.maxX, o.maxY)) {
                canvas.save(); canvas.clipRect(actorBounds)
                canvas.drawPath(feed.cutouts[i], feed.platePaint)
                canvas.restore()
            }
        }
    }

    // ---- the marks in the snow out front: [trails] as the camera on show sees them, on the walkable ground it shows

    /** One trail's marks on this camera's plate, and how they are painted. */
    private class Drawn(val marks: SnowMarks.Marks, val dark: Int, val light: Int, val strength: Float)
    private var drawnKey: List<Any>? = null
    private var drawn: List<Drawn> = emptyList()

    /** The trails the camera on show looks at, pressed into the ground of its plate under whoever walks there. */
    private fun drawTrails(g: Canvas, feed: Feed) {
        if (trails.isEmpty()) { drawn = emptyList(); drawnKey = null; return }
        val key = listOf(current, trails, trails.map { it.age })
        if (key != drawnKey) { drawnKey = key; drawn = trailMarks(feed.cam) }
        if (drawn.isEmpty()) return
        val dim = if (tod == TimeOfDay.NIGHT) 0.6f else 1f
        g.save(); g.clipPath(feed.groundPath)
        for (d in drawn) SnowMarks.paint(g, d.marks, d.dark, d.light, d.strength * dim)
        g.restore()
    }

    /**
     * The marks of each trail [cam] looks at, in its plate's pixels: prints from the front door to the kerb and back
     * for the household's own; up the drive to the door and away again for a stranger's at the door, or along the
     * street; the dead's drag-marks along the street; blood on the path or at the kerb. Each way runs over walkable
     * ground, by the area's own routes between its exits.
     */
    private fun trailMarks(cam: Camera): List<Drawn> {
        val area = world.area(cam.area)
        if (!area.metric) return emptyList()
        val ground = SnowMarks.Ground { p -> cam.toImage(p) }
        val w = cam.width.toFloat(); val h = cam.height.toFloat()
        val keep = { p: Vec2 -> cam.toImage(p)?.let { it.x in -40f..w + 40f && it.y in -40f..h + 40f } == true }
        /** The way through the exits [names], in order, over walkable ground. */
        fun route(vararg names: String): List<Vec2> {
            val at = names.mapNotNull { area.exits[it] }
            if (at.size < 2) return emptyList()
            val out = arrayListOf(area.nav.snap(at[0]))
            for (i in 1 until at.size) out += area.nav.path(out.last(), at[i]) ?: return emptyList()
            return out
        }
        val out = ArrayList<Drawn>()
        for ((n, t) in trails.withIndex()) {
            if (t.spot.area != cam.area || (current + 1) !in t.spot.cameras) continue
            val m = SnowMarks.Marks(); val grow = SnowMarks.size(t.age)
            when (t.kind) {
                com.logie.brink.engine.Marks.OWN, com.logie.brink.engine.Marks.STRANGER -> {
                    val (there, back) = when {
                        t.spot != com.logie.brink.engine.Spot.DOOR -> route("street_w", "street_e", "street_far") to emptyList()
                        t.kind == com.logie.brink.engine.Marks.OWN -> route("door", "walk", "kerb") to route("kerb", "walk", "door")
                        else -> route("apron", "drive", "walk", "door") to route("door", "walk", "drive", "apron")
                    }
                    // the two ways keep to their own side of the path, so the walk there and the walk back are two lines of prints
                    SnowMarks.steps(m, ground, there, if (back.isEmpty()) STREET_APART else TRAIL_APART, grow, keep, TRAIL_LEAST)
                    SnowMarks.steps(m, ground, back, TRAIL_APART, grow, keep, TRAIL_LEAST)
                }
                com.logie.brink.engine.Marks.DEAD -> SnowMarks.drag(m, ground, route("street_w", "street_e", "street_far").let { if (t.up) it else it.reversed() }, grow, n * 7919 + 3, keep, TRAIL_LEAST)
                com.logie.brink.engine.Marks.BLOOD -> (area.exits[if (t.spot == com.logie.brink.engine.Spot.DOOR) "walk" else "kerb"])?.let { SnowMarks.blood(m, ground, area.nav.snap(it), n * 7919 + 5, keep) }
            }
            if (m.isEmpty) continue
            val blood = t.kind == com.logie.brink.engine.Marks.BLOOD
            out += Drawn(m, if (blood) BLOOD_DARK else PRINT_DARK, if (blood) BLOOD_LIGHT else PRINT_LIGHT, SnowMarks.strength(t.age))
        }
        return out
    }

    private fun drawLayers(canvas: Canvas, feed: Feed) {
        fill.color = 0x4040E060; canvas.drawPath(feed.groundPath, fill)
        stroke.strokeWidth = 2f
        feed.cam.occluders.forEachIndexed { i, o ->
            stroke.color = if (o.alwaysFront) 0xFF30A0FF.toInt() else 0xFFFF40E0.toInt()
            canvas.drawPath(feed.cutouts[i], stroke)
            if (o.base.size > 1) {
                stroke.color = 0xFFFFE030.toInt()
                for (k in 0 until o.base.size - 1) canvas.drawLine(o.base[k].x, o.base[k].y, o.base[k + 1].x, o.base[k + 1].y, stroke)
            }
        }
        stroke.color = 0xFFFF3030.toInt(); stroke.strokeWidth = 2f
        canvas.drawLine(0f, feed.cam.horizonY(0f), feed.cam.width.toFloat(), feed.cam.horizonY(feed.cam.width.toFloat()), stroke)
        fill.color = Color.WHITE
        for (p in world.area(feed.cam.area).exits.values) feed.cam.toImage(p)?.let { canvas.drawCircle(it.x, it.y, 7f, fill) }
    }

    private fun drawMonitorEffects(canvas: Canvas, now: Long) {
        canvas.drawRect(feedRect, scanPaint)
        // Faint rolling grain, and a burst of static right after switching feeds.
        val burst = now < staticUntil
        // in a storm the picture comes and goes under static, without ever cutting out
        val storm = if (outlook.rain == com.logie.brink.engine.Rain.STORM) (150 * kotlin.math.max(0.0, kotlin.math.sin(now / 900.0) * kotlin.math.sin(now / 2300.0 + 1.0))).toInt() + 25 else 0
        // a placed camera's picture breaks up the same way, the more the farther it is from the base; one that is out is all static
        val weak = if (isDark) 235 else placed.getOrNull(extra)?.let { ((1f - it.signal) * (150f + 90f * kotlin.math.sin(now / 700.0).toFloat())).toInt().coerceIn(0, 235) } ?: 0
        noisePaint.alpha = if (burst) 235 else maxOf(storm, weak, if (tod == TimeOfDay.NIGHT) 40 else 14)
        val m = Matrix().apply {
            setRectToRect(RectF(0f, 0f, noise.width.toFloat(), noise.height.toFloat()), feedRect, Matrix.ScaleToFit.FILL)
            preTranslate(-rnd.nextInt(40).toFloat(), -rnd.nextInt(30).toFloat()); preScale(1.3f, 1.3f)
        }
        canvas.save(); canvas.clipRect(feedRect); canvas.drawBitmap(noise, m, noisePaint); canvas.restore()
    }

    /** The wordmark in the corner of every feed, as security cameras stamp theirs. */
    private val mark: Bitmap? = try { context.assets.open("brand/brink_mark.png").use { BitmapFactory.decodeStream(it) } } catch (e: java.io.IOException) { null }
    private val markPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { isFilterBitmap = true; alpha = 215 }
    private val markDst = RectF()

    private fun drawHud(canvas: Canvas, cam: Camera, now: Long) {
        val u = feedRect.height() / 28f
        mark?.let {
            val h = u * 1.9f; val w = h * it.width / it.height
            markDst.set(feedRect.left + u * 0.5f, feedRect.top + u * 0.5f, feedRect.left + u * 0.5f + w, feedRect.top + u * 0.5f + h)
            canvas.drawBitmap(it, null, markDst, markPaint)
        }
        hud.textSize = u; hud.setShadowLayer(u * 0.12f, 0f, 0f, Color.BLACK)
        hud.textAlign = Paint.Align.RIGHT
        val far = if (interior) null else placed.getOrNull(extra)
        canvas.drawText(if (interior) cam.name else if (far != null) "CAM %02d  %s".format(feeds.size + extra + 1, far.name.uppercase()) else "CAM %02d  %s".format(current + 1, cam.name), feedRect.right - u, feedRect.top + u * 1.6f, hud)
        clockTime.timeInMillis = System.currentTimeMillis(); clockTime.set(Calendar.HOUR_OF_DAY, tod.hour)
        canvas.drawText(clock.format(clockTime.time), feedRect.right - u, feedRect.top + u * 2.9f, hud)
        hud.textAlign = Paint.Align.LEFT
        canvas.drawText("< Back", feedRect.left + u, feedRect.bottom - u * 0.8f, hud)
        // what the street says about going out, read off the picture for whoever is watching
        if (!interior) { hud.textSize = u * 0.85f
            val lines: List<String> = if (far != null) listOf("Signal ${(far.signal * 100).toInt()}%") + far.lines
                else if (isDark) listOf("No signal. This camera is out until it is mended (Camp > Cameras).")
                else outlook.read(vague, scanner) + (if (outlook.fog) emptyList() else tracks + notes[current + 1].orEmpty()) + (if (stalker != null) listOf(lurkLine) else emptyList()) + log.map { "Overnight: $it" }
            fun alarm(line: String) = line.startsWith("Armed") || line.startsWith("Blood") || line.startsWith("No signal") || line == lurkLine
            // the warnings first, and only a few lines at once so the picture stays clear: the rest take their turn
            val ranked = lines.sortedByDescending { alarm(it) }
            val pages = (ranked.size + NOTE_LINES - 1) / NOTE_LINES
            val page = if (pages > 1) ((now / NOTE_PAGE_MS) % pages).toInt() else 0
            val shown = ranked.drop(page * NOTE_LINES).take(NOTE_LINES)
            var row = 0
            for (line in shown) { hud.color = if (alarm(line)) 0xFFFF7060.toInt() else 0xFFE8E6F0.toInt()
                for (part in wrap(line.uppercase(), 66)) { canvas.drawText(part, feedRect.left + u, feedRect.top + u * (4.4f + row * 1.25f), hud); row++ } }
            if (pages > 1) { hud.color = 0xFFA8A6B8.toInt()
                canvas.drawText("+${ranked.size - shown.size} MORE  ${page + 1}/$pages", feedRect.left + u, feedRect.top + u * (4.4f + row * 1.25f), hud) }
            if (isDark) { hud.textAlign = Paint.Align.CENTER; hud.textSize = u * 2.2f; hud.color = 0xFFFF7060.toInt()
                canvas.drawText("NO SIGNAL", feedRect.centerX(), feedRect.centerY(), hud); hud.textAlign = Paint.Align.LEFT }
            hud.color = 0xFFE8E6F0.toInt() }
        hud.clearShadowLayer()
    }

    private fun drawTimeButtons(canvas: Canvas) {
        val u = feedRect.height() / 28f
        hud.textSize = u * 0.8f; hud.textAlign = Paint.Align.CENTER
        todRects.forEachIndexed { i, r ->
            val on = times[i] == tod
            fill.color = if (on) 0xCCE8E6F0.toInt() else 0x99141226.toInt(); canvas.drawRoundRect(r, u * 0.3f, u * 0.3f, fill)
            stroke.color = 0xFFE8E6F0.toInt(); stroke.strokeWidth = u * 0.08f; canvas.drawRoundRect(r, u * 0.3f, u * 0.3f, stroke)
            hud.color = if (on) 0xFF14122A.toInt() else 0xFFE8E6F0.toInt()
            canvas.drawText(times[i].label, r.centerX(), r.centerY() + u * 0.28f, hud)
        }
        hud.color = 0xFFE8E6F0.toInt()
    }

    /** One lamp per camera that blinks on motion (tapping the left or right edge switches feed). */
    private fun drawCameraStrip(canvas: Canvas, now: Long) {
        val u = feedRect.height() / 28f
        hud.textSize = u * 1.6f; hud.textAlign = Paint.Align.CENTER; hud.alpha = 150
        hud.setShadowLayer(u * 0.12f, 0f, 0f, Color.BLACK)
        hud.alpha = 255; hud.clearShadowLayer()
        // the base's cameras, then the placed ones (teal); one that is out does not report movement
        val count = feeds.size + (if (interior) 0 else placed.size); val on = if (!interior && extra >= 0) feeds.size + extra else current
        val gap = u * 1.3f; val x0 = feedRect.centerX() - gap * (count - 1) / 2; val y = feedRect.bottom - u * 1.1f
        for (i in 0 until count) {
            val motion = i < feeds.size && (i + 1) !in dark && sim.motionIn(feeds[i].cam)
            fill.color = when {
                motion && now / 350 % 2 == 0L -> 0xFFE03030.toInt()
                i == on -> 0xFFE8E6F0.toInt()
                i >= feeds.size -> 0xA03FC8B4.toInt()
                else -> 0x80706C88.toInt()
            }
            canvas.drawCircle(x0 + i * gap, y, if (i == on) u * 0.36f else u * 0.24f, fill)
        }
    }

    private companion object {
        /** Fraction of the screen width at each side that switches cameras. */
        const val EDGE = 0.10f
        /** Fisheye strength: how far the corners are pulled in relative to the edge midpoints. */
        const val LENS_K = 0.15f
        const val MESH_COLS = 24
        const val MESH_ROWS = 18
        const val ZOMBIES = 8
        /** Longest stretch of away time simulated on return, seconds. */
        const val MAX_CATCH_UP = 180f
        /** Length of the static burst on a feed change, in milliseconds; sfx/static.mp3 is trimmed to it. */
        const val STATIC_MS = 260L
        /** Longest walk to a way out before the picture changes, seconds; and how far into a room a figure comes, metres. */
        const val WALK_OUT = 0.7f
        const val STEP_IN = 1.3f
        /** How near a doorway (metres on the floor) a tap in a base room has to land to go through it. */
        const val DOOR_TAP = 0.9f
        /** How far to the side of a route a trail's prints keep (metres), so the way there and the way back are apart. */
        const val TRAIL_APART = 0.35f
        /** A stranger walking along the street keeps this far (metres) off the line the dead are dragged along. */
        const val STREET_APART = 1.1f
        /** The least length (plate pixels) a print far off is drawn at, so that it still reads as one. */
        const val TRAIL_LEAST = 26f
        /** Snow pressed down in a print, and pushed up round it; blood on snow, and the snow it has seeped into. */
        const val PRINT_DARK = 0xE8707A8E.toInt()
        const val PRINT_LIGHT = 0xD8F0F3F8.toInt()
        const val BLOOD_DARK = 0xF0801018.toInt()
        const val BLOOD_LIGHT = 0x90C89098.toInt()
        /** The most of the reading shown at once on a camera; the rest takes its turn every [NOTE_PAGE_MS]. */
        const val NOTE_LINES = 3
        const val NOTE_PAGE_MS = 5000L
        /** How far apart (body heights) the household keep where they stop in the rooms, and where they come in. */
        const val APART = 0.7f

        /** Breaks [s] at its spaces into rows of at most [width] letters. */
        fun wrap(s: String, width: Int): List<String> {
            if (s.length <= width) return listOf(s)
            val rows = ArrayList<String>(); var row = StringBuilder()
            for (w in s.split(' ')) {
                if (row.isNotEmpty() && row.length + 1 + w.length > width) { rows.add(row.toString()); row = StringBuilder() }
                if (row.isNotEmpty()) row.append(' ')
                row.append(w)
            }
            if (row.isNotEmpty()) rows.add(row.toString())
            return rows
        }

        fun pathOf(poly: Polygon) = Path().apply {
            moveTo(poly[0].x, poly[0].y)
            for (k in 1 until poly.size) lineTo(poly[k].x, poly[k].y)
            close()
        }
    }
}

/** Time of day of the camera plates. Evening is the original shot; the rest are baked variants. */
enum class TimeOfDay(val label: String, val suffix: String, val hour: Int, sat: Float, scale: FloatArray, offset: FloatArray) {
    MORNING("MORNING", "_morning", 7, 0.95f, floatArrayOf(1.12f, 1.05f, 0.97f), floatArrayOf(12f, 6f, 4f)),
    DAY("DAY", "_day", 13, 1.12f, floatArrayOf(1.20f, 1.18f, 1.00f), floatArrayOf(6f, 6f, 0f)),
    EVENING("EVENING", "", 19, 1f, floatArrayOf(1f, 1f, 1f), floatArrayOf(0f, 0f, 0f)),
    NIGHT("NIGHT", "_night", 1, 0f, floatArrayOf(1.0f, 1.0f, 1.0f), floatArrayOf(0f, 0f, 0f)),
    /** Rooms only: night with the room's light on. */
    NIGHTLIGHT("NIGHT + LIGHT", "_nightlight", 22, 0.9f, floatArrayOf(0.85f, 0.74f, 0.58f), floatArrayOf(0f, 0f, 0f));

    /** Tints actors to match the plate's lighting; null leaves them as drawn. */
    val filter: ColorMatrixColorFilter? = if (suffix.isEmpty()) null else matrix(sat, scale, offset)

    /** The same for actors indoors: drained and slightly green-grey like the gritty room plates, and at night
     *  dark blue rather than infrared. */
    val indoorFilter: ColorMatrixColorFilter =
        if (suffix == "_night") matrix(0.4f, floatArrayOf(0.26f, 0.33f, 0.46f), floatArrayOf(0f, 0f, 4f))
        else matrix(sat * 0.75f, floatArrayOf(scale[0] * 0.93f, scale[1] * 0.95f, scale[2] * 0.91f), offset)
}

private fun matrix(sat: Float, scale: FloatArray, offset: FloatArray) = ColorMatrixColorFilter(ColorMatrix().apply {
    setSaturation(sat)
    postConcat(ColorMatrix(floatArrayOf(
        scale[0], 0f, 0f, 0f, offset[0],
        0f, scale[1], 0f, 0f, offset[1],
        0f, 0f, scale[2], 0f, offset[2],
        0f, 0f, 0f, 1f, 0f)))
})
