package com.logie.brink

import android.app.Activity
import android.media.AudioAttributes
import android.media.MediaPlayer
import android.os.Bundle
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import com.logie.brink.engine.Battle
import com.logie.brink.engine.BattleState
import com.logie.brink.engine.Band
import com.logie.brink.engine.Dialogue
import com.logie.brink.engine.ItemType
import com.logie.brink.engine.Mood
import com.logie.brink.engine.Nerve
import com.logie.brink.engine.Zombies
import com.logie.brink.engine.Game
import com.logie.brink.engine.HouseVisit
import com.logie.brink.engine.Journey
import com.logie.brink.engine.MapHouse
import com.logie.brink.engine.ZombieRoster
import com.logie.brink.engine.Save
import android.view.WindowManager
import java.util.Calendar

class MainActivity : Activity() {
    private lateinit var feed: FeedView
    private lateinit var rooms: FeedView
    private lateinit var base: BaseView
    /** The base screen: the current room's shot as the background, the menu on top. */
    private lateinit var baseLayer: FrameLayout
    private lateinit var status: StatusView
    private val game = Game()
    private var music: MediaPlayer? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        // The houses on the map: the same seed gives the same houses, so they stay until a new game rolls another.
        val prefs = getSharedPreferences("brink", MODE_PRIVATE)
        val seed = if (prefs.contains("seed")) prefs.getLong("seed", 0L) else kotlin.random.Random.nextLong().also { prefs.edit().putLong("seed", it).apply() }
        fun asset(name: String) = assets.open(name).use { it.readBytes().toString(Charsets.UTF_8) }
        game.neighborhood = com.logie.brink.engine.Neighborhood.parse(asset("map/houses.json"), asset("map/nav.json"), seed)
        feed = FeedView(this) { show(baseLayer) }
        rooms = FeedView(this, "rooms", background = true) { }.apply { hero = game.player.growth.id; household = game.party.map { it.growth.id }.toSet() }
        status = StatusView(this, game, onGo = { startExpedition(it) }) { show(baseLayer) }
        status.onStats = { StatsView(this, game.player) { show(status) }.also { statsSheet = it; show(it) } }
        status.onUse = { slot, item -> useCamera(status, null, slot, item) }
        status.onCamera = { i -> syncTime(); feed.showPlaced(i); show(feed) }
        base = BaseView(this, game, onOpenCameras = { syncTime(); show(feed) }, onOpenMenu = { status.reset(); show(status) },
            onRoomChanged = { rooms.select(it) })
        baseLayer = FrameLayout(this).apply {
            addView(rooms, FrameLayout.LayoutParams(MATCH, MATCH))
            addView(base, FrameLayout.LayoutParams(MATCH, MATCH))
        }
        // The title screen: a camera picked at random, soaked red, until the first tap.
        val titleFeed = FeedView(this, background = true) { }.apply { cover = true; selectRandom(); bloodTint = true }
        val start = FrameLayout(this)
        start.addView(titleFeed, FrameLayout.LayoutParams(MATCH, MATCH))
        base.onOpenCamp = { campMenu() }
        // walking to the way out before the room changes, the base's things that work, and stumps on the maimed
        base.walkOut = { exit, done -> rooms.walkOut(exit, done) }; base.skipWalk = { rooms.skipWalk() }; base.onUse = { useFixture(it) }
        // in the base's rooms a tap on the floor walks whoever leads there, a tap on a thing walks them to it first, and a
        // tap on a doorway takes them through it
        rooms.tapToWalk = true; rooms.onDoor = { base.through(it) }; base.walkTo = { f, done -> rooms.walkToPlate(f.x, f.y, done) }
        rooms.maimed = { maimedOf(it) }; feed.maimed = { maimedOf(it) }
        base.clock = { "${game.camp.hour.label.uppercase()}, DAY ${game.camp.day}" }
        syncTime()
        // the one saved run, when there is one this build can take up
        val saved = store.read()?.takeIf { Save.usable(it, game) }
        start.addView(StartView(this, true, saved = saved?.let { Save.summary(it) ?: "A run is saved." }, onContinue = {
            if (saved != null && Save.read(saved, game)) { playing = true; show(baseLayer); syncHero(); syncTime(); resume() } else { store.clear(); recreate() }
        }) { store.clear(); playing = true; show(baseLayer); keep() }, FrameLayout.LayoutParams(MATCH, MATCH))
        show(start)
        Updater.check(this)
    }

    /** Set while a walk or a fight is on, so Back does not drop out of it. */
    private var busy: View? = null
    private var statsSheet: View? = null

    /** Walks the planned trip to [house]: the journey is rolled from the zombies about right now, and every meeting is a battle. */
    private fun startExpedition(house: MapHouse) {
        game.trip?.takeIf { it.house === house } ?: return
        if (!game.canAct) { busy = null; show(baseLayer); midnight(emptyList()); return }
        // first: who goes, and what they carry
        val pack = LoadoutView(this, game, onGo = { who, second ->
            game.lead(who, second); rooms.hero = who.growth.id; houseRooms.hero = who.growth.id
            // whoever leads walks to the front door first
            busy = base; show(baseLayer); window.decorView.postDelayed({ base.leave { setOut(house) } }, 250L)
        }, onBack = { rooms.hero = game.player.growth.id; busy = null; show(status) })
        busy = pack; show(pack)
    }

    /** Before the walk: which way to take, the road as planned, the back streets, or through somebody's ground. */
    private fun setOut(house: MapHouse) {
        val trip = game.trip?.takeIf { it.house === house } ?: return
        val layer = FrameLayout(this).apply { setBackgroundColor(0xFF07060D.toInt()) }
        busy = layer; show(layer)
        val ways = game.roads.ways(game, house)
        ask(layer, "Which way", ways.map { game.roads.brief(game, it, house) }, ways.map { game.roads.name(game, it, house) } + "Back") { pick ->
            val way = ways.getOrNull(pick)
            if (way == null) startExpedition(house) else walkOut(house, trip, way, layer)
        }
    }

    /** The walk to [house] by [way], shown in [layer]: every meeting with the dead is a battle, and what waits on the road is put as a choice. */
    private fun walkOut(house: MapHouse, trip: com.logie.brink.engine.Trip, way: com.logie.brink.engine.Way, layer: FrameLayout) {
        val rnd = kotlin.random.Random.Default
        keep(); game.depart(house); away = true; game.roads.begin(game, way, trip, rnd); syncSky()
        val models = ZombieSprites(assets).models
        val roster = ZombieRoster(models.map { it.id })
        val epoch = roster.epochAt(System.currentTimeMillis())
        val about = models.filter { it.id in roster.active(epoch) }
        val journey = Journey.plan(trip, rnd, about,
            game.camp.hour.clock, inside = 0, crowd = game.cams.over(house).crowd * game.roads.crowd(game), special = game.cams.over(house).special)   // the ones inside are met room by room
        lateinit var walk: ExpeditionView
        fun battle(enemies: List<com.logie.brink.engine.Enemy>, spoils: List<ItemType>?, done: (BattleState) -> Unit) {
            val fight = BattleView(this, game, game.fight(enemies, spoils = spoils, where = com.logie.brink.engine.Spot.ROAD)) { result -> busy = layer; show(layer); done(result) }
            busy = fight; show(fight)
        }
        walk = ExpeditionView(this, game, journey,
            onFight = { enemies, done -> battle(enemies, null, done) },
            onArrive = { val road = com.logie.brink.engine.Road.event(kotlin.random.Random.Default, game)
                curtain("HOUSE ${house.number}", game.neighborhood.quest(house)?.takeIf { !game.neighborhood.questDone(house) }?.label ?: "") { enter(house, road) } },
            onFinish = { away = false; keep(); busy = null; show(baseLayer); syncHero(); report() })
        val street = RoadScene(this, game, house)                 // the street behind each meeting's choice
        /** Something on the road: what is seen of it, what can be done, and what came of the choice. */
        fun meet(stop: com.logie.brink.engine.Stop) {
            street.show(stop)
            val r = game.roads; val title = stop.meeting.title; val picks = r.choices(game, stop)
            ask(layer, title, r.lines(game, stop), picks.map { r.label(game, stop, it) }) { i ->
                val o = r.choose(game, stop, picks[i.coerceIn(0, picks.size - 1)], rnd, npcIds)
                fun after(more: List<String>) {
                    val said = more + game.notices; game.notices.clear()
                    if (said.isEmpty()) { busy = layer; walk.goOn() } else ask(layer, title, said, listOf("OK")) { busy = layer; walk.goOn() }
                }
                fun next() {
                    val foes = o.foes; val pack = o.trade
                    if (o.again) meet(stop)
                    else if (o.back) walk.turnBack()
                    else if (foes != null || o.dead > 0) {
                        val enemies = foes?.enemies() ?: List(o.dead) { about[rnd.nextInt(about.size)].let { m -> Zombies.enemy(Zombies.kindOf(m), m.id) } }
                        val had = shotsLeft()
                        battle(enemies, foes?.loot?.toList()) { result ->
                            // shots carry: somebody near may have heard
                            if (foes != null && shotsLeft() < had) { game.neighborhood.bands.heard(rnd); game.loud() }
                            when (result) {
                                BattleState.LOST -> walk.fall()
                                BattleState.WON -> after(o.won?.invoke() ?: emptyList())
                                else -> if (o.flee) tell(layer, title, "You get clear of them, back the way you came.") { walk.turnBack() }
                                    else after(listOf("You get clear, and go on by another street."))
                            }
                        }
                    }
                    else if (pack != null) {
                        val table = TradeView(this, game, pack, "${pack.speaker.name}, a carrier") { busy = layer; show(layer); walk.goOn() }
                        busy = table; show(table)
                    }
                    else after(emptyList())
                }
                if (o.lines.isEmpty()) next() else ask(layer, title, o.lines, listOf("OK")) { next() }
            }
        }
        walk.stops = { game.roads.due(it) != null }
        walk.onStop = { at -> val stop = game.roads.due(at); if (stop != null) meet(stop) else walk.goOn() }
        walk.onTurnBack = { home(layer) }
        layer.addView(walk, FrameLayout.LayoutParams(MATCH, MATCH))
        layer.addView(street, FrameLayout.LayoutParams(MATCH, MATCH))
        busy = layer
    }

    /** The rooms of other houses, loaded the first time one is entered. */
    private val houseRooms by lazy { FeedView(this, "house_rooms", background = true) { } }
    private val houseDots by lazy { HouseVisit.parseDots(assets.open("house_rooms/dots.json").use { it.readBytes().toString(Charsets.UTF_8) }) }

    /** Inside [house]: its rooms that have a view, one at a time, until the player leaves for the base. */
    private fun enter(house: MapHouse, road: String? = null) {
        val zombieModels = ZombieSprites(assets).models
        val visit = HouseVisit.of(game.neighborhood, house, houseDots, zombieModels.map { it.id }, npcIds)
        if (visit == null) { away = false; busy = null; show(baseLayer); return }
        // at night the houses are worse: something is already up and about in the first room
        if (game.camp.hour == com.logie.brink.engine.Hour.NIGHT) visit.din(1f)
        // the visit's clock, the light there is to work by, and the signs it leaves
        val clock = com.logie.brink.engine.HouseClock(game, visit, npcIds)
        val layer = FrameLayout(this)
        (houseRooms.parent as? ViewGroup)?.removeView(houseRooms)
        layer.addView(houseRooms, FrameLayout.LayoutParams(MATCH, MATCH))
        lateinit var menu: HouseView
        menu = HouseView(this, visit, game, pick = { f, done ->
                lateinit var bar: TimingView
                val p = game.player; val zone = 0.2f * Nerve.wits(p) * (if (p.has(com.logie.brink.engine.Perk.LIGHT_FINGERS)) 1.3f else 1f)
                bar = TimingView(this, "Pick the lock: ${f.name}", zone.coerceIn(Nerve.MIN, Nerve.MAX), Nerve.gold(p), Nerve.SWEEP * Nerve.poise(p)) { hit, perfect -> layer.removeView(bar); busy = layer; done(hit, perfect) }
                layer.addView(bar, FrameLayout.LayoutParams(MATCH, MATCH)); busy = bar
            }, onNoise = { houseRooms.setZombies(visit.zombies) }, onRoomChanged = { houseRooms.select(it); houseRooms.setBodies(visit.bodies); houseRooms.setZombies(visit.zombies); houseRooms.setPeople(visit.band?.members.orEmpty(), visit.band?.approaches == true) },
            walkTo = { f, done -> f.stand?.let { houseRooms.walkTo(it, done) } ?: done() }) {
                fun go() {
                // whatever signs are left may be put down to you; nobody says so at the time
                clock.leave()
                // nothing is safe to turn your back on: leaving with something still up in the room may cost
                val hit = game.escape(visit.zombies.size, kotlin.random.Random.Default)
                val out = { houseRooms.onBump = null; houseRooms.onMeet = null; if (game.player.health <= 0) { fallen(); busy = null; show(baseLayer) } else home(layer) }
                if (hit > 0) tell(layer, "Getting out", if (game.player.health <= 0) "It gets hold of you in the doorway, and does not let go." else "It gets a hand on you in the doorway before you are through. You tear loose, hurt.") { out() } else out()
                }
                // with the room quiet there is time to hide what was done here, at the clock's cost
                fun cover() {
                    val options = listOfNotNull(if (clock.canHideBodies) "Hide the bodies (takes time)" else null, if (clock.canCloseUp) "Shut everything and relock (takes time)" else null, "Leave it as it is")
                    ask(layer, "Before you go", clock.describe() + (if (clock.over) "You have already been here too long." else "Hiding the signs takes time, and the clock is running."), options) { pick ->
                        val what = options.getOrNull(pick) ?: ""
                        val said = if (what.startsWith("Hide")) clock.hideBodies() else if (what.startsWith("Shut")) clock.closeUp() else null
                        if (said == null) go()
                        else { houseRooms.setBodies(visit.bodies)
                            tell(layer, "Before you go", said.joinToString(" ")) {
                                busy = layer
                                if (visit.zombies.isEmpty() && visit.band == null) { if (clock.canHideBodies || clock.canCloseUp) cover() else go() }
                            } }
                    }
                }
                if (visit.zombies.isEmpty() && (clock.canHideBodies || clock.canCloseUp)) cover() else go()
            }
        clock.onDead = { houseRooms.setZombies(visit.zombies) }
        clock.onPeople = { houseRooms.setPeople(visit.band?.members.orEmpty(), visit.band?.approaches == true) }
        menu.clock = clock
        menu.walkOut = { done -> houseRooms.walkOut(null, done) }; menu.skipWalk = { houseRooms.skipWalk() }; houseRooms.maimed = { maimedOf(it) }
        layer.addView(menu, FrameLayout.LayoutParams(MATCH, MATCH))
        // the bag can be opened in a house, which is how a camera unit is put up there
        menu.onItems = { lateinit var sheet: StatusView
            sheet = StatusView(this, game) { busy = layer; show(layer) }.apply { itemsOnly = true; reset() }
            sheet.onUse = { slot, item -> useCamera(sheet, house, slot, item) }
            busy = sheet; show(sheet) }
        val back = game.reclaim(house)
        // one of the five may be on the way here or inside
        val rnd0 = kotlin.random.Random.Default
        val met = game.recruit(com.logie.brink.engine.Where.ROAD, rnd0) ?: game.recruit(com.logie.brink.engine.Where.HOUSE, rnd0)
        // over snow the door says who has been through it
        val prints = if (game.outlook.cover != com.logie.brink.engine.Cover.NONE) com.logie.brink.engine.Prints.of(visit).line else null
        val onTheWay = listOfNotNull(road, prints, if (back.isEmpty()) null else "What was dropped here is where it fell: " + back.joinToString(", ") { it.name } + ".")
        val after = { if (met != null) stranger(layer, met) { busy = layer } else busy = layer }
        val door = { atDoor(layer, house) { after() } }
        if (onTheWay.isNotEmpty()) ask(layer, "On the way", onTheWay, listOf("OK")) { door() } else door()
        // Walking into a zombie is a fight with that one; put down, it is gone from the room for good.
        houseRooms.onBump = { id ->
            // everything in the room joins in: one meeting, however many there are (the fight has room for four)
            val pack = (listOf(id) + (visit.zombies - id)).take(4)
            val hpBefore = game.player.health
            val fight = BattleView(this, game, game.fight(pack.map { z -> Zombies.enemy(Zombies.kindOf(zombieModels.first { it.id == z }), z, visit.wave) }), BattleView.Stage.of(this, visit.room.art.id)) { result ->
                if (result == BattleState.LOST) { houseRooms.onBump = null; houseRooms.onMeet = null; fallen(); busy = null; show(baseLayer) }
                else {
                    if (result == BattleState.WON) {
                        game.scarred(kotlin.random.Random.Default); game.bite(game.player.health < hpBefore, kotlin.random.Random.Default)
                        // they stay where they fell
                        for (z in pack) { houseRooms.zombieSpot(z)?.let { p -> visit.fell(z, false, 0, p.x, p.y, game.camp.day) }; visit.killed(z); houseRooms.removeZombie(z) }
                        houseRooms.setBodies(visit.bodies)
                    }
                    // a fight is loud, and may leave the house clear
                    val came = visit.din(HouseVisit.FIGHT); if (came) houseRooms.setZombies(visit.zombies)
                    val said = listOfNotNull(if (result == BattleState.WON) visit.cleared(game) else null, if (came) "The noise has brought another one in." else null) + clock.fought()
                    houseRooms.resume(if (result == BattleState.WON) 0.5f else 4f)
                    menu.closePanel(); busy = layer; show(layer)
                    if (said.isNotEmpty()) ask(layer, "House ${house.number}", said, listOf("OK")) { busy = layer }
                }
            }
            busy = fight; show(fight)
        }
        // Walking into a survivor is a choice: fight them for what they carry, be kind, or let them go.
        houseRooms.onMeet = { approached ->
            val band = visit.band
            val bands = game.neighborhood.bands; val rnd = kotlin.random.Random.Default
            bands.spirit = game.player.stat(com.logie.brink.engine.Stat.SPIRIT)
            fun back(calm: Float) { houseRooms.resume(calm); menu.closePanel(); busy = layer; show(layer) }
            fun away(band: Band) { visit.gone(band); houseRooms.setPeople(emptyList()) }
            fun walkAway() { houseRooms.standDown(); back(4f) }
            if (band == null) houseRooms.resume(1f)
            else {
                val speaker = band.speaker
                val who = "${speaker.name} ${band.surname}"
                val sub = speaker.trait + (if (band.members.size > 1) ", with " + band.members.filter { it !== speaker }.joinToString(", ") { it.name } else "")
                val gauge = { band.disposition to band.mood.name }
                val face = band.speaker.let { PromptView.Face(npcSprites, it.modelId, npcSprites.rollLook(it.modelId, kotlin.random.Random(it.lookSeed.toLong()))) }
                val knife = game.inventory.equipped === com.logie.brink.engine.Items.knife
                fun say(lines: List<com.logie.brink.engine.Line>) = Dialogue.pick(lines, band, knife).let { if (it.startsWith("[")) it.trim('[', ']') else "\u201C$it\u201D" }
                fun note(vararg lines: String, then: () -> Unit) = ask(layer, who, lines.filter { it.isNotEmpty() }, listOf("OK"), face, sub, gauge) { then() }
                /** A fight with [targets] of the adults. Won, [captured] decides between beaten for good and taken to the base. */
                fun fight(targets: List<com.logie.brink.engine.Survivor> = band.adults, captured: Boolean = false) {
                    val spoils = band.shareOf(targets.filter { it.adult })
                    val view = BattleView(this, game, game.fight(band.enemies(targets), spoils = spoils), BattleView.Stage.of(this, visit.room.art.id)) { result ->
                        when (result) {
                            BattleState.LOST -> { bands.provoked(band); houseRooms.onBump = null; houseRooms.onMeet = null; fallen(); busy = null; show(baseLayer) }
                            BattleState.WON -> {
                                spoils.forEach { band.loot.remove(it) }
                                // shots carry: somebody near may have heard, and that is a witness
                                if ((game.inventory.equipped?.let { com.logie.brink.engine.Items.shots(it) } ?: 0) > 0) { bands.heard(rnd); game.loud() }
                                if (!captured) { val spots = houseRooms.peopleSpots()
                                    targets.filter { it.adult }.forEachIndexed { i, t -> spots.getOrNull(band.members.indexOf(t).takeIf { it >= 0 } ?: i)?.let { p -> visit.fell(t.modelId, true, t.lookSeed, p.x, p.y, game.camp.day) } }
                                    houseRooms.setBodies(visit.bodies) }
                                val all = if (captured) bands.capture(band, targets) else bands.felled(band, targets)
                                if (all) away(band) else houseRooms.setPeople(band.members, false)
                                clock.fought(if (captured) 0 else targets.count { it.adult })
                                back(0.5f)
                                if (captured) note(say(Dialogue.broken), if (targets.size == 1 && !all) "They are marched to the base and put to work. The rest will not forget it." else "They are marched to the base and put to work.") { back(0.5f) }
                            }
                            else -> { bands.provoked(band); back(4f) }
                        }
                    }
                    busy = view; show(view)
                }
                /** Whom a hostile choice is aimed at, asked when there is more than one: the adults, and for Attack, Exploit and Degrade the children too. */
                fun aim(what: String, kids: Boolean = false, then: (List<com.logie.brink.engine.Survivor>) -> Unit) {
                    val adults = if (kids) band.adults + band.kids else band.adults
                    if (adults.size < 2) { then(adults); return }
                    ask(layer, "$what whom?", listOf(who, band.summary + "."), listOf("All of them") + adults.map { m -> if (m.adult) "${m.name}, with ${m.arms.label}" else "${m.name} (child)" }, face, sub, gauge) { pick ->
                        then(if (pick == 0) adults else listOf(adults[pick - 1]))
                    }
                }
                /** The steady hand that settles a hostile choice short of a fight: [then] hears whether they gave way. */
                fun nerve(act: Nerve.Act, label: String, targets: List<com.logie.brink.engine.Survivor>, then: (hit: Boolean, perfect: Boolean) -> Unit) {
                    lateinit var bar: TimingView
                    bar = TimingView(this, label, Nerve.zone(act, game.player, targets, bands.reputation), Nerve.gold(game.player), Nerve.SWEEP * Nerve.poise(game.player)) { hit, perfect -> layer.removeView(bar); then(hit, perfect) }
                    layer.addView(bar, FrameLayout.LayoutParams(MATCH, MATCH)); busy = bar
                }
                lateinit var converse: (List<String>, Float?) -> Unit
                fun settle(act: Nerve.Act, label: String, t: List<com.logie.brink.engine.Survivor>, then: (Boolean, Boolean) -> Unit) = nerve(act, label, t, then)
                fun threaten() = ask(layer, who, listOf("They watch your hands."), listOf("Warn them", "Exploit", "Degrade", "Enslave", "Back"), face, sub, gauge) { pick ->
                    when (pick) {
                        // a warning, with whatever is in the hand in plain sight: the outmatched give straight answers, the stronger may take it up
                        0 -> when (com.logie.brink.engine.Talk.threaten(band, bands, game.player, game.inventory.equipped, game.companion?.let { it.health > 0 } == true, game.camp.day)) {
                            com.logie.brink.engine.Stand.COWED -> converse(listOf("They back up until the wall stops them.", "\u201CAll right. All right. Ask what you want.\u201D"), null)
                            com.logie.brink.engine.Stand.FIRM -> converse(listOf("\u201CWe heard you.\u201D", "They do not move."), null)
                            com.logie.brink.engine.Stand.PROVOKED -> note(say(Dialogue.hostile), "They were waiting for a reason.") { fight() }
                        }
                        1 -> aim("Exploit", kids = true) { t -> settle(Nerve.Act.EXPLOIT, "Exploit", t) { hit, perfect -> val p = bands.exploit(band, rnd, game.inventory, game.player, t, resist = !hit, bonus = perfect)
                            if (p == null) note(say(Dialogue.hostile), "They will not stand for it.") { fight() }
                            else {
                                // What happens is not shown: the screen goes to black, and comes back on what it left behind.
                                away(band); val n = t.count { !it.adult }
                                lateinit var fade: FadeView
                                fade = FadeView(this) {
                                    note(say(Dialogue.exploited), if (n == 1) "You steal the child's candy." else if (n > 1) "You steal the children's candy." else "",
                                        "They are gone.") { back(0.5f) }
                                    layer.removeView(fade)
                                }
                                layer.addView(fade, FrameLayout.LayoutParams(MATCH, MATCH)); busy = fade
                            } } }
                        2 -> aim("Degrade", kids = true) { t -> settle(Nerve.Act.DEGRADE, "Degrade", t) { hit, perfect -> val p = bands.degrade(band, rnd, game.inventory, t, resist = !hit, bonus = perfect)
                            if (p == null) note(say(Dialogue.hostile), "They snap.") { fight() }
                            else { away(band); note(say(Dialogue.broken), handed(p.given, p.left, "They run, dropping: ", "They run with what they have.")) { back(0.5f) } } } }
                        // cowed, they come without a fight; otherwise it is a fight, and the ones beaten are taken
                        3 -> aim("Enslave") { t -> settle(Nerve.Act.ENSLAVE, "Enslave", t) { hit, perfect ->
                            if (!hit) note(say(Dialogue.hostile), "They will not go quietly.") { fight(t, captured = true) }
                            else { val all = bands.capture(band, t, cowed = perfect)
                                if (all) away(band) else houseRooms.setPeople(band.members, false)
                                note(say(Dialogue.broken), if (perfect) "There is no fight left in them at all." else "", if (t.size == 1 && !all) "They are marched to the base and put to work. The rest will not forget it." else "They are marched to the base and put to work.") { back(0.5f) } }
                        } }
                        else -> converse(listOf("They wait."), null)
                    }
                }
                val day = game.camp.day
                /** What was answered, and under it what a sharp listener notices when it was not straight. */
                fun told(t: com.logie.brink.engine.Tip): List<String> = listOfNotNull("\u201C${t.text}\u201D", t.motive?.takeIf { com.logie.brink.engine.Talk.reads(game.player) }?.tell)
                /** The barter table; back from it, the list again. */
                fun trade() {
                    val table = TradeView(this, game, band, who) { busy = layer; show(layer); converse(listOf("They wait."), null) }
                    busy = table; show(table)
                }
                /** Offering help: what they would ask for, and the answer to it. */
                fun request() {
                    val reqs = com.logie.brink.engine.Requests
                    val r = band.ties.request ?: reqs.of(band, game.neighborhood, day)
                    if (r == null) { converse(listOf(if (band.members.size > 1) "\u201CWe want nothing from you.\u201D" else "\u201CI want nothing from you.\u201D"), null); return }
                    if (r.accepted) {
                        converse(listOf(if (reqs.settle(r, game.neighborhood)) "\u201CIt is quiet over there now. We heard. Thank you.\u201D" else "\u201CYou said you would see to number ${r.house?.number}. We are still waiting.\u201D"), null); return }
                    val item = r.want == com.logie.brink.engine.Want.FOOD || r.want == com.logie.brink.engine.Want.MEDICINE
                    val can = reqs.affords(r, game.inventory)
                    val yes = if (item) (if (can) "Give it" else "Give it (nothing of the kind in the bag)") else if (r.want == com.logie.brink.engine.Want.ESCORT) "Walk them there now" else "Say you will see to it"
                    ask(layer, who, listOf("\u201C${r.line}\u201D"), listOf(yes, "Refuse", "Not now"), face, sub, gauge) { pick ->
                        when (pick) {
                            0 -> if (item) { val gave = reqs.give(r, bands, game.inventory)
                                    converse(if (gave != null) listOf(say(Dialogue.thanks), "You give them the ${gave.name}.") else listOf("You have nothing of the kind to give."), null) }
                                else if (r.want == com.logie.brink.engine.Want.ESCORT) { val hurt = reqs.escort(r, game, rnd); away(band)
                                    note(say(Dialogue.thanks), "You walk them to number ${r.house?.number} and see them in." + if (hurt > 0) " Something came out of a side gate on the way. You are hurt." else "") { back(0.5f) } }
                                else { reqs.accept(r); converse(listOf("\u201CNumber ${r.house?.number}. Within three days, if you can.\u201D", "They will hold you to it."), null) }
                            1 -> { reqs.refuse(r, bands); converse(listOf("\u201CThen we know where we stand.\u201D", "They will remember being turned away."), null) }
                            else -> converse(listOf("They wait."), null)
                        }
                    }
                }
                /** What can be raised with them. The answers come from how things really are, unless they have a reason to say otherwise. */
                fun topics() {
                    val talk = com.logie.brink.engine.Talk
                    if (!talk.open(band, day)) { converse(listOf("They have nothing to say to you. Not today."), null); return }
                    ask(layer, who, listOf("They wait."), listOf("Ask about the area", "Ask about them", "Ask for help", "Offer help", "Pass the time", "Back"), face, sub, gauge) { pick ->
                        when (pick) {
                            0 -> converse(told(talk.area(band, game.neighborhood, day)), null)
                            1 -> converse(told(talk.self(band, bands, day)), null)
                            2 -> { val h = talk.help(band, game.neighborhood, game.inventory, day)
                                converse(listOf("\u201C${h.text}\u201D") + listOfNotNull(h.given?.let { "They give you the ${it.name}." }) + (h.tip?.let { told(it) } ?: emptyList()), null) }
                            3 -> request()
                            4 -> { bands.talk(band, rnd); if (game.player.has(com.logie.brink.engine.Perk.SILVER_TONGUE)) band.sour(10); converse(listOf(say(if (band.mood == Mood.FRIENDLY) Dialogue.friendly else Dialogue.wary)), null) }
                            else -> converse(listOf("They wait."), null)
                        }
                    }
                }
                // One list for everything that can be done with them. When they came to the player it is on a clock, and theirs to settle when it runs out.
                converse = { lines, wait ->
                    val can = bands.recruitable(band)
                    ask(layer, who, lines, listOf("Talk", "Trade", "Share", if (can) "Recruit" else "Recruit (needs 76+)", "Threaten", "Attack", "Leave"), face, sub, gauge, wait) { pick ->
                        when (pick) {
                            -1 -> if (band.mood == Mood.HOSTILE) fight() else { val p = bands.release(band, rnd, game.inventory); away(band)
                                note(say(if (p.given.isNotEmpty()) Dialogue.thanks else Dialogue.parting), handed(p.given, p.left, "They hand you: ", "They take their chance and slip out.")) { back(0.5f) } }
                            4 -> threaten()
                            5 -> aim("Attack", kids = true) { fight(it) }
                            6 -> {
                                // people with a grudge do not always let the player walk; otherwise it is even odds who goes
                                if (band.mood == Mood.HOSTILE && rnd.nextFloat() < 0.5f) note(say(Dialogue.hostile), "They cut you off.") { fight() }
                                else if (bands.flee(band, rnd)) { away(band); note(say(Dialogue.parting), "They take their chance and slip out.") { back(0.5f) } }
                                else walkAway()
                            }
                            else -> if (!bands.calm(band, rnd)) note(say(Dialogue.hostile), "They are past talking.") { fight() }
                            else when (pick) {
                                0 -> topics()
                                1 -> trade()
                                2 -> { val r = bands.share(band, rnd, game.inventory, haggle = game.player.has(com.logie.brink.engine.Perk.HAGGLER) || bands.reputation >= 75)
                                    converse(listOf(say(Dialogue.thanks), when {
                                        r.gave != null -> "You give them the ${r.gave!!.name}."
                                        r.got != null -> "They give you the ${r.got!!.name}."
                                        r.left != null -> "They offer you the ${r.left!!.name}, but your bag is full."
                                        else -> "Neither of you has anything to spare."
                                    }), null) }
                                else -> if (bands.recruit(band)) { away(band); val won = visit.joined(band, game); note(say(Dialogue.joining), "They pack up and head for the base." + (won?.let { " $it" } ?: "")) { back(0.5f) } }
                                    else converse(listOf(say(Dialogue.refusing), "They are not ready to follow you."), null)
                            }
                        }
                    }
                }
                val hello = "\u201C" + Dialogue.greeting(band, knife, reputation = bands.reputation) + "\u201D"; band.met++
                // something promised them may have been done since
                val kept = band.ties.request?.takeIf { com.logie.brink.engine.Requests.settle(it, game.neighborhood) }?.let { "They have heard that number ${it.house?.number} is quiet, and who saw to it." }
                converse(listOfNotNull(hello, kept), if (approached) 8f else null)
            }
        }
        busy = layer; show(layer)
    }

    private val npcSprites by lazy { ZombieSprites(assets, "npcs", "npcs.json") }
    private val npcIds by lazy { npcSprites.models.map { it.id } }

    /** A sheet with choices over [over]; it goes away when one is picked. With a [face] it is somebody talking, in the
     *  box along the bottom, unless [sheet] keeps it a sheet with their face at its corner. */
    private fun ask(over: FrameLayout, title: String, lines: List<String>, options: List<String>, face: PromptView.Face? = null,
                    sub: String = "", gauge: (() -> Pair<Int, String>)? = null, seconds: Float? = null, sheet: Boolean = false, onPick: (Int) -> Unit) {
        if (face != null && !sheet) {
            // somebody is speaking: their box along the bottom, the words coming out as they are said
            lateinit var talk: TalkView
            talk = TalkView(this, face, title, sub, lines, options, gauge, seconds) { over.removeView(talk); onPick(it) }
            over.addView(talk, FrameLayout.LayoutParams(MATCH, MATCH))
            Tutorial.hold(this, com.logie.brink.engine.Topic.PEOPLE, talk)
            talk.alpha = 0f; talk.animate().alpha(1f).setDuration(140L).start()
            busy = talk
            return
        }
        lateinit var prompt: PromptView
        prompt = PromptView(this, title, lines, options, face) { over.removeView(prompt); onPick(it) }
        over.addView(prompt, FrameLayout.LayoutParams(MATCH, MATCH))
        prompt.alpha = 0f; prompt.translationY = resources.displayMetrics.heightPixels * 0.04f
        prompt.animate().alpha(1f).translationY(0f).setDuration(160L).start()
        busy = prompt
    }
    /** One of the five, met: what they say, what can be answered (what cannot be paid for is marked), and what came of it. */
    private fun stranger(over: FrameLayout, r: com.logie.brink.engine.Recruit, then: () -> Unit) {
        val can = r.offers.map { game.affords(r, it) }
        // their portrait at the sheet's corner
        val face = PromptView.Face(humanSprites, r.who, com.logie.brink.engine.Look())
        ask(over, r.title, r.lines, r.offers.mapIndexed { i, o -> if (can[i]) o.label else o.label + " (nothing to give)" } + listOf("Ask who they are", "Ask about the streets"), face, sheet = true) { i ->
            // asking costs nothing and settles nothing; what they say of the streets is true
            if (i == r.offers.size) { tell(over, r.title, com.logie.brink.engine.Talk.stranger(r.who), face) { stranger(over, r, then) }; return@ask }
            if (i == r.offers.size + 1) { val all = com.logie.brink.engine.Talk.facts(game.neighborhood, null)
                tell(over, r.title, "\u201C" + all[game.camp.day % all.size].text + "\u201D", face) { stranger(over, r, then) }; return@ask }
            val o = r.offers.getOrNull(i)
            if (o == null || !can[i]) { stranger(over, r, then); return@ask }
            val joined = game.answer(r, o); game.waking = false; keep()
            syncHero()
            tell(over, r.title, o.after + if (joined != null) " ${joined.growth.name} has joined you." else "", face) { then() }
        }
    }
    private fun tell(over: FrameLayout, title: String, line: String, face: PromptView.Face? = null, then: () -> Unit) =
        ask(over, title, listOf(line), listOf("OK"), face, sheet = true) { then() }

    private fun handed(given: List<ItemType>, left: List<ItemType>, lead: String, nothing: String): String = when {
        given.isNotEmpty() -> lead + given.joinToString(", ") { it.name } + "." + if (left.isNotEmpty()) " Your bag had no room for the rest." else ""
        left.isNotEmpty() -> "They offer you ${left[0].name}, but your bag is full."
        else -> nothing
    }

    /** Back at the base from a house. People let go earlier may have been by: a band with a grudge tries the door, a
     *  friendly one leaves something. */
    private fun home(over: FrameLayout) {
        // over snow the way in is a choice: straight to the door, or round about with the tracks brushed out behind
        if (game.snowHome) { val can = game.canHide
            ask(over, "Coming home", listOf("Snow lies between the street and the door, and whatever crosses it shows.",
                "Walked straight in, your tracks lead to the house until fresh snow covers them or it melts: scouts and anybody following are half again as likely.",
                if (can) "The long way round, brushing the trail out behind you, takes one more section of the day and leaves nothing." else "There is no daylight left for the long way round."),
                listOf("Walk straight in", if (can) "Take the long way and brush it out (1 section)" else "Take the long way (too late in the day)")) { pick ->
                if (pick == 1 && !can) home(over) else comeIn(pick == 1) }
        } else comeIn(false)
    }
    private fun comeIn(hide: Boolean) {
        // raiders may have come while the party was out: it is told with the rest on the way in
        com.logie.brink.engine.Raids.away(game, kotlin.random.Random.Default, npcIds)?.let { game.notices.addAll(it.lines) }
        game.notices.addAll(game.roads.settle(game))              // the back streets, a long wait and overstaying in the house each cost a section more
        game.arrive(hide)                                         // the trip was a section of the day, or two in rain or deep snow; one more for the long way
        away = false; keep()
        curtain(game.camp.hour.label.uppercase(), "Day ${game.camp.day}") {
            busy = null; show(baseLayer); syncHero(); syncTime()
            val lines = game.notices.toList(); game.notices.clear()
            if (!game.canAct) midnight(lines) else if (lines.isNotEmpty()) ask(baseLayer, "Day ${game.camp.day}", lines, listOf("OK")) { busy = null }
        }
    }
    /** Midnight: nothing is left to do but sleep, and it will be a short night. */
    private fun midnight(lines: List<String>): Unit = ask(baseLayer, "Midnight", lines + "It is too late for anything but sleep, and it will be a short night.", listOf("Sleep")) { sleep() }
    /** To bed: the day ends, and the next one starts with whatever the night brought. */
    private fun sleep(): Unit = curtain("DAY ${game.camp.day + 1}", "Morning") { morning() }
    /** The base's rooms in the light of the section of the day it is. */
    private fun syncTime() { syncRooms(); syncSky(); feed.outlook = game.outlook; rooms.household = game.party.map { it.growth.id }.toSet()
        feed.tracks = game.tracks(); feed.trails = game.trails.toList()
        Tutorial.state(this, game)
        feed.yardShut = !game.camp.breached; feed.optics = game.camp.level(com.logie.brink.engine.Upgrade.OPTICS) > 0; feed.vague = game.vague
        feed.log = if (game.camp.hour == com.logie.brink.engine.Hour.MORNING) game.log.toList() else emptyList()
        feed.scanner = game.camp.level(com.logie.brink.engine.Upgrade.SCANNER) > 0
        feed.lurkLine = when (game.lurker) { Game.Lurk.WOUNDED -> "Somebody is down on the pavement out front. Tap them to go out."; Game.Lurk.REFUGEES -> "A family is passing the front of the house. Tap them to call them over."; else -> "Somebody is standing out front. Tap them to go out." }
        feed.hero = game.player.growth.id; feed.lurker = game.lurker != null
        feed.onConfront = { confront() }
        syncCams()
        feed.setTime(when (game.camp.hour) { com.logie.brink.engine.Hour.MORNING -> TimeOfDay.MORNING; com.logie.brink.engine.Hour.AFTERNOON -> TimeOfDay.DAY
            com.logie.brink.engine.Hour.NIGHT -> TimeOfDay.EVENING; else -> TimeOfDay.NIGHT }) }
    /** The season's tint for the section of the day, and whatever snow is coming down, for every outdoor picture. */
    private fun syncSky() { RainFx.season = game.outlook.season.wash(game.camp.hour); RainFx.snow = game.outlook.snow }
    private fun syncRooms(): Unit = rooms.setTime(when (game.camp.hour) {
        com.logie.brink.engine.Hour.MORNING -> TimeOfDay.MORNING; com.logie.brink.engine.Hour.AFTERNOON -> TimeOfDay.DAY
        com.logie.brink.engine.Hour.NIGHT -> TimeOfDay.EVENING; else -> TimeOfDay.NIGHTLIGHT })
    /** A section of the day went on something at the base: says [line], and sends to bed when that was the last. */
    /** Out on the step with whoever was watching the house. */
    private fun confront() {
        val who = game.lurker ?: return
        busy = null; show(baseLayer)
        val rnd = kotlin.random.Random.Default
        val bands = game.neighborhood.bands
        game.cams.ambush?.let { ambushed(it); return }
        fun gained(items: List<ItemType>): String { game.stash.addAll(items); return if (items.isEmpty()) "They had nothing." else "Into the stash: " + items.joinToString(", ") { it.name } + "." }
        fun done(line: String) { game.dealt(); syncTime(); tell(baseLayer, "Out front", line) { busy = null } }
        fun fightThem(band: com.logie.brink.engine.Band, won: () -> Unit) {
            val view = BattleView(this, game, game.fight(band.enemies(), spoils = band.loot)) { result ->
                busy = null; show(baseLayer)
                if (result == BattleState.WON) won() else if (result == BattleState.LOST) fallen() else { game.dealt(); syncTime() }
            }
            busy = view; show(view)
        }
        /** Questions put from the step before anything is done: who they are, who sent them, what they want. A sharp listener is shown when an answer was not straight. */
        fun questions(band: Band?, lines: List<String>, extra: List<Pair<String, () -> Unit>>, back: () -> Unit) {
            val asks = com.logie.brink.engine.Ask.values().toList()
            ask(baseLayer, "Out front", lines, asks.map { it.label } + extra.map { it.first } + "Enough talk") { i ->
                val more = extra.getOrNull(i - asks.size)
                if (i in asks.indices) { val t = com.logie.brink.engine.Doorstep.answer(game, who, asks[i], band)
                    questions(band, listOfNotNull("\u201C${t.text}\u201D", t.motive?.takeIf { com.logie.brink.engine.Talk.reads(game.player) }?.tell), extra, back) }
                else if (more != null) more.second() else back()
            }
        }
        if (who == Game.Lurk.WOUNDED) {
            val band = bands.wanderers(rnd, npcIds, 1)
            fun step() { ask(baseLayer, "Out front", listOf("A stranger, face down, breathing. A bag under one arm. Nobody else on the street that you can see."), listOf("Carry them in (1 healing item)", "Take the bag", "Leave them", "Talk to them")) { i ->
                when (i) {
                    3 -> questions(band, listOf("One eye opens. They are listening."), emptyList()) { step() }
                    0 -> { val at = game.stash.indexOfFirst { it.kind == com.logie.brink.engine.ItemKind.HEAL }
                        if (at < 0) tell(baseLayer, "Out front", "There is nothing in the stash to treat them with.") { busy = null }
                        else { game.stash.removeAt(at); game.deed(com.logie.brink.engine.Deed.HELP); bands.settle(band); done("They come round on the kitchen floor two hours later and do not ask where they are. One more at the base, and one more mouth. " + gained(band.loot.toList().also { band.loot.clear() })) } }
                    1 -> { val took = bands.fleece(band); bands.heard(rnd); done("They do not wake while you take it. If anybody was watching from a window, they saw. " + gained(took)) }
                    else -> { game.deed(com.logie.brink.engine.Deed.ABANDON); done("You go back in. When you look again the pavement is empty.") }
                }
            } }
            step(); return
        }
        if (who == Game.Lurk.REFUGEES) {
            val band = bands.wanderers(rnd, npcIds, 2 + rnd.nextInt(2))
            fun step() { ask(baseLayer, "Out front", listOf("${band.members.size} of them, with bags. They stop when you raise a hand, and the one in front keeps the others behind.", "They know now that somebody lives here."), listOf("Offer them a place", "Trade (1 healing item for a part)", "Let them in, then turn on them", "Send them on", "Talk to them")) { i ->
                when (i) {
                    4 -> {
                        // what they ask for can be handed out from the stash, and they go on
                        val r = com.logie.brink.engine.Doorstep.want(game, band)
                        val handOut: () -> Unit = {
                            val gave = if (r == null) null else com.logie.brink.engine.Requests.give(r, bands, null, game.stash)
                            if (gave == null) tell(baseLayer, "Out front", "There is nothing of the kind in the stash.") { step() }
                            else { bands.noise(1f); done("You hand out the ${gave.name}. They take it, and go on up the street. They will say where they got it.") }
                        }
                        val extra: List<Pair<String, () -> Unit>> = if (r == null) emptyList() else listOf("Give them ${r.ask} from the stash" to handOut)
                        questions(band, listOf("The one in front waits for you to speak."), extra) { step() }
                    }
                    0 -> { bands.settle(band); done("They come in without believing it. ${band.members.size} more at the base, and ${band.members.size} more mouths. " + gained(band.loot.toList().also { band.loot.clear() })) }
                    1 -> { val at = game.stash.indexOfFirst { it.kind == com.logie.brink.engine.ItemKind.HEAL }; val part = com.logie.brink.engine.ItemCatalog.all.filter { it.kind == com.logie.brink.engine.ItemKind.PART }.random(rnd)
                        if (at < 0) { bands.noise(3f); done("You have nothing they want. They go on, and they will remember the house.") }
                        else { game.stash.removeAt(at); game.stash.add(part); bands.noise(3f); done("A fair swap on the step: ${part.name}. They go on, and they will remember the house.") } }
                    2 -> ask(baseLayer, "Inside", listOf("The door is shut behind them. They are looking at the room, not at you."), listOf("Take everything they have", "Kill them", "Keep them to work")) { j ->
                        when (j) {
                            0 -> done("They are put out of the back with nothing. " + gained(bands.fleece(band)) + " They know the house, and they will not forget it.")
                            1 -> fightThem(band) { bands.felled(band, band.adults); done("It is over quickly. Nobody outside heard, or nobody has come. " + gained(band.loot.toList().also { band.loot.clear() })) }
                            else -> { bands.capture(band, cowed = true); done("They are shown where they will sleep, and what happens if they try the door.") }
                        }
                    }
                    else -> { bands.noise(3f); done("They go on up the street. They know somebody lives here now.") }
                }
            } }
            step(); return
        }
        fun kerb() { ask(baseLayer, "Out front", listOf(if (who == Game.Lurk.SCOUT) "He does not run. He looks past you at the door, and at the windows, and then at you." else "They stop when they see you come out, half turned to go, and wait to see what you will do."),
            listOf("Warn them off", "Attack", "Go back in", "Talk to them")) { i ->
            when (i) {
                3 -> {
                    // talked down, they go and report nothing: it takes looking more dangerous than they are paid to face
                    val send: () -> Unit = {
                        if (com.logie.brink.engine.Doorstep.talkDown(game, who)) { syncTime()
                            tell(baseLayer, "Out front", if (who == Game.Lurk.SCOUT) "He looks at what you are holding, and at who is behind you, and decides the house is not worth what he is paid. He will report nothing." else "They nod, once, and go back the way they came. Nobody will hear from them which door it was.") { busy = null } }
                        else tell(baseLayer, "Out front", "They hear it, and do not move. It will take more than words from where you are standing.") { kerb() }
                    }
                    questions(null, listOf(if (who == Game.Lurk.SCOUT) "He waits, with his hands where you can see them." else "They wait, half turned to go."), listOf("Tell them to go, and to say nothing" to send)) { kerb() }
                }
                0 -> { val ok = game.warn(rnd); syncTime()
                    tell(baseLayer, "Out front", if (ok) "They go, and do not look back. You do not think you will see them again." else "They hear you out, and go. You do not think that is the end of it.") { busy = null } }
                1 -> { val band = game.neighborhood.bands.loner(rnd, npcIds); val had = shotsLeft()
                    val view = BattleView(this, game, game.fight(band.enemies(), spoils = band.loot, where = com.logie.brink.engine.Spot.STREET)) { result ->
                        busy = null; show(baseLayer)
                        if (shotsLeft() < had) game.supplies.gunfire(game)
                        if (result == BattleState.WON) { game.dealt(); game.cams.fell(1); game.neighborhood.bands.heard(rnd); syncTime()
                            // whoever sent them knows which house they were sent to
                            com.logie.brink.engine.Doorstep.sender(game, who)?.let { game.factions.fought(it, com.logie.brink.engine.Doorstep.SCOUT_LOST) }
                            tell(baseLayer, "Out front", "Whatever they came to learn, nobody will hear it from them. The body is on your own street.") { busy = null } }
                        else if (result == BattleState.LOST) fallen() else syncTime()
                    }
                    busy = view; show(view) }
                else -> busy = null
            }
        } }
        kerb()
    }
    private fun worked(title: String, line0: String) {
        // night work with the lights out: about one time in three somebody is hurt at it
        val dark = if (!game.camp.lights && !game.canAct && kotlin.random.Random.nextFloat() < Game.DARK) { game.player.health -= 8; listOf("Working by feel in the dark, somebody opens a hand on the tools.") } else emptyList()
        val line = (listOf(line0) + dark + game.notices).joinToString(" "); game.notices.clear(); syncTime(); keep(); if (game.canAct) tell(baseLayer, title, line) { campMenu() } else midnight(listOf(line)) }
    private fun morning() {
        busy = null; show(baseLayer)
        game.notices.addAll(game.newDay(dawn(0))); syncHero(); syncTime()
        game.waking = true; keep(); wake()
    }
    /** The dice for a night and a morning: the same for the same street and day, so a run taken up again rolls them as they were. */
    private fun dawn(salt: Int) = kotlin.random.Random((game.neighborhood.seed * 31 + game.camp.day) * 0x2545F4914F6CDD1DL + salt)
    /** What the morning brings to the door. Each answer to it ends [Game.waking]; until then a run taken up comes back here. */
    private fun wake() {
        val bands = game.neighborhood.bands; val rnd = dawn(1)
        game.recruit(com.logie.brink.engine.Where.DOOR, rnd)?.let { r -> stranger(baseLayer, r) { busy = null }; return }
        val raiders = game.factions.raid(game, rnd, game.raidEase, npcIds)       // who comes, if anybody, follows from the standings
        if (raiders != null) {
            Tutorial.show(this, com.logie.brink.engine.Topic.RAID)
            report()
            // what they are after and what each answer risks is said before the choice
            val raids = com.logie.brink.engine.Raids
            fun over(r: com.logie.brink.engine.Raids.Result, more: List<String> = emptyList()) { game.waking = false; keep(); syncTime(); tell(baseLayer, r.title, (r.lines + more).joinToString(" ")) { busy = null } }
            fun door() {
                val can = raids.canPay(game)
                ask(baseLayer, "At the door", listOf("Somebody is forcing the door.") + raids.stakes(game, raiders),
                    listOf("Fight", "Hide", "Surrender", if (can) "Pay them off (${raids.price(game)} things)" else "Pay them off (not enough)")) { pick ->
                    when (pick) {
                        1 -> raids.hide(game, raiders, rnd).let { r -> staged(RaidScene.Act.HIDE, raiders, r) { over(r) } }
                        2 -> raids.surrender(game, raiders, rnd).let { r -> staged(RaidScene.Act.SURRENDER, raiders, r) { over(r) } }
                        3 -> { val r = raids.pay(game, raiders, rnd); if (r == null) door() else staged(RaidScene.Act.PAY, raiders, r) { over(r) } }
                        else -> staged(RaidScene.Act.FIGHT, raiders) {
                            val had = shotsLeft()
                            val view = BattleView(this, game, game.fight(raiders.enemies(), spoils = raiders.loot.toList())) { result ->
                                game.waking = false; busy = null; show(baseLayer)
                                if (shotsLeft() < had) game.supplies.gunfire(game)
                                if (result == BattleState.WON) over(raids.won(game, raiders))
                                else {
                                    val r = raids.lost(game, raiders, rnd)
                                    val taken = bands.plunder(raiders, game.inventory, rnd)
                                    if (result == BattleState.LOST) fallen()
                                    over(r, if (taken.isEmpty()) emptyList() else listOf("From the bag: " + taken.joinToString(" and ") { "the ${it.name}" } + "."))
                                }
                            }
                            busy = view; show(view)
                        }
                    }
                }
            }
            staged(RaidScene.Act.ARRIVE, raiders) { door() }      // first they are seen coming up the drive
            return
        }
        // People held at the base may turn on the player; otherwise whoever lives there has been busy.
        val rebels = bands.revolt(rnd, game.revoltHeat)
        if (rebels != null) {
            report()
            ask(baseLayer, "Revolt", listOf("${rebels.title}, the people you put to work, have got loose and are waiting for you."), listOf("Put it down")) {
                val had = shotsLeft()
                val view = BattleView(this, game, game.fight(rebels.enemies(), spoils = emptyList())) { result ->
                    game.waking = false; busy = null; show(baseLayer)
                    if (shotsLeft() < had) game.supplies.gunfire(game)
                    if (result == BattleState.WON) { keep(); tell(baseLayer, "Put down", "They are back at work.") { busy = null } }
                    else { bands.escaped(rebels, rnd); val taken = bands.plunder(rebels, game.inventory, rnd); if (result == BattleState.LOST) fallen() else keep()
                        tell(baseLayer, "They got away", if (taken.isEmpty()) "They are out, and they will be back." else "They are out with " + taken.joinToString(" and ") { "the ${it.name}" } + ", and they will be back.") { busy = null } }
                }
                busy = view; show(view)
            }
            return
        }
        // with morale low less gets made
        val made = if (rnd.nextFloat() < game.supplies.output) bands.produce(rnd, game.inventory) else null
        val gift = bands.visit(rnd, game.inventory); game.waking = false; keep()
        val lines = game.notices.toList().also { game.notices.clear() } + listOfNotNull(made?.let { handed(it.given, it.left, "The people at the base have for you: ", "") }, gift?.let { handed(it.given, it.left, "People you were kind to came by and left: ", "") })
        if (lines.isNotEmpty()) ask(baseLayer, "Day ${game.camp.day}", lines, listOf("OK")) { busy = null; caller() } else caller()
    }

    /** A raid at the door played out in pictures (it decides nothing; [r] is how it was settled, when it has been). A tap
     *  skips it. The base comes back up after it, except before the fight, which [then] puts up itself. */
    private fun staged(act: RaidScene.Act, band: Band, r: com.logie.brink.engine.Raids.Result? = null, then: () -> Unit) {
        val scene = RaidScene(this, game, band, act, found = r?.found == true, carried = r?.taken?.isNotEmpty() == true) {
            busy = null; if (act != RaidScene.Act.FIGHT) show(baseLayer); then() }
        busy = scene; show(scene)
    }

    // ---- the one saved run
    private val store by lazy { SaveStore(this) }
    /** A run is under way, taken up or begun; while the start screen is up nothing is written. */
    private var playing = false
    /** Out of the door on a trip, until back in: what happens out there is not saved. */
    private var away = false
    /** [Game.runs] when the save was last written: when it moves, that run is over. */
    private var ended = 0
    /** Writes the run at a safe point at the base. When the run has ended since, its save is deleted instead, and the run
     *  that starts in its place is written from its own next safe point. */
    private fun keep() {
        if (!playing || away) return
        if (game.runs != ended) { ended = game.runs; store.clear(); return }
        store.write(Save.write(game))
    }
    /** A run taken up from its save: an unsettled morning goes on where it was; otherwise what was not yet told is told,
     *  and whoever is at the door is answered. */
    private fun resume() {
        if (game.waking) { wake(); return }
        val lines = game.notices.toList(); game.notices.clear()
        if (lines.isEmpty()) caller() else ask(baseLayer, "Day ${game.camp.day}", lines, listOf("OK")) { busy = null; caller() }
    }

    /** Somebody who knows the way has come to the door asking for something: it is given from the stash, or they are turned away. */
    private fun caller() {
        val bands = game.neighborhood.bands; val r = bands.dealings.caller ?: return
        val reqs = com.logie.brink.engine.Requests; val can = reqs.affords(r, null, game.stash)
        val name = com.logie.brink.engine.Talk.name(r.band).replaceFirstChar { it.uppercase() }
        ask(baseLayer, "At the door", listOf("$name ${if (r.band.members.size > 1) "are" else "is"} on the step, asking for ${r.ask}.", "\u201C${r.line}\u201D"),
            listOf(if (can) "Give it from the stash" else "Give it (nothing of the kind in the stash)", "Turn them away")) { i ->
            if (i == 0 && !can) { caller(); return@ask }
            val line = if (i == 0) "You hand out the ${reqs.give(r, bands, null, game.stash)?.name}. They take it without counting it, and go."
                else { reqs.refuse(r, bands); "The door is shut on them. They stand on the step a while, and go." }
            val said = (listOf(line) + game.notices).joinToString(" "); game.notices.clear()
            tell(baseLayer, "At the door", said) { busy = null }
        }
    }

    private val humanSprites by lazy { ZombieSprites(assets, "humans", "humans.json") }
    /** Camp > People, with a talk for everybody in the party and for each household living here. */
    private fun people() { PeopleView(this, game, onTalk = { talkAtBase(it) }, onHouse = { household(it) }) { busy = null; show(baseLayer); campMenu() }.also { busy = it; show(it) } }

    /** A talk with [p] at the base: how they are, what they make of how they are led, what worries them, what they know of the streets, their hurts seen to, or a warning. */
    private fun talkAtBase(p: com.logie.brink.engine.Player) {
        busy = null; show(baseLayer)
        val company = com.logie.brink.engine.Company
        val who = if (company.named(p)) p.growth.name else p.name
        val face = PromptView.Face(humanSprites, p.growth.id, com.logie.brink.engine.Look())
        val gauge = { p.approval to com.logie.brink.engine.Standing.mood(p.approval).uppercase() }
        val sub = com.logie.brink.engine.Standing.word(p.align).lowercase()
        fun menu(lines: List<String>) {
            ask(baseLayer, who, lines, listOf("How are you?", "How am I leading?", "What worries you?", "The streets", "Tend their hurts", "Warn them", "Back"), face, sub, gauge) { pick ->
                when (pick) {
                    0 -> menu(company.how(game, p))
                    1 -> menu(company.leader(game, p))
                    2 -> menu(company.worries(game, p))
                    3 -> menu(listOf("\u201C" + company.area(game, p).text + "\u201D"))
                    4 -> { val item = company.tend(game, p)
                        menu(listOf(if (item != null) "You dress it with the ${item.name}. They let you." else if (p.health >= p.maxHealth) "There is nothing wrong with them that you can dress." else "There is nothing in the stash to do it with.")) }
                    5 -> { val had = company.warn(game, p)
                        menu(if (!had) listOf("\u201CWarn me of what? I have done nothing.\u201D", "They think the less of you for it.")
                            else if (p.align > -50) listOf("A long silence.", "\u201CAll right. It was only talk. It stops.\u201D") else listOf("\u201CYou should not have said that out loud.\u201D")) }
                    else -> people()
                }
            }
        }
        menu(listOf("They look up."))
    }

    /** A household living at the base: what they say of themselves, and the door. */
    private fun household(b: Band, lines: List<String> = listOf("They stop what they are doing.")) {
        busy = null; show(baseLayer)
        val bands = game.neighborhood.bands; val speaker = b.speaker
        val face = PromptView.Face(npcSprites, speaker.modelId, npcSprites.rollLook(speaker.modelId, kotlin.random.Random(speaker.lookSeed.toLong())))
        ask(baseLayer, "${speaker.name} ${b.surname}", lines, listOf("Ask about them", "Turn them out", "Back"), face, speaker.trait, { b.disposition to b.mood.name }) { pick ->
            when (pick) {
                0 -> { val t = com.logie.brink.engine.Talk.self(b, bands, game.camp.day)
                    household(b, listOfNotNull("\u201C${t.text}\u201D", t.motive?.takeIf { com.logie.brink.engine.Talk.reads(game.player) }?.tell)) }
                1 -> { com.logie.brink.engine.Betrayal.expel(game, b)
                    val said = (listOf("They are given their things and shown the street. They know the house, and they will not forget which door it was.") + game.notices).joinToString(" "); game.notices.clear()
                    tell(baseLayer, b.title, said) { people() } }
                else -> people()
            }
        }
    }

    /** Rounds in the bag for the gun in hand; 0 with no gun out. Fewer after a fight means shots were fired. */
    private fun shotsLeft(): Int = com.logie.brink.engine.Items.gun(game.inventory.equipped)?.let { game.inventory.rounds(it) } ?: 0
    private fun syncHero() { rooms.hero = game.player.growth.id; houseRooms.hero = game.player.growth.id; rooms.household = game.party.map { it.growth.id }.toSet() }
    /** Somebody fell: home hurt, or under permadeath gone, with whoever is next in front. */
    private fun fallen() { game.collapse(); away = false; keep(); syncHero(); baseLayer.post { report() } }
    /** Tells what has happened and has not been told. */
    private fun report() {
        if (game.notices.isEmpty()) return
        val lines = game.notices.toList(); game.notices.clear()
        ask(baseLayer, "Day ${game.camp.day}", lines, listOf("OK")) { busy = null }
    }

    /** The camp sheet: what is built (paid for in parts from the stash), and the jobs of the people living there. */
    private fun campMenu() {
        val camp = game.camp; val b = game.neighborhood.bands; val ups = com.logie.brink.engine.Upgrade.values()
        val mouths = game.party.size + (b.residents + b.captives).sumOf { it.members.size }
        val left = com.logie.brink.engine.Hour.MIDNIGHT.ordinal - camp.hour.ordinal
        ask(baseLayer, "Camp: ${camp.hour.label.lowercase()}, day ${camp.day}", listOf(
            if (left > 0) "$left of the day's sections left. Building, cooking, repairs, the bench, treating wounds, a nap and a trip out each take one." else "Midnight: only sleep is left.",
            "Parts in the stash: ${camp.parts(game.stash)}. " + (if (game.supplies.rationed) "Food: ${game.supplies.portions(game.stash)} portions for $mouths mouths a day (${game.supplies.days(game.stash, mouths)} days). Medicine: ${game.stash.count { it.kind == com.logie.brink.engine.ItemKind.HEAL }}."
                else "Things to eat in the stash: ${game.stash.count { it.kind == com.logie.brink.engine.ItemKind.FOOD || it.kind == com.logie.brink.engine.ItemKind.HEAL }}, for $mouths mouths (one thing feeds six a day).") + if (camp.cooked) " A meal is cooked for tonight." else "",
            "Morale ${game.supplies.morale} (${game.supplies.mood.lowercase()}). Reputation ${b.reputation}." + (if (camp.breached) " The barricades are forced and need mending." else "") + " Season: ${game.season.label.lowercase()}." +
                (if (game.outlook.chill) (if (camp.fire) " A fire will be lit tonight, and its smoke seen." else " No fire tonight: the house will be cold.") else "")),
            listOf("Build", "Work", if (camp.hour == com.logie.brink.engine.Hour.NIGHT) "Go to bed" else if (left > 0) "Sleep until morning" else "Sleep", "Jobs", "Journal", "People", "Help", "Cameras", "Close")) { pick ->
            when (pick) {
                0 -> ask(baseLayer, "Build", listOf("Each level takes parts from the stash and a section of the day."),
                    ups.map { u -> if (camp.level(u) >= com.logie.brink.engine.Camp.MAX_LEVEL) "${u.label} ${camp.level(u)} (built)" else "${u.label} ${camp.level(u)} > ${camp.level(u) + 1}  (${camp.cost(u, game.stash)} parts)" } + "Back") { i ->
                    if (i >= ups.size) campMenu()
                    else if (game.build(ups[i])) worked(ups[i].label, "Built. ${ups[i].effect}.")
                    else tell(baseLayer, ups[i].label, if (!game.canAct) "It is too late to start on that." else "That cannot be built now: it takes parts from the stash.") { campMenu() }
                }
                1 -> ask(baseLayer, "Work", listOf("Each of these takes a section of the day."),
                    listOf("Cook a meal (1 food)", "Treat wounds (1 healing item)", "Nap", if (camp.breached) "Mend the barricades (1 part)" else "Barricades are sound", game.bitten?.let { "Take off ${it.growth.name}'s ${it.bitten!!.first.label} (1 healing item)" } ?: "Nobody is bitten", if (camp.pile > 0) "Brace the fence (1 part)" else "The fence is clear", if (camp.lights) "Lights: ON after dark" else "Lights: OFF after dark", if (camp.fire) "Fire: ON on cold nights" else "Fire: OFF on cold nights", "Back")) { i ->
                    when (i) {
                        0 -> if (game.cook()) worked("Cooked", "A hot meal for tonight: it goes further than the same food cold, and everybody sleeps the better for it. The smell of it carries.")
                            else tell(baseLayer, "Cook", if (camp.cooked) "There is already a meal for tonight." else if (!game.canAct) "It is too late to cook." else "There is nothing in the stash to cook.") { campMenu() }
                        1 -> if (game.treat()) worked("Treated", "Everybody's wounds are seen to.")
                            else tell(baseLayer, "Treat wounds", if (!game.canAct) "It is too late for that." else "Nobody is hurt, or there is nothing in the stash to treat them with.") { campMenu() }
                        2 -> if (game.nap()) worked("Nap", "An hour lying down. Everybody is a little better for it, and wounds are a day nearer mended.") else campMenu()
                        4 -> { val who = game.bitten
                            if (who == null) campMenu() else if (game.amputate() != null) worked("Done", "It is done with what there was, on the kitchen table. ${who.growth.name} will live.")
                            else tell(baseLayer, "The bite", if (!game.canAct) "It is too late for that tonight." else "There is nothing in the stash to dress it with.") { campMenu() } }
                        5 -> if (game.brace()) worked("Braced", "The fence is shored up and the ones leaning on it pushed off.") else tell(baseLayer, "The fence", if (game.camp.pile == 0) "Nothing is leaning on the fence." else if (!game.canAct) "It is too late for that." else "Bracing it takes a part from the stash.") { campMenu() }
                        6 -> { camp.lights = !camp.lights; tell(baseLayer, "Lights", if (camp.lights) "Lights on after dark: work goes as by day, and the house can be seen from the street." else "Lights out after dark: the house tells nobody it is lived in, and night work may go wrong.") { campMenu() } }
                        7 -> { camp.fire = !camp.fire; tell(baseLayer, "Fire", if (camp.fire) "A fire on nights of cold or snow: everybody heals and mends as usual, and the smoke over the chimney tells the street the house is lived in." else "No fire, whatever the night: nothing shows above the roof, but in cold or snow rest does half the good, nothing mends, and the others think the less of you each night.") { campMenu() } }
                        3 -> if (game.repair()) worked("Mended", "The barricades are sound again.")
                            else tell(baseLayer, "Barricades", if (!camp.breached) "There is nothing to mend." else if (!game.canAct) "It is too late for that." else "Mending them takes a part from the stash.") { campMenu() }
                        else -> campMenu()
                    }
                }
                2 -> sleep()
                3 -> jobsMenu()
                4 -> journal()
                5 -> people()
                6 -> HelpView(this) { busy = null; show(baseLayer); campMenu() }.also { busy = it; show(it) }
                7 -> camerasMenu()
                else -> busy = null
            }
        }
    }
    /** What has been done so far: the tally, the marks earned, the curios found. */
    private fun journal() {
        val r = game.record; val all = com.logie.brink.engine.Feat.values()
        ask(baseLayer, "Journal", listOf(
            "Day ${game.camp.day}. Put down ${r.kills}. Things searched ${r.searched}. Locks picked ${r.locks}. Perfect stops ${r.perfect}. Households brought in ${r.recruited}. Objectives done ${r.objectives}.",
            "Feats ${r.feats.size}/${all.size}: " + (if (r.feats.isEmpty()) "none yet" else r.feats.joinToString(", ") { it.label }) + ".",
            "Next: " + (all.filter { it !in r.feats }.take(3).joinToString("; ") { "${it.label} (${it.what})" }.ifEmpty { "nothing left" }) + ".",
            com.logie.brink.engine.Curios.sets.joinToString("  ") { s -> "${s.name} ${s.items.count { it.id in r.curios }}/${s.items.size}" } + ". A full set leaves something in the stash."),
            listOf("Factions", "Back")) { i -> if (i == 0) factions() else campMenu() }
    }
    /** Camp > Journal > Factions: where each stands and what follows from it, and help asked of the ones that are friends. */
    private fun factions() {
        val f = game.factions; val day = game.camp.day; val all = com.logie.brink.engine.Faction.values().toList()
        val can = all.filter { f.canAsk(it, day) }
        ask(baseLayer, "Factions", all.map { f.line(it, day) } + "Standing moves with what somebody lived to tell: deeds, deals, tolls and tribute paid, fights with their own. What pleases one may anger another.",
            can.map { "Ask ${it.named}: ${f.offer(it).replaceFirstChar { c -> c.lowercase() }}" } + listOf("Back")) { i ->
            val who = can.getOrNull(i)
            if (who == null) journal() else tell(baseLayer, who.label, f.ask(game, who, kotlin.random.Random.Default) ?: "They will not hear it.") { factions() }
        }
    }
    private fun jobsMenu() {
        val camp = game.camp; val b = game.neighborhood.bands; val people = (b.residents + b.captives).take(5)
        // the party's own can be set to the monitors; whoever leads is the one who goes out
        val own = game.party.filter { it !== game.player }
        if (people.isEmpty() && own.isEmpty()) tell(baseLayer, "Jobs", "Nobody lives at the base yet.") { campMenu() }
        else ask(baseLayer, "Jobs", listOf("A tap changes what a household does: guard, scavenger, medic, watch or rest.") +
            (if (own.isEmpty()) emptyList() else listOf("One of your own on watch sits at the monitors while they stay behind: whoever comes to look at the house is reported at once, and the morning log misses nothing.")),
            people.map { "${it.title}: ${camp.job(it).label}" } + own.map { "${it.growth.name}: ${if (game.cams.sentry(it)) "Watch" else "Resting"}" } + listOf("Back")) { pick ->
            if (pick in people.indices) { camp.cycle(people[pick]); jobsMenu() }
            else if (pick - people.size in own.indices) { game.cams.post(own[pick - people.size]); jobsMenu() }
            else campMenu()
        }
    }

    // ---- more from the cameras
    /** Everything the camera screen shows beyond the street's reading, from the game as it stands. */
    private fun syncCams() {
        val c = game.cams
        feed.notes = (1..com.logie.brink.engine.Cameras.BASE).associateWith { c.notes(it) }
        feed.dark = c.broken.toSet()
        feed.fence = com.logie.brink.engine.Cameras.pressed(game.camp.pile)
        feed.bodies = c.bodies
        feed.hidden = c.ambush?.let { it.camera to it.size }
        feed.passer = c.passer?.who
        feed.placed = c.placed.map { PlacedCam(it.name, it.house, it.signal, c.look(it), c.report(it),
            StreetFacts.of(game, game.neighborhood.houses.firstOrNull { h -> h.id == it.house }, c.local(it).raiders)) }
        feed.onLook = { c.look(it) }
        feed.onSearch = { rummage() }
    }
    /** Out of the front door to a body in the street: a look through its pockets, which takes no section. */
    private fun rummage() {
        busy = null; show(baseLayer)
        val r = game.cams.search(kotlin.random.Random.Default)
        syncTime()
        if (r != null) tell(baseLayer, "Out front", r.line) { busy = null }
    }
    /** The one at the kerb was bait. Seen on the other camera first, it can be declined or hit first; otherwise it is walked into. */
    private fun ambushed(trap: com.logie.brink.engine.Ambush) {
        val rnd = kotlin.random.Random.Default
        fun spring(first: Boolean) {
            val band = game.cams.gang(rnd, npcIds, trap.size + 1)
            val foes = game.cams.spring(band, first)
            val view = BattleView(this, game, game.fight(foes, spoils = band.loot, where = com.logie.brink.engine.Spot.STREET)) { result ->
                busy = null; show(baseLayer)
                if (result == BattleState.WON) { game.dealt(); game.cams.fell(foes.size); game.neighborhood.bands.heard(rnd); syncTime()
                    tell(baseLayer, "Out front", "It is over. ${foes.size} of them lie in your own street, and nobody who sent them will hear how it went.") { busy = null } }
                else if (result == BattleState.LOST) fallen() else syncTime()
            }
            busy = view; show(view)
        }
        if (trap.spotted) ask(baseLayer, "Out front", listOf("The one at the kerb is bait. On the other camera you saw ${trap.size} more keeping out of sight of the door, waiting for it to open.",
            "Knowing where they are, you can leave the door shut, or go out the other way and reach the one at the kerb before the rest can close in."),
            listOf("Stay in", "Go out and hit them first")) { i -> if (i == 1) spring(true) else busy = null }
        else tell(baseLayer, "Out front", "You are three steps from the door when the others come round the side of the house: ${trap.size} of them, who were where no camera you looked at could see. The first blow lands before you have turned.") { spring(false) }
    }
    /** At the door of [house], before going in: what a flare seen from here left, and the camera put up here. */
    private fun atDoor(over: FrameLayout, house: MapHouse, then: () -> Unit) {
        val rnd = kotlin.random.Random.Default
        fun camera() {
            val cam = game.cams.at(house)
            if (cam == null) then()
            else ask(over, cam.name, listOf("Your camera is still up over the street here, and working.", "Taking it down takes a section of the day; it goes back in the bag."), listOf("Leave it up", "Take it down")) { i ->
                if (i == 1) tell(over, cam.name, if (game.cams.remove(cam)) "It is down and in the bag." else if (!game.canAct) "It is too late in the day for that." else "There is no room in the bag for it.") { then() }
                else then()
            }
        }
        val flare = game.cams.flareAt(house)
        if (flare == null) { camera(); return }
        if (!flare.armed) { tell(over, "The flare", game.cams.claim(house, rnd) ?: "There is nothing here.") { camera() }; return }
        tell(over, "The flare", "The flare was fired from the front step. Two people with weapons are standing over what is left of whoever fired it, and they have seen you.") {
            val band = game.cams.gang(rnd, npcIds, 2)
            val view = BattleView(this, game, game.fight(band.enemies(), spoils = band.loot, where = com.logie.brink.engine.Spot.ROAD)) { result ->
                if (result == BattleState.LOST) { houseRooms.onBump = null; houseRooms.onMeet = null; fallen(); busy = null; show(baseLayer) }
                else { busy = over; show(over)
                    if (result == BattleState.WON) tell(over, "The flare", game.cams.claim(house, rnd) ?: "There is nothing here.") { camera() }
                    else { game.cams.spent(); tell(over, "The flare", "You get clear of them. Whatever was here is theirs now.") { camera() } } }
            }
            busy = view; show(view)
        }
    }
    /** USE on a camera unit: at a house it asks for a name and puts it up there; at the base there is nowhere it is needed. Null for anything else. */
    private fun useCamera(sheet: StatusView, house: MapHouse?, slot: Int, item: ItemType): String? {
        if (item !== com.logie.brink.engine.Cameras.ITEM) return null
        if (house == null) return "The base is covered already. Carry the camera unit to another house and use it there to put it up."
        game.cams.at(house)?.let { return "There is already a camera here: ${it.name}." }
        if (!game.cams.canPlace(slot, house)) return "No more cameras can be kept up at once (${com.logie.brink.engine.Cameras.MOST})."
        val box = android.widget.EditText(this).apply { setText(game.cams.suggest(house)); setSingleLine(); selectAll()
            filters = arrayOf(android.text.InputFilter.LengthFilter(com.logie.brink.engine.Cameras.NAME)) }
        android.app.AlertDialog.Builder(this).setTitle("Name this camera").setView(box)
            .setPositiveButton("Place") { _, _ ->
                val cam = game.cams.place(slot, house, box.text.toString())
                sheet.say(if (cam == null) "It cannot be put up here." else "${cam.name} is up over the street outside house ${house.number}, ${cam.metres.toInt()} m from the base: signal ${(cam.signal * 100).toInt()}%. It follows the base's cameras on the monitor and is marked on the map.") }
            .setNegativeButton("Cancel") { _, _ -> sheet.say("The camera unit stays in the bag.") }
            .show()
        return "Where the street can be seen from. Give it a name."
    }
    /** Camp > Cameras: the base's cameras that are out, building a camera unit, and the ones put up elsewhere. */
    private fun camerasMenu() {
        val c = game.cams; val down = c.broken.sorted(); val parts = game.camp.parts(game.stash)
        val optics = game.camp.level(com.logie.brink.engine.Upgrade.OPTICS) > 0
        ask(baseLayer, "Cameras", listOf(
            if (down.isEmpty()) "All six of the base's cameras are working." else "Out: " + down.joinToString(", ") { "CAM %02d".format(it) } + ". Mending one takes ${com.logie.brink.engine.Cameras.REPAIR} parts and a section of the day.",
            "A camera unit is put up from the bag at another house (ITEMS there, then USE). Building one takes ${com.logie.brink.engine.Cameras.PARTS} parts, a section, and the night optics. Parts in the stash: $parts.",
            if (c.placed.isEmpty()) "No cameras are up away from the base." else "Up: " + c.placed.joinToString(", ") { "${it.name} (${(it.signal * 100).toInt()}%)" } + "."),
            down.map { "Mend CAM %02d (${com.logie.brink.engine.Cameras.REPAIR} parts)".format(it) } + listOf(if (optics) "Build a camera unit (${com.logie.brink.engine.Cameras.PARTS} parts)" else "Build a camera unit (needs night optics)") +
                c.placed.map { "View ${it.name}" } + listOf("Back")) { i ->
            val at = i - down.size - 1
            when {
                i in down.indices -> if (c.mend(down[i])) worked("Mended", "CAM %02d has a picture again.".format(down[i]))
                    else tell(baseLayer, "Cameras", if (!game.canAct) "It is too late for that." else "Mending it takes ${com.logie.brink.engine.Cameras.REPAIR} parts from the stash.") { camerasMenu() }
                i == down.size -> if (c.assemble()) worked("Built", "A camera unit is in the stash. Pack it for a trip and use it at the house it is to watch.")
                    else tell(baseLayer, "Cameras", if (!game.canAct) "It is too late to start on that." else if (!optics) "That needs the night optics built first." else "That takes ${com.logie.brink.engine.Cameras.PARTS} parts from the stash.") { camerasMenu() }
                at in c.placed.indices -> { busy = null; syncTime(); feed.showPlaced(at); show(feed) }
                else -> campMenu()
            }
        }
    }

    /** What the party member whose figure is [model] has lost, for the bandaged stump on their figure. */
    private fun maimedOf(model: String): Set<com.logie.brink.engine.Limb> = game.party.firstOrNull { it.growth.id == model }?.lost ?: emptySet()

    /** A thing in a base room used for real: the same as the camp sheet's Work, Build, Sleep and Cameras, or the stash. */
    private fun useFixture(use: BaseUse) {
        val camp = game.camp
        when (use) {
            BaseUse.COOK -> if (game.cook()) worked("Cooked", "A hot meal for tonight: it goes further than the same food cold, and everybody sleeps the better for it. The smell of it carries.")
                else tell(baseLayer, "Cook", if (camp.cooked) "There is already a meal for tonight." else if (!game.canAct) "It is too late to cook." else "There is nothing in the stash to cook.") { busy = null }
            BaseUse.NAP -> if (game.nap()) worked("Nap", "An hour lying down. Everybody is a little better for it, and wounds are a day nearer mended.")
                else tell(baseLayer, "Nap", "It is too late for that. Only sleep is left.") { busy = null }
            BaseUse.SLEEP -> sleep()
            BaseUse.CAMERAS -> { syncTime(); show(feed) }
            BaseUse.STASH -> StashView(this, game) { busy = null; show(baseLayer) }.also { busy = it; show(it) }
            BaseUse.BUILD -> { val ups = com.logie.brink.engine.Upgrade.values()
                ask(baseLayer, "Build", listOf("Each level takes parts from the stash and a section of the day."),
                    ups.map { u -> if (camp.level(u) >= com.logie.brink.engine.Camp.MAX_LEVEL) "${u.label} ${camp.level(u)} (built)" else "${u.label} ${camp.level(u)} > ${camp.level(u) + 1}  (${camp.cost(u, game.stash)} parts)" } + "Back") { i ->
                    if (i >= ups.size) busy = null
                    else if (game.build(ups[i])) worked(ups[i].label, "Built. ${ups[i].effect}.")
                    else tell(baseLayer, ups[i].label, if (!game.canAct) "It is too late to start on that." else "That cannot be built now: it takes parts from the stash.") { busy = null }
                } }
        }
    }

    private fun show(v: View) {
        if (Tutorial.gate(this, game, v, v === baseLayer) { show(v) }) return
        // every change of screen goes down to black and comes up out of it instead of cutting
        val old = findViewById<ViewGroup>(android.R.id.content)?.getChildAt(0)
        fun place() {
            (v.parent as? ViewGroup)?.removeView(v)
            setContentView(v)
            v.animate().cancel()
            if (curtained) v.alpha = 1f else { v.alpha = 0f; v.animate().alpha(1f).setDuration(220L).start() }
        }
        if (old == null || old === v || curtained) place()
        else { old.animate().cancel(); old.animate().alpha(0f).setDuration(170L).withEndAction { old.alpha = 1f; place() }.start() }
    }

    /** True while a [Curtain] is shut: what is put up under it is put up at once. */
    private var curtained = false
    /** Closes the screen in a circle on a card reading [title], does [mid] behind it and opens again. */
    private fun curtain(title: String, sub: String = "", mid: () -> Unit) {
        val top = window.decorView as ViewGroup
        lateinit var c: Curtain
        c = Curtain(this, title, sub, { curtained = true; try { mid() } finally { curtained = false } }) { top.removeView(c) }
        top.addView(c, ViewGroup.LayoutParams(MATCH, MATCH))
    }

    @Deprecated("Deprecated in Java")
    override fun onBackPressed() {
        @Suppress("DEPRECATION")
        if (busy?.isShown == true) return
        if (Tutorial.up) return
        // nor while a curtain is shut on a change of day or place: what goes up under it has not been put up yet
        val top = window.decorView as ViewGroup
        if ((0 until top.childCount).any { top.getChildAt(it) is Curtain }) return
        if (statsSheet?.isShown == true) { show(status); return }
        if (feed.isShown || status.isShown) show(baseLayer) else super.onBackPressed()
    }

    /** Background track, looped while the app is in the foreground. */
    override fun onStart() {
        super.onStart()
        music = try {
            MediaPlayer().apply {
                setAudioAttributes(AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_GAME)
                    .setContentType(AudioAttributes.CONTENT_TYPE_MUSIC).build())
                assets.openFd("music/abandoned_streets.mp3").use { setDataSource(it.fileDescriptor, it.startOffset, it.length) }
                isLooping = true
                setVolume(0.7f, 0.7f)
                setOnPreparedListener { it.seekTo(musicPosition); it.start() }
                prepareAsync()
            }
        } catch (e: Exception) { null }
    }

    /** Leaving the app at the base writes the run; in a fight it keeps the save from before. */
    override fun onPause() { if (busy !is BattleView && busy !is RaidScene) keep(); super.onPause() }

    override fun onStop() {
        music?.let { try { musicPosition = it.currentPosition } catch (e: IllegalStateException) { }; it.release() }
        music = null
        super.onStop()
    }

    private var musicPosition = 0

    private companion object { const val MATCH = ViewGroup.LayoutParams.MATCH_PARENT }

    override fun onWindowFocusChanged(hasFocus: Boolean) {
        super.onWindowFocusChanged(hasFocus)
        if (hasFocus) {
            @Suppress("DEPRECATION")
            window.decorView.systemUiVisibility = View.SYSTEM_UI_FLAG_IMMERSIVE_STICKY or
                View.SYSTEM_UI_FLAG_FULLSCREEN or View.SYSTEM_UI_FLAG_HIDE_NAVIGATION or
                View.SYSTEM_UI_FLAG_LAYOUT_STABLE or View.SYSTEM_UI_FLAG_LAYOUT_FULLSCREEN or
                View.SYSTEM_UI_FLAG_LAYOUT_HIDE_NAVIGATION
        }
    }
}
