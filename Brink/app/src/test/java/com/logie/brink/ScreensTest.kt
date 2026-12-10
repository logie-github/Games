package com.logie.brink

import android.graphics.Bitmap
import android.graphics.Canvas
import android.view.View
import android.widget.FrameLayout
import app.cash.paparazzi.DeviceConfig
import app.cash.paparazzi.Paparazzi
import com.android.resources.ScreenOrientation
import com.logie.brink.engine.Arms
import com.logie.brink.engine.Band
import com.logie.brink.engine.Cover
import com.logie.brink.engine.Dead
import com.logie.brink.engine.Game
import com.logie.brink.engine.Growth
import com.logie.brink.engine.HouseClock
import com.logie.brink.engine.HouseVisit
import com.logie.brink.engine.ItemCatalog
import com.logie.brink.engine.Items
import com.logie.brink.engine.Limb
import com.logie.brink.engine.Marks
import com.logie.brink.engine.Meeting
import com.logie.brink.engine.Neighborhood
import com.logie.brink.engine.Outlook
import com.logie.brink.engine.Prints
import com.logie.brink.engine.Rain
import com.logie.brink.engine.RoomState
import com.logie.brink.engine.Save
import com.logie.brink.engine.Season
import com.logie.brink.engine.Snow
import com.logie.brink.engine.Spot
import com.logie.brink.engine.Stop
import com.logie.brink.engine.Survivor
import com.logie.brink.engine.Topic
import com.logie.brink.engine.Trail
import com.logie.brink.engine.Wound
import com.logie.brink.engine.Zombies
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import java.io.File
import kotlin.random.Random

/**
 * Draws the game's screens to PNG on the JVM (layoutlib through Paparazzi), at a landscape phone's 2400x1080, so they
 * can be looked at without a device. Each screen is built from a real [Game] as MainActivity builds it, drawn a few
 * frames, and written full size to `build/screens` (or the directory in the BRINK_SCREENS environment variable).
 * Nothing is compared: these are for looking at, not golden images.
 */
class ScreensTest {
    @get:Rule val paparazzi = Paparazzi(
        deviceConfig = DeviceConfig.PIXEL_5.copy(screenWidth = W, screenHeight = H, orientation = ScreenOrientation.LANDSCAPE, softButtons = false),
    )
    private val context get() = paparazzi.context
    private val out = File(System.getenv("BRINK_SCREENS") ?: "build/screens").apply { mkdirs() }

    @Before fun startClock() = clock(0L)

    private fun text(name: String) = context.assets.open(name).use { it.readBytes().toString(Charsets.UTF_8) }

    /** A new run on a fixed street, a little way in: the second day, morning. */
    private fun game(full: Boolean = false): Game = Game(full).also { g ->
        g.neighborhood = Neighborhood.parse(text("map/houses.json"), text("map/nav.json"), 42L)
        g.newDay(Random(7))
        g.outlook = Outlook(Rain.CLEAR, Dead.FEW, false)
        RainFx.season = 0; RainFx.snow = Snow.NONE
    }

    /** Lays [v] out at the screen's size, draws it [frames] times a little apart, and writes the last frame. */
    private fun shot(name: String, v: View, frames: Int = 3) {
        val root = v as? FrameLayout ?: FrameLayout(context).apply { addView(v, FrameLayout.LayoutParams(-1, -1)) }
        val bmp = Bitmap.createBitmap(W, H, Bitmap.Config.ARGB_8888)
        repeat(frames) { i ->
            clock(i * FRAME_MS)
            root.measure(View.MeasureSpec.makeMeasureSpec(W, View.MeasureSpec.EXACTLY), View.MeasureSpec.makeMeasureSpec(H, View.MeasureSpec.EXACTLY))
            root.layout(0, 0, W, H)
            bmp.eraseColor(0xFF000000.toInt())
            root.draw(Canvas(bmp))
        }
        File(out, "$name.png").outputStream().use { bmp.compress(Bitmap.CompressFormat.PNG, 100, it) }
    }

