package com.logie.brink

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Path
import android.graphics.PorterDuff
import android.graphics.PorterDuffColorFilter
import android.graphics.Rect
import android.graphics.RectF
import android.graphics.Shader
import android.graphics.Typeface
import android.os.SystemClock
import android.view.MotionEvent
import android.view.View
import com.logie.brink.engine.Battle
import com.logie.brink.engine.BattleEvent
import com.logie.brink.engine.BattleState
import com.logie.brink.engine.Game
import com.logie.brink.engine.Nerve
import com.logie.brink.engine.Player
import kotlin.math.abs
import kotlin.math.min
import kotlin.math.sin

/**
 * A turn-based fight in the manner of the old console role-playing games: the zombies stand on the left, the player on
 * the right, windows along the bottom for the zombies, the commands and the player's health, and a line of text on top
 * for whatever just happened. The engine ([Battle]) settles each turn at once and hands back the events; this view
 * plays them back one at a time, with the attacker stepping forward, the target flashing and the damage floating up.
 * The scenery is painted in code for now.
 */
class BattleView(context: Context, private val game: Game, private val battle: Battle, private val stage: Stage? = null, private val onDone: (BattleState) -> Unit) : View(context) {
    /** A room to fight in: its picture, and where each side stands on it ([x, y, h] as shares of the picture: the feet,
     *  and how tall somebody is there), two spots for the player's side and four for the other. */
    class Stage(val plate: Bitmap, val players: List<FloatArray>, val enemies: List<FloatArray>) {
        companion object {
            /** The stage for the room pictured as [art] (assets/house_rooms), or null when it has no spots. */
            fun of(context: Context, art: String): Stage? = try {
                val all = org.json.JSONObject(context.assets.open("house_rooms/stands.json").use { it.readBytes().toString(Charsets.UTF_8) })
                val o = all.optJSONObject(art)
                if (o == null) null else {
                    fun spots(key: String) = o.getJSONArray(key).let { a -> List(a.length()) { i -> a.getJSONArray(i).let { p -> FloatArray(3) { p.getDouble(it).toFloat() } } } }
                    val opts = android.graphics.BitmapFactory.Options().apply { inPreferredConfig = Bitmap.Config.RGB_565; inScaled = false }
                    Stage(context.assets.open("house_rooms/$art.webp").use { android.graphics.BitmapFactory.decodeStream(it, null, opts)!! }, spots("p"), spots("e"))
                }
            } catch (e: Exception) { null }
        }
    }
    // the picture fitted to the screen the way the house shows it, then slid up so the lowest feet clear the windows
    private var plateS = 1f
    private var plateLeft = 0f
    private var plateTop = 0f
    private var slide = 0f
    private var opened = 0L
    private fun spot(p: FloatArray) = (plateLeft + p[0] * PLATE_W * plateS) to (plateTop - slide + p[1] * PLATE_H * plateS)
    private var nowMs = 0L
    /** 0 to 1 over the opening moment of the fight, easing out. */
    private fun ease(from: Long): Float { val t = ((nowMs - from) / OPENING).coerceIn(0f, 1f); return 1f - (1f - t) * (1f - t) }

    private val zombies = ZombieSprites(context.assets)
    private val humans = ZombieSprites(context.assets, "humans", "humans.json")
    private val npcs by lazy { ZombieSprites(context.assets, "npcs", "npcs.json") }
    private val looks = HashMap<Int, com.logie.brink.engine.Look>()
    private val playerModel = game.player.growth.id
    private val ally = battle.ally
    private var shownAlly = ally?.health ?: 0
    private val allyFoot get() = stage?.let { spot(it.players[1]) } ?: (width * 0.90f to fieldH * 0.66f)

    private enum class Menu { COMMAND, ITEM, NONE }
    private var menu = Menu.NONE
    private var cmd = 0
    private var target = 0

    private val queue = ArrayDeque<BattleEvent>()
    private var event: BattleEvent? = null
    private var eventStart = 0L
    private var lastDraw = 0L
    private var ended = false
    private var endedAt = 0L

    // what the bars show, easing towards the numbers the events carry
    private var shownPlayer = game.player.health.toFloat()
    private var goalPlayer = shownPlayer
    private val shownEnemy = FloatArray(battle.enemies.size) { battle.enemies[it].maxHp.toFloat() }
    private val goalEnemy = FloatArray(battle.enemies.size) { shownEnemy[it] }
    private val fadeStart = LongArray(battle.enemies.size)       // when each zombie started to fall; 0 while standing
    private var message = ""

    /** What the victory brought besides experience, for its card. */
    private val gains = ArrayList<String>()
    private class Popup(val text: String, val enemy: Int, val start: Long, val color: Int)
    private val popups = ArrayList<Popup>()

    private val windowRects = Array(3) { RectF() }               // zombies, commands, player
    private val rowRects = ArrayList<RectF>()
    private val enemyRects = Array(battle.enemies.size) { RectF() }
    private val nameRects = Array(battle.enemies.size) { RectF() }
    private var u = 1f
    private var fieldH = 1f
    private var backdrop: Bitmap? = null

