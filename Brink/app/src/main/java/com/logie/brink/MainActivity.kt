package com.logie.brink

import android.app.Activity
import android.media.AudioAttributes
import android.media.MediaPlayer
import android.os.Bundle
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import com.logie.brink.engine.Battle
import com.logie.brink.engine.Game
import com.logie.brink.engine.HouseVisit
import com.logie.brink.engine.Journey
import com.logie.brink.engine.MapHouse
import com.logie.brink.engine.ZombieRoster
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
        rooms = FeedView(this, "rooms", background = true) { }
        status = StatusView(this, game, onGo = { startExpedition(it) }) { show(baseLayer) }
        base = BaseView(this, game, onOpenCameras = { show(feed) }, onOpenMenu = { status.reset(); show(status) },
            onRoomChanged = { rooms.select(it) })
        baseLayer = FrameLayout(this).apply {
            addView(rooms, FrameLayout.LayoutParams(MATCH, MATCH))
            addView(base, FrameLayout.LayoutParams(MATCH, MATCH))
        }
        show(baseLayer)
        Updater.check(this)
    }

    /** Set while a walk or a fight is on, so Back does not drop out of it. */
    private var busy: View? = null

    /** Walks the planned trip to [house]: the journey is rolled from the zombies about right now, and every meeting is a battle. */
    private fun startExpedition(house: MapHouse) {
        val trip = game.trip?.takeIf { it.house === house } ?: return
        val models = ZombieSprites(assets).models
        val roster = ZombieRoster(models.map { it.id })
        val epoch = roster.epochAt(System.currentTimeMillis())
        val now = Calendar.getInstance()
        val journey = Journey.plan(trip, kotlin.random.Random.Default, models.filter { it.id in roster.active(epoch) },
            now.get(Calendar.HOUR_OF_DAY) + now.get(Calendar.MINUTE) / 60f, game.neighborhood.zombiesIn(house, epoch))
        lateinit var walk: ExpeditionView
        walk = ExpeditionView(this, game, journey,
            onFight = { enemies, done ->
                val fight = BattleView(this, game, Battle(game.player, game.inventory, enemies)) { result -> busy = walk; show(walk); done(result) }
                busy = fight; show(fight)
            },
            onArrive = { enter(house) },
            onFinish = { busy = null; show(baseLayer) })
        busy = walk; show(walk)
    }

    /** The rooms of other houses, loaded the first time one is entered. */
    private val houseRooms by lazy { FeedView(this, "house_rooms", background = true) { } }
    private val houseDots by lazy { HouseVisit.parseDots(assets.open("house_rooms/dots.json").use { it.readBytes().toString(Charsets.UTF_8) }) }

    /** Inside [house]: its rooms that have a view, one at a time, until the player leaves for the base. */
    private fun enter(house: MapHouse) {
        val visit = HouseVisit.of(game.neighborhood, house, houseDots)
        if (visit == null) { busy = null; show(baseLayer); return }
        val layer = FrameLayout(this)
        (houseRooms.parent as? ViewGroup)?.removeView(houseRooms)
        layer.addView(houseRooms, FrameLayout.LayoutParams(MATCH, MATCH))
        layer.addView(HouseView(this, visit, game.inventory, onRoomChanged = { houseRooms.select(it) },
            walkTo = { f, done -> f.stand?.let { houseRooms.walkTo(it, done) } ?: done() }) { busy = null; show(baseLayer) }, FrameLayout.LayoutParams(MATCH, MATCH))
        busy = layer; show(layer)
    }

    private fun show(v: View) {
        (v.parent as? ViewGroup)?.removeView(v)
        setContentView(v)
    }

    @Deprecated("Deprecated in Java")
    override fun onBackPressed() {
        @Suppress("DEPRECATION")
        if (busy?.isShown == true) return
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