    /**
     * Layoutlib's SystemClock is a fake one that can read negative, so anything timed against 0 (the cameras' burst of
     * static) never ends. This puts the clock an hour after boot, [ms] on, the way Paparazzi steps it between frames.
     */
    private fun clock(ms: Long) {
        val d = Class.forName("com.android.internal.lang.System_Delegate")
        val nanos = d.getMethod("setNanosTime", Long::class.javaPrimitiveType)
        // layoutlib's nanoTime() is the last step given to setNanosTime() plus the Choreographer's time
        Class.forName("android.view.Choreographer_Delegate").getDeclaredField("sChoreographerTime").apply { isAccessible = true }.setLong(null, 0L)
        d.getMethod("setBootTimeNanos", Long::class.javaPrimitiveType).invoke(null, 0L)
        nanos.invoke(null, 0L); nanos.invoke(null, (3_600_000L + ms) * 1_000_000L)
    }

    private fun layered(vararg views: View) = FrameLayout(context).apply { views.forEach { addView(it, FrameLayout.LayoutParams(-1, -1)) } }

    // ---- the title screen

    @Test fun start() {
        val title = FeedView(context, background = true) { }.apply { cover = true; select("cam03"); bloodTint = true }
        shot("01_start", layered(title, StartView(context, true) {}))
    }

    @Test fun startWithSave() {
        val g = game()
        val title = FeedView(context, background = true) { }.apply { cover = true; bloodTint = true }
        shot("02_start_saved", layered(title, StartView(context, true, saved = Save.summary(Save.write(g)) ?: "A run is saved.") {}))
    }

    // ---- the base

    /** The base as MainActivity stacks it: the room's view under the menu. With [follow], the room looked at is one where
     *  somebody other than the hero happens to be (the others wander the rooms on their own). */
    private fun base(g: Game, follow: Boolean = false): FrameLayout {
        val rooms = FeedView(context, "rooms", background = true) { }.apply { hero = g.player.growth.id; household = g.party.map { it.growth.id }.toSet(); setTime(TimeOfDay.MORNING) }
        if (follow) {
            @Suppress("UNCHECKED_CAST")
            val sim = FeedView::class.java.getDeclaredField("sim").apply { isAccessible = true }.get(rooms) as com.logie.brink.engine.Simulation
            val other = sim.actors.firstOrNull { it.model.id != g.player.growth.id }
            val cam = other?.let { a -> rooms.layout.cameras.firstOrNull { it.area == a.area.id } }
            cam?.let { c -> runCatching { g.house.room(c.id) }.getOrNull() }?.let { goTo(g, it) }
        }
        val base = BaseView(context, g, {}, {}, onRoomChanged = { rooms.select(it) })
        base.clock = { "${g.camp.hour.label.uppercase()}, DAY ${g.camp.day}" }
        return layered(rooms, base)
    }

    /** Walks the base's rooms to [to] through the doorways, the shortest way. */
    private fun goTo(g: Game, to: com.logie.brink.engine.Room) {
        val from = HashMap<com.logie.brink.engine.Room, com.logie.brink.engine.Room>(); val queue = ArrayDeque(listOf(g.walk.room))
        while (queue.isNotEmpty()) { val r = queue.removeFirst(); for (d in r.doors) if (d != g.walk.room && d !in from) { from[d] = r; queue.add(d) } }
        val path = generateSequence(to) { from[it] }.takeWhile { it != g.walk.room }.toList().reversed()
        path.forEach { g.walk.enter(it) }
    }

    @Test fun baseAlone() = shot("03_base_alone", base(game()), 6)

    @Test fun baseWithTwo() {
        val g = game()
        g.join(Growth.all[1]); g.join(Growth.all[2])
        shot("04_base_two_companions", base(g, follow = true), 6)
    }

