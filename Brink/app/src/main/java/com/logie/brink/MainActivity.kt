package com.logie.brink

import android.app.Activity
import android.media.AudioAttributes
import android.media.MediaPlayer
import android.os.Bundle
import android.view.View
import android.view.ViewGroup
import com.logie.brink.engine.Game
import android.view.WindowManager

class MainActivity : Activity() {
    private lateinit var feed: FeedView
    private lateinit var rooms: FeedView
    private lateinit var base: BaseView
    private lateinit var status: StatusView
    private val game = Game()
    private var music: MediaPlayer? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        feed = FeedView(this) { show(base) }
        rooms = FeedView(this, "rooms") { show(base) }
        status = StatusView(this, game) { show(base) }
        base = BaseView(this, game, onOpenCameras = { show(feed) }, onOpenMenu = { status.reset(); show(status) },
            onLookAround = { rooms.select(it); show(rooms) })
        show(base)
    }

    private fun show(v: View) {
        (v.parent as? ViewGroup)?.removeView(v)
        setContentView(v)
    }

    @Deprecated("Deprecated in Java")
    override fun onBackPressed() {
        @Suppress("DEPRECATION")
        if (feed.isShown || rooms.isShown || status.isShown) show(base) else super.onBackPressed()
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
