package com.logie.brink

import android.content.res.Configuration
import android.graphics.Canvas
import android.graphics.Matrix
import android.graphics.RectF
import android.os.Looper
import android.os.SystemClock
import android.view.KeyEvent
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import com.logie.brink.engine.Actor
import com.logie.brink.engine.Game
import com.logie.brink.engine.MapHouse
import com.logie.brink.engine.Nerve
import com.logie.brink.engine.Vec2
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.android.controller.ActivityController
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import org.robolectric.annotation.LooperMode
import java.time.Duration

/**
 * The real [MainActivity] under Robolectric, played through with touches and the Back key the way a player would:
 * a new run, the base, the camp sheet and its entries, a trip to a house and home again, the end of a day, a save
 * taken up again after a rotation and a recreated activity, and Back from every screen. Every frame is drawn (to
 * Robolectric's shadow canvas: nothing is rendered, but each view's onDraw runs, and the game's views move on in
 * onDraw), and the main looper's clock is stepped between frames so animations, Choreographer callbacks and posted
 * work all run. Any exception on the main thread fails the test, and so does a screen that never gives way.
 *
 * Where a button is is read from the view that draws it (its private rectangles, by reflection), so the taps land
 * where a finger would.
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.LEGACY)
@LooperMode(LooperMode.Mode.PAUSED)
@Config(qualifiers = "w800dp-h360dp-land-xhdpi")
class PlayThroughTest {
    private lateinit var controller: ActivityController<MainActivity>
    private val activity get() = controller.get()
    private val decor get() = activity.window.decorView as ViewGroup
    private val game: Game get() = field(activity, "game")
    /** What the play-through went through, for the report on failure. */
    private val trail = ArrayList<String>()
    private fun log(s: String) { trail.add(s); println("PLAY: $s") }

    // ---- time and frames

    /** One frame: the window is drawn (the game's views do their work in onDraw), then the clock moves [ms] on. A
     *  fresh canvas each time: the shadow canvas keeps a record of everything drawn on it, which would only grow. */
    private fun frame(ms: Long = FRAME_MS) {
        val d = decor
        if (d.width > 0 && d.height > 0) d.draw(Canvas())
        shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(ms))
        if (sampling && ++frames % 8 == 0) sampleSprites()
    }
    private fun run(ms: Long) { var t = 0L; while (t < ms) { frame(); t += FRAME_MS } }

    // ---- what is on screen

    private fun all(v: View = decor): List<View> = if (v is ViewGroup) listOf(v) + (0 until v.childCount).flatMap { all(v.getChildAt(it)) } else listOf(v)
    private fun shown(): List<View> = all().filter { it.isShown && it.width > 0 }
    private inline fun <reified T : View> find(): T? = shown().filterIsInstance<T>().lastOrNull()
    private inline fun <reified T : View> showing(): Boolean = find<T>() != null
    private fun describe() = shown().filter { it !is ViewGroup }.joinToString { it.javaClass.simpleName + (prompt(it)?.let { p -> "(${p.first}: ${p.second})" } ?: "") } +
        "\n  after: " + trail.takeLast(12).joinToString(" | ")
    private inline fun <reified T : View> assertShowing(step: String) {
        settle()
        assertTrue("$step: expected ${T::class.java.simpleName}, on screen: ${describe()}", showing<T>())
        log("$step: ${T::class.java.simpleName}")
    }
    /** Nothing up but [T], no sheet over it. */
    private inline fun <reified T : View> assertClear(step: String) {
        assertShowing<T>(step)
        assertTrue("$step: a sheet is still up: ${describe()}", sheet() == null)
    }

    @Suppress("UNCHECKED_CAST")
    private fun <T> field(o: Any, name: String): T {
        var c: Class<*>? = o.javaClass
        while (c != null) { try { return c.getDeclaredField(name).apply { isAccessible = true }.get(o) as T } catch (e: NoSuchFieldException) { c = c.superclass } }
        throw NoSuchFieldException("${o.javaClass.simpleName}.$name")
    }
    /** A view's rectangles kept in a list or an array. */
    private fun rects(o: Any, name: String): List<RectF> = when (val r = field<Any>(o, name)) { is Array<*> -> r.map { it as RectF }; else -> (r as List<*>).map { it as RectF } }
    @Suppress("UNCHECKED_CAST")
    private fun <T> call(o: Any, name: String, vararg args: Any): T {
        val m = o.javaClass.declaredMethods.first { it.name == name && it.parameterCount == args.size }
        return m.apply { isAccessible = true }.invoke(o, *args) as T
    }
    /** A sheet with choices on screen ([PromptView] or [TalkView]): its title and options. */
    private fun prompt(v: View): Pair<String, List<String>>? = when (v) {
        is PromptView -> field<String>(v, "title") to field(v, "options")
        is TalkView -> field<String>(v, "who") to field(v, "options")
        else -> null
    }
    private fun sheet(): View? = shown().lastOrNull { it is PromptView || it is TalkView }

    // ---- input

    private fun touch(action: Int, x: Float, y: Float, down: Long) {
        val e = MotionEvent.obtain(down, SystemClock.uptimeMillis(), action, x, y, 0)
        activity.dispatchTouchEvent(e); e.recycle()
    }
    /** A tap at a point on the window: down, a frame, up. */
    private fun tap(x: Float, y: Float) {
        val down = SystemClock.uptimeMillis()
        touch(MotionEvent.ACTION_DOWN, x, y, down); frame(); touch(MotionEvent.ACTION_UP, x, y, down); frame()
    }
    /** A tap on the middle of [r], a rectangle in [v]'s own coordinates. */
    private fun tap(v: View, r: RectF) { val at = IntArray(2); v.getLocationInWindow(at); tap(at[0] + r.centerX(), at[1] + r.centerY()) }
    private fun tap(v: View, rect: String) = tap(v, field<RectF>(v, rect))
    private fun back() {
        log("Back")
        activity.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_BACK))
        activity.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_UP, KeyEvent.KEYCODE_BACK))
        run(600)
    }

    /** Tutorial cards and curtains out of the way: each card's button tapped, each curtain and fade waited out. */
    private fun settle() {
        var t = 0L; var quiet = 0L
        while (quiet < 600L) {
            if (t > 30_000L) fail("Never settled: ${describe()}")
            val card = shown().filterIsInstance<TutorialCard>().lastOrNull()
            if (card != null) { quiet = 0L; run(250); log("tutorial card"); tap(card, "ok") }
            else if (shown().any { it is Curtain || it is FadeView }) { quiet = 0L; frame() }
            else { frame(); quiet += FRAME_MS }
            t += FRAME_MS
        }
    }

    /** Picks the option starting with [label] on the sheet on screen. */
    private fun choose(label: String) {
        settle()
        val v = sheet() ?: fail("No sheet to choose \"$label\" on; on screen: ${describe()}") as Nothing
        val (title, options) = prompt(v)!!
        val i = options.indexOfFirst { it.startsWith(label) }
        assertTrue("\"$label\" is not offered on $title: $options", i >= 0)
        pick(v, i)
        settle()
    }
    /** Picks option [i] on [v]: a talk is tapped through to its last line first. */
    private fun pick(v: View, i: Int) {
        val (title, options) = prompt(v)!!
        log("$title > ${options[i]}")
        if (v is TalkView) {
            var n = 0
            while (!call<Boolean>(v, "getLast") || options.size < 2) {
                if (!v.isShown || n++ > 60) return
                tap(v.width / 2f, v.height * 0.9f); run(200)
            }
            run(300)
        }
        tap(v, rects(v, "rects")[i])
    }

    /**
     * Plays on until [done], answering whatever comes up the way a cautious player would: tutorial cards closed, a
     * fight fought (attack, and stop the swing), a lock or a stare-down stopped, the walk's end tapped, and a sheet
     * answered with the first of [prefer] it offers, else its first option that can be had.
     */
    private fun drive(what: String, ms: Long = 180_000L, prefer: List<String> = PREFER, done: () -> Boolean) {
        var t = 0L
        while (!done()) {
            if (t > ms) fail("Stuck: never got to $what; on screen: ${describe()}")
            val card = shown().filterIsInstance<TutorialCard>().lastOrNull()
            val s = sheet()
            when {
                card != null -> { run(250); log("tutorial card"); tap(card, "ok") }
                shown().any { it is Curtain || it is FadeView } -> frame()
                find<TimingView>() != null -> { run(700); log("timing bar"); find<TimingView>()?.let { tap(it.width / 2f, it.height / 2f) }; run(1500) }
                s != null -> {
                    run(250)
                    val options = prompt(s)!!.second
                    val i = prefer.firstNotNullOfOrNull { p -> options.indexOfFirst { it.startsWith(p) }.takeIf { it >= 0 } }
                        ?: options.indexOfFirst { !it.contains("(nothing") && !it.contains("not enough") && !it.startsWith("Ask") && !it.contains("needs") }.takeIf { it >= 0 } ?: 0
                    pick(s, i); run(300)
                }
                find<BattleView>() != null -> fight()
                find<ExpeditionView>()?.let { field<Any>(it, "phase").toString() in listOf("ARRIVED", "FELL") } == true -> {
                    run(400); log("walk over: ${field<Any>(find<ExpeditionView>()!!, "phase")}"); val e = find<ExpeditionView>()!!; tap(e.width / 2f, e.height / 2f)
                }
                else -> frame()
            }
            t += FRAME_MS
        }
    }

    /** A fight to its end, fought the way a player does: a tap starts a swing on whoever is marked, and the next tap
     *  stops it once the marker is in the gold (else in the zone on its way back); the story between is tapped along,
     *  and the end tapped away. */
    private fun fight() {
        log("fight")
        var t = 0L
        while (true) {
            val b = find<BattleView>() ?: return
            if (t > 180_000L) fail("A fight that never ends: ${describe()}")
            if (field<Long>(b, "swingStart") != 0L && field<Long>(b, "swingStop") == 0L) {
                val now = SystemClock.uptimeMillis()
                val sweep = call<Float>(b, "getSweep"); val st = call<Float>(b, "swingT", now)
                val grade = Nerve.swing(call(b, "swingAt", now), Nerve.bounce(st, sweep), call(b, "getWits"))
                if (grade == 2 || (grade == 1 && st > sweep * 1.2f)) { quickTap(b.width / 2f, b.height * 0.3f); log("swing: ${if (grade == 2) "gold" else "hit"}") }
                frame(16); t += 16
            } else {
                // high in the middle: not on the command rows, so it is an attack (or the story tapped along)
                quickTap(b.width / 2f, b.height * 0.3f); run(160); t += 160
            }
        }
    }
    /** A tap with no frame between down and up, for where the moment counts. */
    private fun quickTap(x: Float, y: Float) { val down = SystemClock.uptimeMillis(); touch(MotionEvent.ACTION_DOWN, x, y, down); touch(MotionEvent.ACTION_UP, x, y, down) }

    // ---- the parts of the play-through

    private fun base(): BaseView = find() ?: fail("No base on screen: ${describe()}") as Nothing
    private fun rooms(): FeedView = field(activity, "rooms")
    private fun heroActor(feed: FeedView): Actor? =
        field<List<Actor>>(field(feed, "sim"), "actors").firstOrNull { it.model.id == game.player.growth.id && it.visible }

    /** A tap on the floor of the base's room walks Leon there. */
    private fun tapToMove() {
        val feed = rooms()
        val leon = heroActor(feed) ?: fail("Leon is not in the room on show: ${describe()}") as Nothing
        for ((fx, fy) in listOf(0.5f to 0.8f, 0.35f to 0.75f, 0.65f to 0.75f, 0.5f to 0.65f, 0.3f to 0.9f, 0.7f to 0.9f)) {
            val was = Vec2(leon.pos.x, leon.pos.y)
            tap(feed.width * fx, feed.height * fy)
            if (!showing<BaseView>() || sheet() != null) { settle(); continue }
            run(2500)
            if (leon.pos.dist(was) > 0.2f) { log("Leon walked from $was to ${leon.pos}"); return }
        }
        fail("No tap on the floor moved Leon; on screen: ${describe()}")
    }

    /** STATUS, the character sheet from it, and Back from each. */
    private fun status() {
        tap(base(), "menuRect")
        assertShowing<StatusView>("STATUS")
        val st = find<StatusView>()!!
        tapDesign(st, 137f, 180f)                         // the player's panel opens the character sheet
        assertShowing<StatsView>("character sheet")
        back(); assertShowing<StatusView>("Back from the character sheet")
        back(); assertClear<BaseView>("Back from STATUS")
    }
    /** A tap on the status screen at a point of its 1440x1080 design grid. */
    private fun tapDesign(st: StatusView, x: Float, y: Float) { val p = floatArrayOf(x, y); field<Matrix>(st, "m").mapPoints(p); tap(p[0], p[1]) }

    /** The camp sheet, and each of its entries in turn. */
    private fun camp(): View { tap(base(), "campRect"); settle(); val s = sheet(); assertTrue("CAMP: ${describe()}", s != null && prompt(s)!!.first.startsWith("Camp")); log("camp sheet"); return s!! }
    private fun campEntries() {
        camp(); back(); assertTrue("Back over the camp sheet leaves it up", sheet() != null); choose("Close"); assertClear<BaseView>("camp sheet closed")
        camp(); choose("People"); assertShowing<PeopleView>("Camp > People")
        back(); assertTrue("Back from People goes back to the camp sheet: ${describe()}", sheet()?.let { prompt(it)!!.first.startsWith("Camp") } == true)
        choose("Help"); assertShowing<HelpView>("Camp > Help")
        val help = find<HelpView>()!!
        tap(help, rects(help, "rects").first()); settle(); assertShowing<HelpView>("a help card read and closed")
        back(); assertTrue("Back from Help goes back to the camp sheet", sheet()?.let { prompt(it)!!.first.startsWith("Camp") } == true)
        choose("Cameras"); assertTrue("Camp > Cameras", sheet()?.let { prompt(it)!!.first == "Cameras" } == true)
        choose("Back"); choose("Jobs"); ok()
        choose("Journal"); choose("Factions"); choose("Back"); choose("Back")
        choose("Close"); assertClear<BaseView>("camp sheet closed")
        // the monitors, from the CAMERAS button
        tap(base(), "camRect"); assertShowing<FeedView>("CAMERAS")
        val feed = find<FeedView>()!!; tap(feed.width * 0.97f, feed.height * 0.5f); run(800); assertShowing<FeedView>("next camera")
        back(); assertClear<BaseView>("Back from the cameras")
    }
    /** Picks the first option on the sheet on screen, whatever it says (OK on a notice). */
    private fun ok() { settle(); val v = sheet() ?: return; pick(v, 0); settle() }

    /** Through the doorways to the room that keeps the stash, and the stash opened from its shelf. */
    private fun stash() {
        val target = listOf("kitchen", "laundry")
        var hops = 0
        while (game.walk.room.id !in target) {
            if (hops++ > 8) fail("Could not walk to the kitchen: in ${game.walk.room.id}")
            val b = base()
            val items = field<List<Any>>(b, "items")
            val path = firstStep(game.walk.room.id, "kitchen")
            val item = items.firstOrNull { field<List<com.logie.brink.engine.Room>>(it, "rooms").any { r -> r.id == path } } ?: items.first()
            tap(b, field<RectF>(item, "rect")); run(300)
            field<List<com.logie.brink.engine.Room>?>(b, "ways")?.let { ways -> val i = ways.indexOfFirst { it.id == path }.coerceAtLeast(0); tap(b, rects(b, "wayRects")[i]) }
            drive("the next room", 20_000L) { field<Long>(b, "fadeStart") == 0L && field<Long>(b, "leaving") == 0L && sheet() == null }
            log("walked to ${game.walk.room.id}")
        }
        val b = base()
        val dot = field<List<Any>>(b, "dots").first { BaseUse.of(game.walk.room.id, field<com.logie.brink.engine.Fixture>(it, "fixture").id).contains(BaseUse.STASH) }
        tap(b, field<RectF>(dot, "hit"))
        drive("the shelf's panel", 20_000L) { field<Any?>(b, "shown") != null }
        run(400); tap(b, rects(b, "actionRects").first())
        assertShowing<StashView>("the stash")
        back(); assertClear<BaseView>("Back from the stash")
    }
    /** The room next to [from] on the way to [to], by the base's doors. */
    private fun firstStep(from: String, to: String): String {
        val house = game.walk.house; val start = house.room(from); val goal = house.room(to)
        val prev = HashMap<com.logie.brink.engine.Room, com.logie.brink.engine.Room>(); val todo = ArrayDeque(listOf(start)); prev[start] = start
        while (todo.isNotEmpty()) { val r = todo.removeFirst(); for (d in r.doors) if (d !in prev) { prev[d] = r; todo.addLast(d) } }
        var r = goal; while (prev[r] !== start && prev[r] != null && r !== start) r = prev[r]!!
        return r.id
    }

    /** STATUS > MAP, the nearest house that has rooms picked, its trip planned and GO: the loadout. */
    private fun planTrip(): MapHouse {
        tap(base(), "menuRect"); assertShowing<StatusView>("STATUS")
        val st = find<StatusView>()!!
        tapDesign(st, 490f + 906f / 4 * 1.5f, 67f)                      // the MAP tab
        val n = game.neighborhood
        val house = n.houses.filter { !it.base && n.plan(it) != null && n.tripTo(it) != null }.minByOrNull { n.tripTo(it)!!.metres }
            ?: fail("No house can be walked to") as Nothing
        val box = call<RectF>(st, "getMapBox"); val k = call<Float>(st, "mapScale")
        val cx = field<Float>(st, "mapCx"); val cy = field<Float>(st, "mapCy")
        tapDesign(st, box.centerX() + (house.cx - cx) * k, box.centerY() + (house.cy - cy) * k)
        assertEquals("the house tapped on the map is picked", house, field<MapHouse?>(st, "selHouse"))
        var card = call<RectF>(st, "cardRect")
        call<RectF>(st, "tripButton", card).let { tapDesign(st, it.centerX(), it.centerY()) }
        assertEquals("a trip is planned", house, game.trip?.house)
        card = call(st, "cardRect")
        log("trip planned to house ${house.number}")
        call<RectF>(st, "goButton", card).let { tapDesign(st, it.centerX(), it.centerY()) }
        assertShowing<LoadoutView>("GO: the loadout")
        return house
    }

    /** In a house: each thing searched until something has been taken, room by room. */
    private fun loot(): Boolean {
        val menu = find<HouseView>() ?: fail("Not in a house: ${describe()}") as Nothing
        val visit = field<com.logie.brink.engine.HouseVisit>(menu, "visit")
        val had = game.inventory.count
        repeat(visit.rooms.size) { roomNo ->
            for (i in field<List<Any>>(menu, "dots").indices) {
                if (!menu.isShown) return game.inventory.count > had
                val dot = field<List<Any>>(menu, "dots").getOrNull(i) ?: break
                log("search ${field<com.logie.brink.engine.Fixture>(dot, "fixture").name} in ${visit.room.name}")
                tap(menu, field<RectF>(dot, "hit"))
                drive("the panel of a thing searched", 30_000L) { (field<Any?>(menu, "shown") != null && sheet() == null) || !menu.isShown || field<Any?>(menu, "heading") == null && field<Any?>(menu, "shown") == null && sheet() == null && !showing<BattleView>() }
                if (!menu.isShown) {
                    drive("back in the house, or home", 60_000L) { (find<HouseView>() === menu || showing<BaseView>()) && sheet() == null && !showing<BattleView>() && shown().none { it is Curtain } }
                    if (!menu.isShown) return false                 // went down, and was dragged home
                }
                run(400)
                val actions = field<List<String>>(menu, "actions")
                if (field<Any?>(menu, "shown") != null) {
                    val take = actions.indexOfFirst { it.startsWith("Take") }
                    if (take >= 0) { log(actions[take]); tap(menu, rects(menu, "actionRects")[take]); run(400) }
                    if (field<Any?>(menu, "shown") != null) { tap(menu, "closeRect"); run(500) }
                }
                if (game.inventory.count > had) return true
            }
            if (visit.rooms.size > 1 && roomNo < visit.rooms.size - 1) {
                tap(menu, "nextRect")
                drive("the next room of the house", 20_000L) { field<Long>(menu, "fadeStart") == 0L && field<Long>(menu, "leaving") == 0L && sheet() == null && !showing<BattleView>() }
                log("room: ${visit.room.name}")
            }
        }
        return game.inventory.count > had
    }

    // ---- sprite memory

    /** Set while [longSession] measures: every eighth frame counts the decoded sprite atlases held. */
    private var sampling = false
    private var frames = 0
    private var spritePeak = 0L
    private var spritePeakCount = 0

    /**
     * Every distinct bitmap held by a sprite set or sprite cache (an object of a class whose name has "Sprite" in it)
     * that the activity, or anything static in the app, can still reach, and the bytes they take. Found by walking the
     * app's own objects by reflection, so it counts the same thing whatever the caches look like.
     */
    private fun spriteBitmaps(): Pair<Int, Long> {
        val seen = java.util.IdentityHashMap<Any, Boolean>()
        val held = java.util.IdentityHashMap<android.graphics.Bitmap, Boolean>()
        val todo = ArrayDeque<Pair<Any, Boolean>>()
        fun push(o: Any?, inside: Boolean) { if (o != null && seen.put(o, true) == null) todo.addLast(o to inside) }
        push(activity, false)
        for (name in STATIC_SPRITES)
            try {
                // a Kotlin object keeps its properties in static fields
                for (f in Class.forName(name).declaredFields) if (java.lang.reflect.Modifier.isStatic(f.modifiers) && !f.type.isPrimitive) push(f.apply { isAccessible = true }.get(null), true)
            } catch (e: ReflectiveOperationException) { }
        while (todo.isNotEmpty()) {
            val (o, was) = todo.removeFirst()
            val c = o.javaClass
            val inside = was || c.name.startsWith("com.logie.brink.") && "Sprite" in c.simpleName
            when (o) {
                is android.graphics.Bitmap -> if (inside) held[o] = true
                is ViewGroup -> { for (i in 0 until o.childCount) push(o.getChildAt(i), inside); fields(o, inside, ::push) }
                is Array<*> -> o.forEach { push(it, inside) }
                is Map<*, *> -> o.forEach { (k, v) -> push(k, inside); push(v, inside) }
                is Collection<*> -> o.toList().forEach { push(it, inside) }
                is android.util.LruCache<*, *> -> o.snapshot().forEach { (k, v) -> push(k, inside); push(v, inside) }
                is Lazy<*> -> if (o.isInitialized()) push(o.value, inside)
                is java.lang.ref.Reference<*> -> push(o.get(), inside)
                else -> fields(o, inside, ::push)
            }
        }
        return held.size to held.keys.sumOf { it.width.toLong() * it.height * (if (it.config == android.graphics.Bitmap.Config.RGB_565) 2 else 4) }
    }
    /** The fields of [o] declared by the app's own classes (the game's model, in the engine, holds no bitmaps). */
    private fun fields(o: Any, inside: Boolean, push: (Any?, Boolean) -> Unit) {
        var c: Class<*>? = o.javaClass
        while (c != null && c.name.startsWith("com.logie.brink.") && !c.name.startsWith("com.logie.brink.engine.")) {
            for (f in c.declaredFields) if (!java.lang.reflect.Modifier.isStatic(f.modifiers) && !f.type.isPrimitive) push(f.apply { isAccessible = true }.get(o), inside)
            c = c.superclass
        }
    }
    private fun sampleSprites() {
        val (n, bytes) = spriteBitmaps()
        if (bytes > spritePeak) { spritePeak = bytes; spritePeakCount = n }
    }

    /** One trip as the play-through makes it, with no Back pressed on the way: false when it ended at the base before the house was searched. */
    private fun trip(): Boolean {
        planTrip()
        tap(find<LoadoutView>()!!, "goRect"); log("GO")
        drive("the way out", 30_000L, prefer = emptyList()) { sheet()?.let { prompt(it)!!.first == "Which way" } == true }
        drive("the house", prefer = PREFER) { (showing<HouseView>() || showing<BaseView>()) && sheet() == null && !showing<BattleView>() && shown().none { it is Curtain } }
        if (showing<BaseView>()) { assertClear<BaseView>("went down on the way: home"); return false }
        loot()
        drive("the house, settled", 60_000L) { (showing<HouseView>() || showing<BaseView>()) && sheet() == null && !showing<BattleView>() && shown().none { it is Curtain } }
        if (showing<BaseView>()) { assertClear<BaseView>("went down in the house: home"); return false }
        // out of the house; a tap on the way out that something else took (a fight, a meeting) is made again
        var tries = 0
        while (!(showing<BaseView>() && sheet() == null && shown().none { it is Curtain })) {
            if (tries++ > 6) fail("Could not leave the house: ${describe()}")
            val menu = find<HouseView>()
            if (menu != null && sheet() == null && !showing<BattleView>() && shown().none { it is TutorialCard }) {
                if (field<Any?>(menu, "shown") != null) { tap(menu, "closeRect"); run(500) }
                tap(menu, "leaveRect"); run(1500)
            }
            drive("home", prefer = listOf("Leave it as it is", "Walk straight in") + PREFER) {
                (showing<BaseView>() || showing<HouseView>()) && sheet() == null && !showing<BattleView>() && shown().none { it is Curtain || it is FadeView || it is TutorialCard }
            }
        }
        assertClear<BaseView>("home")
        return true
    }

    /** Every camera, a while on each. */
    private fun cameras() {
        tap(base(), "camRect"); assertShowing<FeedView>("CAMERAS")
        repeat(7) { val feed = find<FeedView>()!!; run(1500); tap(feed.width * 0.97f, feed.height * 0.5f) }
        back(); assertClear<BaseView>("Back from the cameras")
    }

    /**
     * A long session, for the memory the sprites take: three days of the cameras watched, the base walked about, trips
     * made (with whatever is met and fought on the way) and nights slept. Prints the most bytes of decoded sprite
     * atlases ever held at once.
     */
    @Test fun longSession() {
        Updater::class.java.getDeclaredField("lastCheck").apply { isAccessible = true }.set(Updater, SystemClock.elapsedRealtime().coerceAtLeast(1L))
        controller = Robolectric.buildActivity(MainActivity::class.java).setup()
        Sprites.clear(); Sprites.resetStats()
        sampling = true
        run(1000)
        val start = find<StartView>()!!
        tap(start.width / 2f, start.height * 0.74f)
        assertClear<BaseView>("new game")
        var trips = 0
        repeat(3) {
            cameras()
            tapToMove()
            repeat(2) { if (trip()) trips++ }
            cameras()
            val night = game.camp.day
            camp(); val bed = sheet()!!; pick(bed, prompt(bed)!!.second.indexOfFirst { it.startsWith("Sleep") || it.startsWith("Go to bed") })
            drive("the next morning", prefer = PREFER) { game.camp.day > night && showing<BaseView>() && sheet() == null && shown().none { it is Curtain } }
            assertClear<BaseView>("day ${game.camp.day}")
        }
        sampleSprites()
        val (n, now) = spriteBitmaps()
        println("SPRITE MEMORY: peak $spritePeak bytes (${"%.1f".format(spritePeak / 1048576.0)} MiB) in $spritePeakCount bitmaps; " +
            "at the end $now bytes in $n; $trips trips, day ${game.camp.day}")
        println("SPRITE CACHE: peak ${Sprites.peakBytes} bytes of a ${Sprites.budget}-byte budget, ${Sprites.decodes} atlases decoded")
        assertTrue("a trip got to a house and back", trips > 0)
        // the one cache holds them all, within its budget
        assertTrue("sprite bytes held at most the budget: $spritePeak > ${Sprites.budget}", spritePeak <= Sprites.budget)
        // and a small budget does not have it decoding the same atlases over and over (about a hundred is usual)
        assertTrue("${Sprites.decodes} atlases decoded", Sprites.decodes < 600)
    }

    // ---- the play-through

    @Test fun playThrough() {
        // no look at the release for an update: the test stays off the network
        Updater::class.java.getDeclaredField("lastCheck").apply { isAccessible = true }.set(Updater, SystemClock.elapsedRealtime().coerceAtLeast(1L))
        controller = Robolectric.buildActivity(MainActivity::class.java).setup()
        run(1000)
        assertTrue("title screen", showing<StartView>())

        // a new game
        val start = find<StartView>()!!
        tap(start.width / 2f, start.height * 0.74f)
        assertClear<BaseView>("new game")
        assertEquals(1, game.camp.day)

        tapToMove()
        status()
        campEntries()
        stash()

        // the loadout, Back from it, and again to go
        planTrip()
        back(); assertShowing<StatusView>("Back from the loadout")
        back(); assertClear<BaseView>("Back from STATUS")
        // a trip: out of the front door, the way picked, the road walked (whatever is met on it), into the house,
        // something taken, and home again. Going down on the road or in the house ends it at the base; then it is tried again.
        var made = false
        for (attempt in 1..4) {
            planTrip()
            val house = game.trip!!.house
            val day = game.camp.day; val hour = game.camp.hour
            tap(find<LoadoutView>()!!, "goRect"); log("GO")
            drive("the way out", 30_000L, prefer = emptyList()) { sheet()?.let { prompt(it)!!.first == "Which way" } == true }
            back(); assertTrue("Back does not drop the choice of way", sheet() != null)
            drive("the house", prefer = PREFER) { (showing<HouseView>() || showing<BaseView>()) && sheet() == null && !showing<BattleView>() && shown().none { it is Curtain } }
            if (showing<BaseView>()) { assertClear<BaseView>("went down on the way to house ${house.number}: home"); continue }
            log("in house ${house.number}")
            back(); assertTrue("Back in a house does nothing: ${describe()}", showing<HouseView>() || showing<BattleView>())
            drive("the house, settled", 60_000L) { (showing<HouseView>() || showing<BaseView>()) && sheet() == null && !showing<BattleView>() && shown().none { it is Curtain } }
            if (showing<BaseView>()) { assertClear<BaseView>("went down in house ${house.number}: home"); continue }
            // the bag, opened in the house, and Back from it
            tap(find<HouseView>()!!, "itemsRect"); assertShowing<StatusView>("ITEMS in house ${house.number}")
            back(); assertTrue("Back from the bag in a house: ${describe()}", showing<HouseView>() || showing<BattleView>())
            val took = loot()
            if (showing<BaseView>()) { assertClear<BaseView>("went down in house ${house.number}: home"); continue }
            assertTrue("something was found to take in house ${house.number}", took)
            val menu = find<HouseView>()!!
            tap(menu, "leaveRect")
            drive("home", prefer = listOf("Leave it as it is", "Walk straight in") + PREFER) { showing<BaseView>() && sheet() == null && shown().none { it is Curtain } }
            assertClear<BaseView>("home from house ${house.number}")
            assertTrue("the trip took time", game.camp.day > day || game.camp.hour.ordinal > hour.ordinal)
            made = true; break
        }
        assertTrue("a trip got to a house and back", made)

        // to bed: the next morning
        val night = game.camp.day
        camp(); val bed = sheet()!!; pick(bed, prompt(bed)!!.second.indexOfFirst { it.startsWith("Sleep") || it.startsWith("Go to bed") })
        run(500); assertTrue("the night's curtain is down: ${describe()}", showing<Curtain>())
        back(); assertTrue("Back while the curtain is down does not leave the game", !activity.isFinishing)
        drive("the next morning", prefer = PREFER) { game.camp.day > night && showing<BaseView>() && sheet() == null && shown().none { it is Curtain } }
        assertClear<BaseView>("day ${game.camp.day}")

        // a rotation (the activity takes it without being recreated), then the activity recreated, and the save taken up
        val savedDay = game.camp.day; val savedHour = game.camp.hour; val savedBag = game.inventory.count
        RuntimeEnvironment.setQualifiers("+port")
        controller.configurationChange(Configuration(activity.resources.configuration).apply { orientation = Configuration.ORIENTATION_PORTRAIT })
        run(1000); assertClear<BaseView>("rotated to portrait")
        tap(base(), "menuRect"); assertShowing<StatusView>("STATUS upright"); back(); assertClear<BaseView>("Back from STATUS upright")
        RuntimeEnvironment.setQualifiers("+land")
        controller.configurationChange(Configuration(activity.resources.configuration).apply { orientation = Configuration.ORIENTATION_LANDSCAPE })
        run(1000); assertClear<BaseView>("rotated back")
        controller.pause(); controller.resume(); run(300)                 // leaving the app writes the run
        controller.recreate(); run(1500)
        assertShowing<StartView>("recreated: the title screen")
        val again = find<StartView>()!!
        assertNotNull("the run is offered to go on with", field<String?>(again, "saved"))
        tap(again, "goRect")
        drive("the saved run", 30_000L) { showing<BaseView>() && sheet() == null }
        assertClear<BaseView>("the save taken up")
        assertEquals("day after loading", savedDay, game.camp.day)
        assertEquals("time of day after loading", savedHour, game.camp.hour)
        assertEquals("bag after loading", savedBag, game.inventory.count)

        // Back at the base leaves the app
        back()
        assertTrue("Back at the base leaves the game", activity.isFinishing)
    }

    @Test fun backOnTheTitleScreen() {
        Updater::class.java.getDeclaredField("lastCheck").apply { isAccessible = true }.set(Updater, SystemClock.elapsedRealtime().coerceAtLeast(1L))
        controller = Robolectric.buildActivity(MainActivity::class.java).setup()
        run(800)
        assertTrue(showing<StartView>())
        back()
        assertTrue("Back on the title screen leaves the game", activity.isFinishing)
    }

    /** A house room asks for whoever stands in it at its own pitch ("lowmid" too); the zombies in it must draw at it. */
    @Test fun everySpriteSetDrawsAtEveryPitch() {
        val assets = RuntimeEnvironment.getApplication().assets
        for ((dir, index) in listOf("zombies" to "zombies.json", "humans" to "humans.json", "npcs" to "npcs.json")) {
            val set = ZombieSprites(assets, dir, index)
            for (pitch in listOf("low", "lowmid", "mid", "high")) {
                assertTrue("$dir $pitch", set.bodyPx(pitch) > 0f)
                assertEquals("$dir $pitch", set.frameH * 8, set.atlas(set.models.first().id, pitch).height)
            }
        }
    }

    private companion object {
        const val FRAME_MS = 32L
        /** App-wide holders of sprites (Kotlin objects), walked as well as the activity. */
        val STATIC_SPRITES = listOf("com.logie.brink.Sprites")
        /** What a cautious player answers when it is offered. */
        val PREFER = listOf("OK", "Sleep", "Leave it as it is", "Walk straight in", "Leave them", "Leave", "Go on", "Keep going", "Go round",
            "Stay in", "Go back in", "Send them on", "Turn them away", "Hide", "Leave it up", "Put it down", "Fight")
    }
}