    @Test fun campMenu() {
        val g = game()
        val prompt = PromptView(context, "Camp: morning, day 2", listOf(
            "3 of the day's sections left. Building, cooking, repairs, the bench, treating wounds, a nap and a trip out each take one.",
            "Parts in the stash: 1. Things to eat in the stash: 5, for 1 mouths (one thing feeds six a day).",
            "Morale 60 (steady). Reputation 0. Season: mild."),
            listOf("Build", "Work", "Sleep until morning", "Jobs", "Journal", "People", "Help", "Cameras", "Close")) { }
        shot("05_camp_menu", layered(base(g), prompt), 4)
    }

    // ---- the cameras

    private fun monitor(g: Game, tod: TimeOfDay): FeedView = FeedView(context) { }.apply {
        outlook = g.outlook; hero = g.player.growth.id; tracks = g.tracks(); trails = g.trails.toList(); setTime(tod)
    }

    @Test fun camerasRain() {
        val g = game(); g.outlook = Outlook(Rain.STORM, Dead.MANY, false)
        shot("06_cameras_rain", monitor(g, TimeOfDay.DAY), 6)
    }

    @Test fun camerasSnow() {
        val g = game(); g.outlook = Outlook(Rain.CLEAR, Dead.FEW, false, snow = Snow.LIGHT, cover = Cover.COVERED, season = Season.SNOW)
        RainFx.season = Season.SNOW.wash(g.camp.hour); RainFx.snow = Snow.LIGHT
        g.trails.add(Trail(Marks.OWN, Spot.DOOR)); g.trails.add(Trail(Marks.STRANGER, Spot.STREET)); g.trails.add(Trail(Marks.DEAD, Spot.STREET))
        shot("07_cameras_snow_trails", monitor(g, TimeOfDay.MORNING), 6)
    }

    @Test fun camerasFogNight() {
        val g = game(); g.outlook = Outlook(Rain.DRIZZLE, Dead.MANY, false, fog = true)
        shot("08_cameras_fog_night", monitor(g, TimeOfDay.NIGHT), 6)
    }

    private fun placed(g: Game, tod: TimeOfDay, facts: StreetFacts): FeedView {
        val h = g.neighborhood.houses.first { !it.base }
        return monitor(g, tod).apply {
            placed = listOf(PlacedCam("Cam A", h.number, 0.8f, RoomState.TIDY, listOf("Nothing moves at the door."), facts)); showPlaced(0)
        }
    }

    @Test fun placedSnow() {
        val g = game(); g.outlook = Outlook(Rain.CLEAR, Dead.FEW, false, snow = Snow.LIGHT, cover = Cover.COVERED, season = Season.SNOW)
        RainFx.season = Season.SNOW.wash(g.camp.hour); RainFx.snow = Snow.LIGHT
        shot("09_placed_snow_prints", placed(g, TimeOfDay.DAY, StreetFacts(prints = Prints.BOTH, sidewalk = com.logie.brink.engine.Age.FRESH, open = true)), 4)
    }

    @Test fun placedMidnight() {
        val g = game()
        shot("10_placed_midnight_lit", placed(g, TimeOfDay.NIGHT, StreetFacts(lit = listOf(true) + List(7) { false }, lived = true)), 4)
    }

    // ---- out on the road

    @Test fun road() {
        val g = game(); g.join(Growth.all[1])
        val house = g.neighborhood.houses.filter { !it.base }[3]
        g.planTrip(house); g.lead(g.player, g.party[1])
        val scene = RoadScene(context, g, house)
        scene.show(Stop(1, Meeting.CAR))
        shot("11a_road_scene", scene, 3)
        (scene.parent as? android.view.ViewGroup)?.removeView(scene)
        val ask = PromptView(context, Meeting.CAR.title, listOf("A car sits across the road with its doors open. Nothing moves near it."), listOf("Search it", "Go round", "Back")) { }
        shot("11b_road_meeting", layered(scene, ask), 3)
    }