    private val fill = Paint(Paint.ANTI_ALIAS_FLAG)
    private val stroke = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE }
    private val text = Paint(Paint.ANTI_ALIAS_FLAG).apply { typeface = Ui.type; color = Ui.FG }
    private val sprite = Paint().apply { isFilterBitmap = false }
    private val flashWhite = Paint().apply { isFilterBitmap = false; colorFilter = PorterDuffColorFilter(0xCCFFFFFF.toInt(), PorterDuff.Mode.SRC_ATOP) }
    private val fallen = Paint().apply { isFilterBitmap = false; colorFilter = PorterDuffColorFilter(0x70000000, PorterDuff.Mode.SRC_ATOP) }
    private val flashRed = Paint().apply { isFilterBitmap = false; colorFilter = PorterDuffColorFilter(0x99FF2020.toInt(), PorterDuff.Mode.SRC_ATOP) }
    private val plateFilter = Paint().apply { isFilterBitmap = false }
    private val src = Rect()
    private val dst = RectF()
    private val path = Path()

    init { enqueue(battle.start(wait = false)) }

    // The swing: once a target is picked a marker crosses a short bar, and where it is stopped grades the blow.
    private var swingStart = 0L
    private var swingTarget = 0
    private fun startSwing(target: Int, now: Long) { swingTarget = target; swingStart = now; this.target = target }
    private fun swingT(now: Long) = (now - swingStart) / 1000f
    // agility slows the marker, intellect widens the zone
    private val sweep get() = Nerve.SWING * Nerve.poise(game.player)
    private val wits get() = Nerve.wits(game.player)
    private fun swingAt(now: Long) = Nerve.marker(swingT(now), sweep)
    /** Whoever a plain tap goes for: the last one struck while it stands, else the first standing. */
    private fun mark() = if (target in battle.living) target else battle.living.first()
    // the stop: the zone flashes what the blow was worth and the bar snaps shut before it lands
    private var swingStop = 0L
    private var swingGrade = 0
    private var swingHeld = 0f
    private var swingBounce = 0
    private fun stopSwing(grade: Int, now: Long) { if (swingStop != 0L) return; swingStop = now; swingGrade = grade; swingHeld = swingAt(now); swingBounce = Nerve.bounce(swingT(now), sweep) }
    private var goldBlow = false
    private var freezeLeft = 0L
    private var shakeStart = 0L
    private fun finishSwing(grade: Int) { swingStop = 0L; goldBlow = grade == 2; swingStart = 0L; enqueue(battle.attack(swingTarget, grade)) }

    private fun enqueue(events: List<BattleEvent>) { queue.addAll(events); menu = Menu.NONE }

    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
        u = min(w, h) / 22f
        val band = h * 0.30f
        fieldH = h - band
        val top = fieldH + u * 0.3f; val bottom = h - u * 0.4f
        windowRects[0].set(u * 0.4f, top, w * 0.37f, bottom)
        windowRects[1].set(w * 0.37f + u * 0.3f, top, w * 0.62f, bottom)
        windowRects[2].set(w * 0.62f + u * 0.3f, top, w - u * 0.4f, bottom)
        if (stage == null) backdrop = paintBackdrop(w, fieldH.toInt())
        else {
            plateS = min(w / PLATE_W, h / PLATE_H); plateLeft = (w - PLATE_W * plateS) / 2f; plateTop = (h - PLATE_H * plateS) / 2f
            val used = stage.enemies.take(battle.enemies.size.coerceAtLeast(1)) + stage.players.take(if (ally == null) 1 else 2)
            val low = plateTop + used.maxOf { it[1] } * PLATE_H * plateS + u * 0.8f
            val high = plateTop + used.minOf { it[1] - it[2] } * PLATE_H * plateS - u * 0.4f
            slide = (low - fieldH).coerceAtLeast(0f).coerceAtMost(high.coerceAtLeast(0f))
        }
    }

    // ---------------------------------------------------------------- scenery

    /** A dusk street: sky, a row of dark houses on the horizon, a road running away from the player. */
    private fun paintBackdrop(w: Int, h: Int): Bitmap {
        val bmp = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888); val c = Canvas(bmp)
        val horizon = h * 0.46f
        fill.shader = LinearGradient(0f, 0f, 0f, horizon, intArrayOf(0xFF120C28.toInt(), 0xFF3A1F44.toInt(), 0xFFC4623A.toInt()), floatArrayOf(0f, 0.6f, 1f), Shader.TileMode.CLAMP)
        c.drawRect(0f, 0f, w.toFloat(), horizon + 2f, fill)
        fill.shader = null
        // a low moon, in the sky right of the message panel (drawMessage spans 0.12 to 0.88 of the width), so none of it is hidden
        val mx = (w * 0.88f + w) / 2f; val my = horizon * 0.42f
        fill.color = 0xFFF2D9A8.toInt(); c.drawCircle(mx, my, u * 1.7f, fill)
        fill.color = 0x22F2D9A8; c.drawCircle(mx, my, u * 2.8f, fill)
        // the houses along the far side of the street, as silhouettes
        val rnd = java.util.Random(11)
        var x = -u
        while (x < w) {
            val bw = u * (3.2f + rnd.nextFloat() * 2.4f); val bh = u * (1.8f + rnd.nextFloat() * 1.6f)
            fill.color = 0xFF150E1C.toInt(); c.drawRect(x, horizon - bh, x + bw, horizon + 2f, fill)
            path.reset(); path.moveTo(x - u * 0.3f, horizon - bh); path.lineTo(x + bw / 2, horizon - bh - u * 1.0f); path.lineTo(x + bw + u * 0.3f, horizon - bh); path.close()
            c.drawPath(path, fill)
            if (rnd.nextFloat() < 0.35f) { fill.color = 0xFFE0A040.toInt(); c.drawRect(x + bw * 0.3f, horizon - bh * 0.6f, x + bw * 0.3f + u * 0.5f, horizon - bh * 0.6f + u * 0.6f, fill) }
            x += bw + u * (0.3f + rnd.nextFloat() * 1.2f)
        }
        // trees
        fill.color = 0xFF0E0A14.toInt()
        for (i in 0 until 7) { val tx = w * (0.05f + 0.15f * i + rnd.nextFloat() * 0.05f); c.drawCircle(tx, horizon - u * 1.2f, u * (1.0f + rnd.nextFloat() * 0.7f), fill); c.drawRect(tx - u * 0.12f, horizon - u * 1.2f, tx + u * 0.12f, horizon + 2f, fill) }
        // the ground: grass either side, a road in the middle running to the horizon
        fill.shader = LinearGradient(0f, horizon, 0f, h.toFloat(), 0xFF2A2A1C.toInt(), 0xFF141008.toInt(), Shader.TileMode.CLAMP)
        c.drawRect(0f, horizon, w.toFloat(), h.toFloat(), fill); fill.shader = null
        path.reset(); path.moveTo(w * 0.42f, horizon); path.lineTo(w * 0.58f, horizon); path.lineTo(w * 1.12f, h.toFloat()); path.lineTo(-w * 0.12f, h.toFloat()); path.close()
        fill.shader = LinearGradient(0f, horizon, 0f, h.toFloat(), 0xFF3C3A48.toInt(), 0xFF1C1A24.toInt(), Shader.TileMode.CLAMP)
        c.drawPath(path, fill); fill.shader = null
        stroke.color = 0xFFC9B26A.toInt(); stroke.strokeWidth = u * 0.12f
        for (i in 0 until 6) {                                  // dashes of the centre line, longer as they come closer
            val t0 = i / 6f; val t1 = t0 + 0.09f
            fun y(t: Float) = horizon + (h - horizon) * t * t
            c.drawLine(w * 0.5f, y(t0), w * 0.5f, y(t1.coerceAtMost(1f)), stroke.also { it.strokeWidth = u * (0.05f + 0.25f * t0) })
        }
        // fog on the horizon
        fill.shader = LinearGradient(0f, horizon - u * 1.5f, 0f, horizon + u * 2.5f, intArrayOf(0x00C4A0B0, 0x55B8A0B0, 0x00C4A0B0), floatArrayOf(0f, 0.5f, 1f), Shader.TileMode.CLAMP)
        c.drawRect(0f, horizon - u * 1.5f, w.toFloat(), horizon + u * 2.5f, fill); fill.shader = null
        return bmp
    }

    // ---------------------------------------------------------------- positions

    /** Where zombie [i] stands: its feet, as pixels. */
    private fun enemyFoot(i: Int): Pair<Float, Float> {
        val n = battle.enemies.size
        if (stage != null) return spot(stage.enemies[i % stage.enemies.size])
        val (fx, fy) = if (n == 1) 0.27f to 0.80f else FORMATION[i % FORMATION.size]
        return width * fx to fieldH * fy
    }
    private val playerFoot get() = stage?.let { spot(it.players[0]) } ?: (width * 0.76f to fieldH * 0.80f)
    /** Screen pixels per sprite pixel for the zombie, the player (-1) or the companion ([Battle.ALLY]). */
    private fun scaleOf(who: Int, footY: Float): Float {
        if (stage == null) return scaleAt(footY) * (if (who >= 0) 1f else 1.08f)
        val p = if (who >= 0) stage.enemies[who % stage.enemies.size] else stage.players[if (who == -1) 0 else 1]
        return p[2] * PLATE_H * plateS / TALL
    }
    private fun footOf(who: Int) = if (who >= 0) enemyFoot(who) else if (who == -1) playerFoot else allyFoot
    /** The step [who] takes towards [at] when striking: [reach] at the height of the swing. */
    private fun lunge(who: Int, at: Int, now: Long, reach: Float): Pair<Float, Float> {
        val (ax, ay) = footOf(who); val (bx, by) = footOf(at)
        val d = kotlin.math.hypot(bx - ax, by - ay).coerceAtLeast(1f); val k = bump(now, 500L) * min(reach, d * 0.6f) / d
        return (bx - ax) * k to (by - ay) * k
    }
    /** The way [who] faces: towards the other side. */
    private fun facing(who: Int): Int {
        if (stage == null) return if (who >= 0) 2 else 6
        val other = if (who >= 0) stage.players[0][0] else stage.enemies.take(battle.enemies.size.coerceAtLeast(1)).map { it[0] }.average().toFloat()
        val own = if (who >= 0) stage.enemies[who % stage.enemies.size][0] else stage.players[if (who == -1) 0 else 1][0]
        return if (other >= own) 2 else 6
    }
    // On an upright screen the field is tall and narrow: the figures are sized by its width there, so the two sides do not overlap.
    private fun scaleAt(footY: Float) = min(fieldH, width * 0.62f) * 0.0025f * (0.78f + 0.5f * footY / fieldH)    // screen pixels per sprite pixel

    private fun label(i: Int): String {
        val e = battle.enemies[i]
        val same = battle.enemies.indices.filter { battle.enemies[it].name == e.name }
        return if (same.size > 1) e.name + " " + ('A' + same.indexOf(i)) else e.name
    }

    // ---------------------------------------------------------------- playback

    private fun nextEvent(now: Long) {
        val e = queue.removeFirstOrNull() ?: run { event = null; return }
        event = e; eventStart = now; message = e.text
        goalPlayer = e.playerHp.toFloat(); shownAlly = e.allyHp
        for (i in goalEnemy.indices) goalEnemy[i] = e.enemyHp[i].toFloat()
        when (e.type) {
            BattleEvent.Type.HIT, BattleEvent.Type.CRIT -> { if (e.type == BattleEvent.Type.CRIT) shakeStart = now + 220L; if (e.actor == -1 && goldBlow) { freezeLeft = FREEZE; goldBlow = false }; popups.add(Popup(e.amount.toString(), e.target, now, if (e.type == BattleEvent.Type.CRIT) 0xFFFFE060.toInt() else Ui.FG)) }
            BattleEvent.Type.MISS -> popups.add(Popup("MISS", e.target, now, 0xFFB0B0C0.toInt()))
            BattleEvent.Type.HEAL -> popups.add(Popup("+${e.amount}", -1, now, 0xFF70F090.toInt()))
            BattleEvent.Type.DOWN -> if (e.target in fadeStart.indices) fadeStart[e.target] = now
            BattleEvent.Type.FOUND -> if (!e.text.startsWith("Gained ")) gains.add(e.text)
            else -> {}
        }
    }

    private fun duration(e: BattleEvent) = when (e.type) {
        BattleEvent.Type.INTRO -> 1300L
        BattleEvent.Type.FOUND -> 1L          // told on the victory card instead
        BattleEvent.Type.DOWN -> 750L
        BattleEvent.Type.WON, BattleEvent.Type.LOST -> 1100L
        else -> 900L
    }

    // ---------------------------------------------------------------- touch

    override fun onTouchEvent(e: MotionEvent): Boolean {
        if (e.actionMasked != MotionEvent.ACTION_UP) return true
        val x = e.x; val y = e.y
        val now = SystemClock.uptimeMillis()
        when {
            swingStart != 0L -> stopSwing(Nerve.swing(swingAt(now), Nerve.bounce(swingT(now), sweep), wits), now)
            event != null || queue.isNotEmpty() -> {                      // a tap speeds the story along
                event?.let { eventStart = min(eventStart, now - duration(it) + 120L) }
            }
            ended -> if (now - endedAt > 300L) onDone(battle.state)
            else -> tap(x, y, now)
        }
        invalidate()
        return true
    }

    private fun tap(x: Float, y: Float, now: Long) {
        when (menu) {
            Menu.COMMAND -> {
                if (!battle.ready) return                                  // the gauge is still filling
                // Defend, Item and Run are their rows; a tap anywhere else is an attack: on the one tapped (or its name), else on the marked one
                when (rowRects.indexOfFirst { it.contains(x, y) }) {
                    1 -> { cmd = 1; enqueue(battle.defend()) }
                    2 -> if (battle.usableItems.isNotEmpty()) { cmd = 2; menu = Menu.ITEM }
                    3 -> { cmd = 3; enqueue(battle.run()) }
                    else -> { cmd = 0; startSwing(battle.living.firstOrNull { enemyRects[it].contains(x, y) } ?: battle.living.firstOrNull { nameRects[it].contains(x, y) } ?: mark(), now) }
                }
            }
            Menu.ITEM -> {
                val items = battle.usableItems
                val i = rowRects.indexOfFirst { it.contains(x, y) }
                if (i in items.indices) enqueue(battle.useItem(items[i])) else if (i == items.size) menu = Menu.COMMAND
            }
            Menu.NONE -> {}
        }
    }

    // ---------------------------------------------------------------- drawing

    override fun onDraw(canvas: Canvas) {
        val now = SystemClock.uptimeMillis(); nowMs = now; if (opened == 0L) opened = now
        val dt = if (lastDraw == 0L) 0f else min(0.1f, (now - lastDraw) / 1000f); lastDraw = now
        // a perfect blow hangs for a moment as it lands: the story's clock is held there
        if (freezeLeft > 0L && event != null && now - eventStart >= 250L) { val d = min(freezeLeft, (dt * 1000f).toLong().coerceAtLeast(1L)); eventStart += d; freezeLeft -= d }
        // advance the story
        val ev = event
        if (ev == null || now - eventStart >= duration(ev)) {
            nextEvent(now)
            if (event == null && !ended) {
                if (battle.state == BattleState.COMMAND) {
                    if (menu == Menu.NONE) { menu = Menu.COMMAND; cmd = 0 }
                    // the clock runs while the commands are up, and waits in the target and item lists and through a swing
                    if (swingStart != 0L) { if (swingStop != 0L) { if (now - swingStop >= SNAP) finishSwing(swingGrade) } else if (swingT(now) >= sweep * 2f * Nerve.BOUNCES) stopSwing(0, now) }
                    else if (menu == Menu.COMMAND) queue.addAll(battle.tick(dt))
                }
                else { ended = true; endedAt = now }
            }
        }
        val k = 1f - Math.exp((-10f * dt).toDouble()).toFloat()
        shownPlayer += (goalPlayer - shownPlayer) * k
        for (i in shownEnemy.indices) shownEnemy[i] += (goalEnemy[i] - shownEnemy[i]) * k
        popups.removeAll { now - it.start > 900L }

        canvas.drawColor(0xFF000000.toInt())
        backdrop?.let { canvas.drawBitmap(it, 0f, 0f, null) }
        // a critical blow shakes the field for a few frames
        val sh = (now - shakeStart).toFloat()
        val shaking = shakeStart != 0L && sh in 0f..SHAKE
        canvas.save()
        if (shaking) canvas.translate(sin(sh * 0.11f) * u * 0.55f * (1f - sh / SHAKE), kotlin.math.cos(sh * 0.17f) * u * 0.35f * (1f - sh / SHAKE))
        stage?.let { dst.set(plateLeft, plateTop - slide, plateLeft + PLATE_W * plateS, plateTop - slide + PLATE_H * plateS); canvas.drawBitmap(it.plate, null, dst, plateFilter) }
        drawCombatants(canvas, now)
        drawPopups(canvas, now)
        canvas.restore()
        if (!ended || battle.state != BattleState.WON) drawMessage(canvas)
        // the windows come up from under the screen as the fight opens
        canvas.save(); canvas.translate(0f, (height - fieldH) * (1f - ease(opened)))
        drawWindows(canvas)
        canvas.restore()

        if (swingStart != 0L) drawSwing(canvas, now)
        if (ended) drawResult(canvas, now)
        postInvalidateOnAnimation()
    }

    private fun drawSwing(c: Canvas, now: Long) {
        val w = min(width * 0.7f, u * 18f); val bar = RectF((width - w) / 2f, fieldH - u * 2.6f, (width + w) / 2f, fieldH - u * 1.4f)
        val stopped = swingStop != 0L; val since = (now - swingStop).toFloat()
        if (stopped) { val shut = ((since - SNAP * 0.55f) / (SNAP * 0.45f)).coerceIn(0f, 1f); val mid = bar.centerY(); val half = bar.height() / 2f * (1f - shut); bar.top = mid - half; bar.bottom = mid + half }
        if (bar.height() < 1f) return
        fill.color = 0xFF141B22.toInt(); c.drawRect(bar, fill)
        val (zs, zw) = Nerve.swingZone(wits, if (stopped) swingBounce else Nerve.bounce(swingT(now), sweep))
        val lit = stopped && (since / 45f).toInt() % 2 == 0
        fill.color = if (!stopped) Ui.PICK else if (swingGrade == 0) (if (lit) Ui.DANGER else 0xFF5A2A24.toInt()) else if (swingGrade == 1 && lit) 0xFFB8F0A0.toInt() else Ui.PICK
        if (stopped && swingGrade == 0) c.drawRect(bar, fill) else c.drawRect(bar.left + w * zs, bar.top, bar.left + w * (zs + zw), bar.bottom, fill)
        fill.color = if (stopped && swingGrade == 2 && lit) 0xFFFFF6C8.toInt() else if (stopped && swingGrade == 0) 0x00000000 else Ui.GOLD
        c.drawRect(bar.left + w * (zs + zw / 3f), bar.top, bar.left + w * (zs + zw * 2f / 3f), bar.bottom, fill)
        Ui.frame(c, bar, u)
        val x = bar.left + w * (if (stopped) swingHeld else swingAt(now)); fill.color = if (!stopped) Ui.FG else if (swingGrade == 2) Ui.GOLD else if (swingGrade == 1) Ui.PICK else Ui.DANGER; c.drawRect(x - u * 0.14f, bar.top - u * 0.4f, x + u * 0.14f, bar.bottom + u * 0.4f, fill)
        text.textAlign = Paint.Align.CENTER; text.textSize = u * 0.75f; text.color = Ui.FG
        text.setShadowLayer(u * 0.15f, 0f, 0f, Color.BLACK)
        c.drawText(if (stopped) (if (swingGrade == 2) "PERFECT" else if (swingGrade == 1) "CLEAN" else "GLANCING") else if (battle.gun != null && battle.rounds > 0) "TAP TO FIRE" else "TAP TO STRIKE", width / 2f, bar.top - u * 0.7f, text)
        text.clearShadowLayer()
        // a pointer over the one the blow is meant for
        val r = enemyRects[swingTarget]
        if (!r.isEmpty) { path.reset(); path.moveTo(r.centerX(), r.top - u * 0.1f); path.lineTo(r.centerX() - u * 0.6f, r.top - u * 1.1f); path.lineTo(r.centerX() + u * 0.6f, r.top - u * 1.1f); path.close(); fill.color = 0xFF3FC8B4.toInt(); c.drawPath(path, fill) }
    }

    /** 0 to 1 and back over [ms], starting at [eventStart]. */
    private fun bump(now: Long, ms: Long): Float {
        val t = (now - eventStart).toFloat() / ms
        return if (t < 0f || t > 1f) 0f else sin(t * Math.PI.toFloat())
    }

    private fun drawCombatants(c: Canvas, now: Long) {
        val ev = event
        // the zombies, farther ones first
        val order = battle.enemies.indices.sortedBy { enemyFoot(it).second + if (fadeStart[it] != 0L || !battle.enemies[it].alive) -1e6f else 0f }   // the fallen lie under the rest
        for (i in order) {
            // put down, they go over and lie there for the rest of the fight
            val fall = if (fadeStart[i] != 0L) ((now - fadeStart[i]) / 260f).coerceIn(0f, 1f) else if (!battle.enemies[i].alive && ev == null) 1f else 0f
            var (fx, fy) = enemyFoot(i)
            val sc = scaleOf(i, fy)
            var paint = sprite
            if (ev != null) {
                if (ev.actor == i) { val (dx, dy) = lunge(i, if (ev.target == Battle.ALLY && ally != null) Battle.ALLY else -1, now, u * 5f); fx += dx; fy += dy }   // steps up to bite
                if (ev.target == i && (ev.type == BattleEvent.Type.HIT || ev.type == BattleEvent.Type.CRIT) && now - eventStart in 120L..420L) { paint = flashWhite; fx += sin((now - eventStart) * 0.12f) * u * 0.3f }
            }
            if (fall >= 1f) paint = fallen
            c.save(); if (fall > 0f) c.rotate((if (facing(i) == 2) -90f else 90f) * fall * fall, fx, fy)
            val biting = ev != null && ev.actor == i && ev.type in STRIKES && now - eventStart < 560L
            val face = facing(i)
            val e = battle.enemies[i]
            if (e.human) drawSprite(c, npcs, e.modelId, face, fx, fy, sc, paint, if (biting) "attack" else null, looks.getOrPut(i) { npcs.rollLook(e.modelId, kotlin.random.Random(e.lookSeed.toLong())) })
            else { if (stage != null && fall == 0f) { fill.color = 0x55000000; c.drawOval(fx - 40f * sc, fy - 6f * sc, fx + 40f * sc, fy + 8f * sc, fill) }; drawSprite(c, zombies, e.modelId, face, fx, fy, sc, paint, if (biting) "attack" else null) }
            c.restore()
            if (fall > 0f) enemyRects[i].setEmpty() else enemyRects[i].set(fx - 76f * sc, fy - 170f * sc, fx + 76f * sc, fy + 22f * sc)
        }
        // whoever came along stands behind and to the side
        ally?.let { a ->
            var (ax, ay) = allyFoot; val asc = scaleOf(Battle.ALLY, ay); var ap = sprite
            if (ev != null) {
                if (ev.actor == Battle.ALLY && ev.type in STRIKES && ev.target >= 0) { val (dx, dy) = lunge(Battle.ALLY, ev.target, now, u * 5f); ax += dx; ay += dy }
                if (ev.target == Battle.ALLY && ev.type == BattleEvent.Type.HIT && now - eventStart in 120L..480L) { ax += sin((now - eventStart) * 0.09f) * u * 0.4f; ap = flashRed }
            }
            if (shownAlly <= 0) ap = flashRed
            fill.color = 0x55000000; c.drawOval(ax - 40f * asc, ay - 6f * asc, ax + 40f * asc, ay + 8f * asc, fill)
            drawSprite(c, humans, a.growth.id, facing(Battle.ALLY), ax, ay, asc, ap, if (ev != null && ev.actor == Battle.ALLY && ev.type in STRIKES && now - eventStart < 560L) "attack" else null, lost = a.lost)
        }
        // the player
        var (px, py) = playerFoot
        val sc = scaleOf(-1, py)
        var paint = sprite
        if (ev != null) {
            if (ev.actor == -1 && ev.type in STRIKES && ev.target >= 0) { val (dx, dy) = lunge(-1, ev.target, now, u * 6f); px += dx; py += dy }
            if (ev.target == -1 && (ev.type == BattleEvent.Type.HIT) && now - eventStart in 120L..480L) { px += sin((now - eventStart) * 0.09f) * u * 0.4f; paint = flashRed }
        }
        if (battle.state == BattleState.LOST) { paint = flashRed }
        fill.color = 0x55000000; c.drawOval(px - 40f * sc, py - 6f * sc, px + 40f * sc, py + 8f * sc, fill)
        val striking = ev != null && ev.actor == -1 && ev.type in STRIKES && now - eventStart < 560L
        drawSprite(c, humans, playerModel, facing(-1), px, py, sc, paint, if (striking) "attack" else if (battle.guarding && battle.state != BattleState.LOST) "defend" else null, lost = game.player.lost)
        if (battle.guarding) { stroke.color = 0x88A0D0FF.toInt(); stroke.strokeWidth = u * 0.12f; c.drawArc(px - 62f * sc, py - 150f * sc, px + 62f * sc, py + 10f * sc, 110f, 140f, false, stroke) }
    }

    /** Draws [model] standing, or in [pose] when its set has that pose baked; one of the party who has [lost] a hand or a
     *  foot is drawn with a bandaged stump. */
    private fun drawSprite(c: Canvas, set: ZombieSprites, model: String, heading: Int, footX: Float, footY: Float, sc: Float, paint: Paint, pose: String? = null, look: com.logie.brink.engine.Look? = null,
                           lost: Set<com.logie.brink.engine.Limb> = emptySet()) {
        val posed = pose != null && set.poseFrame(heading, pose, src)
        if (!posed) set.frame(heading, false, 0f, src)
        val left = footX - set.anchorX * sc; val top = footY - set.anchorY * sc
        dst.set(left, top, left + set.frameW * sc, top + set.frameH * sc)
        val sheet = if (look != null) (if (posed) set.poseAtlas(model, "mid", look) else set.atlas(model, "mid", look)) else if (posed) set.poseAtlas(model, "mid") else set.atlas(model, "mid")
        if (lost.isEmpty()) c.drawBitmap(sheet, src, dst, paint)
        else StumpPainter.draw(c, sheet, src, dst, paint, StumpPainter.of(lost, model, heading, src, set.frameW, set.bodyPx("mid"), if (posed) pose else null), set.anchorX, set.anchorY)
    }

    private fun drawPopups(c: Canvas, now: Long) {
        text.textAlign = Paint.Align.CENTER; text.textSize = u * 1.3f; text.typeface = Ui.typeBold
        for (p in popups) {
            val t = (now - p.start) / 900f
            val who = if (p.enemy >= 0 || p.enemy == Battle.ALLY) p.enemy else -1
            val (x, y) = footOf(who).let { it.first to (it.second - TALL * 1.1f * scaleOf(who, it.second)).coerceAtLeast(u * 4.2f) }
            text.color = 0xFF000000.toInt(); c.drawText(p.text, x + 2f, y - t * u * 2.2f + 2f, text)
            text.color = p.color; text.alpha = (255 * (1f - t * t)).toInt(); c.drawText(p.text, x, y - t * u * 2.2f, text); text.alpha = 255
        }
        text.typeface = Ui.type
    }

    private fun drawMessage(c: Canvas) {
        if (message.isEmpty() || (event == null && menu != Menu.NONE)) return
        val r = RectF(width * 0.12f, u * 0.5f, width * 0.88f, u * 2.6f)
        window(c, r)
        text.textAlign = Paint.Align.CENTER; text.textSize = u * 0.95f; text.color = Ui.FG
        c.drawText(message, r.centerX(), r.centerY() + u * 0.33f, text)
    }

    /** A window in the menus' look ([Ui]): black, in a bevelled frame. */
    private fun window(c: Canvas, r: RectF) = Ui.sheet(c, r, u)

    private fun drawWindows(c: Canvas) {
        text.textSize = u * 0.9f
        val pad = u * 0.7f
        // --- the zombies
        val wz = windowRects[0]; window(c, wz)
        val rowH = (wz.height() - pad) / 4f
        rowRects.clear()
        text.textAlign = Paint.Align.LEFT
        val alive = battle.living
        // while choosing a target the rows are the zombies, otherwise they are only a list
        for (i in battle.enemies.indices) {
            if (!battle.enemies[i].alive) { nameRects[i].setEmpty(); continue }
            val row = alive.indexOf(i)
            val y = wz.top + pad * 0.6f + row * rowH
            nameRects[i].set(wz.left, y, wz.right, y + rowH)
            val marked = alive.size > 1 && menu == Menu.COMMAND && battle.ready && mark() == i
            text.color = if (marked) 0xFF3FC8B4.toInt() else Ui.FG
            c.drawText((if (marked) "► " else "  ") + label(i), wz.left + pad, y + rowH * 0.7f, text)
        }
        // --- the commands
        val wc = windowRects[1]; window(c, wc)
        if (event == null && !ended) {
            when (menu) {
                Menu.COMMAND -> {
                    val names = listOf(if (battle.gun != null) "Attack (${battle.rounds})" else "Attack", "Defend", "Item", "Run")
                    val h = (wc.height() - pad) / 4f
                    for ((i, n) in names.withIndex()) {
                        val r = RectF(wc.left + pad * 0.4f, wc.top + pad * 0.5f + i * h, wc.right - pad * 0.4f, wc.top + pad * 0.5f + (i + 1) * h)
                        rowRects.add(r)
                        val disabled = !battle.ready || (i == 2 && battle.usableItems.isEmpty())
                        text.color = if (disabled) 0xFF55626D.toInt() else if (i == cmd) 0xFF3FC8B4.toInt() else Ui.FG
                        c.drawText((if (i == cmd) "► " else "  ") + n, wc.left + pad, r.centerY() + u * 0.3f, text)
                    }
                }
                Menu.ITEM -> {
                    val items = battle.usableItems
                    val h = (wc.height() - pad) / 4f
                    for ((i, slot) in items.withIndex().take(3)) {
                        val r = RectF(wc.left + pad * 0.4f, wc.top + pad * 0.5f + i * h, wc.right - pad * 0.4f, wc.top + pad * 0.5f + (i + 1) * h)
                        rowRects.add(r)
                        text.color = Ui.FG; text.textSize = u * 0.8f
                        c.drawText(game.inventory.slots[slot]?.name ?: "", wc.left + pad, r.centerY() + u * 0.28f, text)
                    }
                    val back = RectF(wc.left + pad * 0.4f, wc.top + pad * 0.5f + items.size.coerceAtMost(3) * h, wc.right - pad * 0.4f, wc.top + pad * 0.5f + (items.size.coerceAtMost(3) + 1) * h)
                    rowRects.add(back); text.color = 0xFF93A1AD.toInt(); text.textSize = u * 0.8f
                    c.drawText("Back", wc.left + pad, back.centerY() + u * 0.28f, text); text.textSize = u * 0.9f
                }
                Menu.NONE -> {}
            }
        }
        // --- the player
        val wp = windowRects[2]; window(c, wp)
        text.color = Ui.FG; text.textAlign = Paint.Align.LEFT; text.textSize = u * 0.95f
        // the name sits clear of the amber rule along the window's top
        c.drawText(game.player.name, wp.left + pad, wp.top + pad * 1.7f, text)
        text.textAlign = Paint.Align.RIGHT; text.color = 0xFF93A1AD.toInt(); c.drawText("LV ${game.player.level}", wp.right - pad, wp.top + pad * 1.7f, text); text.textAlign = Paint.Align.LEFT
        text.textSize = u * 0.8f; text.color = 0xFF93A1AD.toInt()
        c.drawText("HP", wp.left + pad, wp.top + pad * 2.9f, text)
        text.textAlign = Paint.Align.RIGHT; text.color = Ui.FG
        val hp = shownPlayer.toInt().coerceIn(0, game.player.maxHealth)
        c.drawText("$hp / ${game.player.maxHealth}", wp.right - pad, wp.top + pad * 2.9f, text)
        val bar = RectF(wp.left + pad, wp.top + pad * 3.4f, wp.right - pad, wp.top + pad * 3.4f + u * 0.5f)
        fill.color = 0xFF141B22.toInt(); c.drawRect(bar, fill)
        val frac = (shownPlayer / game.player.maxHealth).coerceIn(0f, 1f)
        fill.color = if (frac > 0.5f) 0xFF60E070.toInt() else if (frac > 0.25f) 0xFFE8C040.toInt() else 0xFFE05050.toInt()
        c.drawRect(bar.left, bar.top, bar.left + bar.width() * frac, bar.bottom, fill)
        // the gauge: gold when a command can be given
        fill.color = 0xFF141B22.toInt(); c.drawRect(bar.left, bar.bottom + u * 0.15f, bar.right, bar.bottom + u * 0.4f, fill)
        fill.color = if (battle.ready) Ui.GOLD else 0xFF3D4B57.toInt(); c.drawRect(bar.left, bar.bottom + u * 0.15f, bar.left + bar.width() * battle.gauge.coerceIn(0f, 1f), bar.bottom + u * 0.4f, fill)
        text.textAlign = Paint.Align.LEFT; text.textSize = u * 0.7f; text.color = 0xFF3FC8B4.toInt()
        if (battle.guarding) c.drawText("Bracing", wp.left + pad, bar.bottom + u * 1.1f, text)
        ally?.let { a -> text.textAlign = Paint.Align.RIGHT; text.color = if (shownAlly <= 0) 0xFFE05050.toInt() else 0xFF93A1AD.toInt()
            c.drawText(if (shownAlly <= 0) "${a.name} DOWN" else "${a.name} $shownAlly/${a.maxHealth}", wp.right - pad, bar.bottom + u * 1.1f, text); text.textAlign = Paint.Align.LEFT }

        // a pointer over the chosen zombie
        if (menu == Menu.COMMAND && event == null && !ended && swingStart == 0L && battle.ready && battle.living.size > 1) {
            val r = enemyRects[mark()]
            path.reset(); path.moveTo(r.centerX(), r.top - u * 0.1f); path.lineTo(r.centerX() - u * 0.6f, r.top - u * 1.1f); path.lineTo(r.centerX() + u * 0.6f, r.top - u * 1.1f); path.close()
            fill.color = 0xFF3FC8B4.toInt(); c.drawPath(path, fill)
        }
    }

    private fun drawResult(c: Canvas, now: Long) {
        val t = ((now - endedAt) / 300f).coerceIn(0f, 1f)
        fill.color = (((if (battle.state == BattleState.WON) 0xB0 else 0x88) * t).toInt() shl 24); c.drawRect(0f, 0f, width.toFloat(), fieldH, fill)
        val (title, color) = when (battle.state) {
            BattleState.WON -> "VICTORY" to 0xFFFFE060.toInt()
            BattleState.LOST -> "YOU FELL" to 0xFFE05050.toInt()
            else -> "ESCAPED" to 0xFFA0D0FF.toInt()
        }
        text.typeface = Ui.typeBold; text.textAlign = Paint.Align.CENTER; text.textSize = u * 3.2f
        text.color = 0xFF000000.toInt(); c.drawText(title, width / 2f + 3f, fieldH * 0.45f + 3f, text)
        text.color = color; text.alpha = (255 * t).toInt(); c.drawText(title, width / 2f, fieldH * 0.45f, text); text.alpha = 255
        text.typeface = Ui.type; text.textSize = u * 0.9f; text.color = Ui.FG
        var below = fieldH * 0.45f + u * 2.2f
        if (battle.state == BattleState.WON) {
            // the experience counts up, then what was found comes in a line at a time
            val since = (now - endedAt - 250L).toFloat()
            if (since > 0f && battle.xp > 0) {
                val k = (since / 600f).coerceIn(0f, 1f)
                text.typeface = Ui.typeBold; text.textSize = u * 1.2f; text.color = Ui.GOLD
                c.drawText("EXP +${(battle.xp * (1f - (1f - k) * (1f - k))).toInt()}", width / 2f, below, text); below += u * 1.5f
                text.typeface = Ui.type
            }
            gains.forEachIndexed { i, g ->
                val k = ((since - 650f - i * 260f) / 180f).coerceIn(0f, 1f)
                if (k > 0f) { text.textSize = u * 0.9f * (1.25f - 0.25f * k); text.color = Ui.FG; text.alpha = (255 * k).toInt(); c.drawText(g, width / 2f, below, text); text.alpha = 255 }
                below += u * 1.2f
            }
            text.textSize = u * 0.9f; text.color = Ui.DIM
        }
        if (now - endedAt > 300L && (now / 500) % 2 == 0L) c.drawText("tap to continue", width / 2f, below, text)
    }

    private companion object {
        const val PLATE_W = 1448f
        const val PLATE_H = 1086f
        /** Sprite pixels from the feet to the top of the head. */
        const val TALL = 124f
        /** Milliseconds the fight takes to open: the picture settles and the windows come up. */
        const val OPENING = 260f
        /** Milliseconds the stopped meter shows its result, a perfect blow hangs, and a critical one shakes. */
        const val SNAP = 200L
        const val FREEZE = 90L
        const val SHAKE = 170f
        /** Where up to four zombies stand, as fractions of the field: x across, y down to their feet. */
        val FORMATION = listOf(0.30f to 0.68f, 0.17f to 0.78f, 0.31f to 0.88f, 0.14f to 0.94f)
        /** Events in which the actor swings at somebody, and so is shown in its attack pose. */
        val STRIKES = setOf(BattleEvent.Type.HIT, BattleEvent.Type.CRIT, BattleEvent.Type.MISS)
    }
}