    // ---- inside a house

    @Test fun house() {
        val g = game()
        // at night the house is dark: the light bar shows under the clock while the flashlight's battery lasts
        while (g.camp.hour != com.logie.brink.engine.Hour.NIGHT) g.spend()
        g.inventory.add(Items.flashlight)
        val zombies = ZombieSprites(context.assets).models.map { it.id }
        val npcs = ZombieSprites(context.assets, "npcs", "npcs.json").models.map { it.id }
        val dots = HouseVisit.parseDots(text("house_rooms/dots.json"))
        val visit = g.neighborhood.houses.filter { !it.base }.firstNotNullOf { HouseVisit.of(g.neighborhood, it, dots, zombies, npcs) }
        val rooms = FeedView(context, "house_rooms", background = true) { }.apply { hero = g.player.growth.id }
        val menu = HouseView(context, visit, g, onRoomChanged = { rooms.select(it); rooms.setBodies(visit.bodies); rooms.setZombies(visit.zombies) },
            walkTo = { _, done -> done() }, pick = { _, _ -> }, onNoise = {}) { }
        menu.clock = HouseClock(g, visit, npcs).also { it.fought() }
        rooms.setTime(TimeOfDay.EVENING)
        shot("12_house_room", layered(rooms, menu), 5)
    }

    // ---- sheets

    @Test fun stash() {
        val g = game()
        listOf("browning_hp", "remington_m1100", "green_herb", "first_aid_spray").forEach { id -> ItemCatalog.get(id)?.let { g.stash.add(it) } }
        ItemCatalog.all.take(12).forEach { g.stash.add(it) }
        g.inventory.add(Items.pistol); g.inventory.add(Items.herb)
        shot("13_stash", StashView(context, g) { })
    }

    @Test fun people() {
        val g = game(true)
        g.party[0].wound(Wound.SPRAIN); g.party[0].wound(Wound.CRACKED_RIB)
        g.party[1].bitten = Limb.HAND to 2
        g.party[2].lost.add(Limb.FOOT); g.party[2].health = 30
        shot("14_people", PeopleView(context, g) { })
    }

    @Test fun trade() {
        val g = game()
        val band = Band(500, listOf(Survivor(npcIds().first(), true, Arms.KNIFE, 3), Survivor(npcIds()[1], false, Arms.FISTS, 4)),
            arrayListOf(Items.herb, Items.painkillers, Items.firstAid, Items.flashlight))
        g.inventory.add(Items.knife); g.inventory.add(Items.antiseptic)
        shot("15_trade", TradeView(context, g, band, "${band.speaker.name} ${band.surname}") { })
    }

    private fun npcIds() = ZombieSprites(context.assets, "npcs", "npcs.json").models.map { it.id }

    @Test fun loadout() {
        val g = game(); g.join(Growth.all[1])
        g.inventory.add(Items.pistol); g.inventory.add(Items.herb)
        shot("16_loadout", LoadoutView(context, g, { _, _ -> }) { })
    }

    @Test fun tutorialCard() {
        val g = game()
        val t = Topic.CAMERAS
        shot("17_tutorial_card", layered(base(g), TutorialCard(context, t.title, t.body, "3 / 5", "Next", {}) { }), 4)
    }

    @Test fun battle() {
        val g = game()
        val models = ZombieSprites(context.assets).models
        val enemies = models.take(3).map { Zombies.enemy(Zombies.kindOf(it), it.id) }
        g.inventory.add(Items.knife)
        shot("18a_battle_opening", BattleView(context, g, g.fight(enemies)) { }, 2)
        clock(0L)
        shot("18b_battle", BattleView(context, g, g.fight(enemies)) { }, 12)
    }

    private companion object { const val W = 2400; const val H = 1080; const val FRAME_MS = 100L }
}
