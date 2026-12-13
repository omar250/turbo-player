package com.turboplayer

import android.app.PictureInPictureParams
import android.content.pm.ActivityInfo
import android.content.res.ColorStateList
import android.content.res.Configuration
import android.media.AudioManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.provider.Settings
import android.view.View
import android.view.WindowManager
import android.widget.Toast
import androidx.annotation.OptIn
import androidx.appcompat.app.AppCompatActivity
import androidx.core.view.ViewCompat
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import androidx.media3.common.AudioAttributes
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.common.VideoSize
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.ui.AspectRatioFrameLayout
import androidx.media3.ui.PlayerView
import com.turboplayer.databinding.ActivityPlayerBinding
import kotlin.math.abs
import kotlin.math.roundToInt

@OptIn(UnstableApi::class)
class PlayerActivity : AppCompatActivity(), PlayerGestures.Host {

    private lateinit var binding: ActivityPlayerBinding
    private lateinit var audioManager: AudioManager
    private lateinit var positions: PositionStore
    private lateinit var videoUri: Uri

    private val turbo = TurboAudio()
    private val hudHandler = Handler(Looper.getMainLooper())
    private val hideHud = Runnable { binding.hud.visibility = View.GONE }

    private var player: ExoPlayer? = null
    private var resumeWhenReady = true
    private var orientationApplied = false

    private var turboEnabled = true
    private var locked = false
    private var volumeLevel = 1f
    private var volumeGestureActive = false
    private var brightness = -1f
    private var resizeIndex = 0
    private var zoom = 1f
    private var panX = 0f
    private var panY = 0f
    private var seekStartMs = 0L
    private var seekTargetMs = 0L
    private var speedBeforeLongPress = 1f

    private val resizeModes = intArrayOf(
        AspectRatioFrameLayout.RESIZE_MODE_FIT,
        AspectRatioFrameLayout.RESIZE_MODE_ZOOM,
        AspectRatioFrameLayout.RESIZE_MODE_FILL,
    )
    private val resizeLabels = intArrayOf(
        R.string.aspect_fit,
        R.string.aspect_crop,
        R.string.aspect_stretch,
    )

    private val playerListener = object : Player.Listener {
        override fun onAudioSessionIdChanged(audioSessionId: Int) {
            turbo.attach(audioSessionId)
            turbo.setGain(gainMillibels())
        }

        override fun onVideoSizeChanged(videoSize: VideoSize) {
            if (orientationApplied || videoSize.width <= 0 || videoSize.height <= 0) return
            orientationApplied = true
            requestedOrientation = if (videoSize.width >= videoSize.height) {
                ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE
            } else {
                ActivityInfo.SCREEN_ORIENTATION_SENSOR_PORTRAIT
            }
        }

        override fun onPlaybackStateChanged(playbackState: Int) {
            if (playbackState == Player.STATE_ENDED) positions.put(mediaKey, 0L)
        }

        override fun onPlayerError(error: PlaybackException) {
            Toast.makeText(this@PlayerActivity, R.string.playback_error, Toast.LENGTH_LONG).show()
        }
    }

    private val mediaKey: String
        get() = videoUri.toString()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val uri = intent.data
        if (uri == null) {
            finish()
            return
        }
        videoUri = uri
        binding = ActivityPlayerBinding.inflate(layoutInflater)
        setContentView(binding.root)

        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        audioManager = getSystemService(AudioManager::class.java)
        positions = PositionStore(this)
        binding.title.text = intent.getStringExtra(EXTRA_TITLE) ?: uri.lastPathSegment.orEmpty()

        setupWindow()
        setupControls()
        syncVolumeLevel()
    }

    override fun onStart() {
        super.onStart()
        startPlayer()
    }

    override fun onStop() {
        super.onStop()
        releasePlayer()
    }

    override fun onDestroy() {
        hudHandler.removeCallbacksAndMessages(null)
        super.onDestroy()
    }

    override fun onWindowFocusChanged(hasFocus: Boolean) {
        super.onWindowFocusChanged(hasFocus)
        if (hasFocus) hideSystemBars()
    }

    override fun onUserLeaveHint() {
        super.onUserLeaveHint()
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O && player?.isPlaying == true) {
            enterPictureInPictureMode(PictureInPictureParams.Builder().build())
        }
    }

    override fun onPictureInPictureModeChanged(
        isInPictureInPictureMode: Boolean,
        newConfig: Configuration,
    ) {
        super.onPictureInPictureModeChanged(isInPictureInPictureMode, newConfig)
        binding.playerView.useController = !isInPictureInPictureMode && !locked
        binding.topBar.visibility = if (isInPictureInPictureMode || locked) View.GONE else View.VISIBLE
    }

    private fun setupWindow() {
        WindowCompat.setDecorFitsSystemWindows(window, false)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            window.attributes.layoutInDisplayCutoutMode =
                WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES
        }
        val basePadding = (8 * resources.displayMetrics.density).roundToInt()
        ViewCompat.setOnApplyWindowInsetsListener(binding.root) { _, insets ->
            val safe = insets.getInsets(
                WindowInsetsCompat.Type.systemBars() or WindowInsetsCompat.Type.displayCutout(),
            )
            binding.topBar.setPadding(
                safe.left + basePadding,
                safe.top + basePadding,
                safe.right + basePadding,
                basePadding,
            )
            insets
        }
    }

    private fun hideSystemBars() {
        WindowInsetsControllerCompat(window, binding.root).apply {
            hide(WindowInsetsCompat.Type.systemBars())
            systemBarsBehavior = WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
        }
    }

    private fun setupControls() {
        val gestures = PlayerGestures(this, this)
        binding.playerView.setOnTouchListener { view, event ->
            if (locked) true else gestures.onTouch(view, event)
        }
        binding.playerView.setControllerVisibilityListener(
            PlayerView.ControllerVisibilityListener { visibility ->
                binding.topBar.visibility = if (locked) View.GONE else visibility
            },
        )
        binding.btnBack.setOnClickListener { finish() }
        binding.btnTurbo.setOnClickListener { toggleTurbo() }
        binding.btnAspect.setOnClickListener { cycleAspect() }
        binding.btnRotate.setOnClickListener { toggleOrientation() }
        binding.btnLock.setOnClickListener { setLocked(true) }
        binding.btnUnlock.setOnClickListener { setLocked(false) }
        updateTurboIcon()
    }

    private fun startPlayer() {
        val exo = ExoPlayer.Builder(this)
            .setAudioAttributes(
                AudioAttributes.Builder()
                    .setUsage(C.USAGE_MEDIA)
                    .setContentType(C.AUDIO_CONTENT_TYPE_MOVIE)
                    .build(),
                true,
            )
            .setHandleAudioBecomingNoisy(true)
            .build()
        exo.addListener(playerListener)
        exo.setMediaItem(MediaItem.fromUri(videoUri), positions.get(mediaKey))
        exo.playWhenReady = resumeWhenReady
        exo.prepare()
        binding.playerView.player = exo
        player = exo

        syncVolumeLevel()
        turbo.attach(exo.audioSessionId)
        turbo.setGain(gainMillibels())
    }

    private fun releasePlayer() {
        val exo = player ?: return
        resumeWhenReady = exo.playWhenReady
        if (exo.playbackState != Player.STATE_ENDED) positions.put(mediaKey, exo.currentPosition)
        turbo.release()
        binding.playerView.player = null
        exo.release()
        player = null
    }

    // region Volume and turbo

    private fun systemVolumeFraction(): Float {
        val max = audioManager.getStreamMaxVolume(AudioManager.STREAM_MUSIC).coerceAtLeast(1)
        return audioManager.getStreamVolume(AudioManager.STREAM_MUSIC).toFloat() / max
    }

    private fun syncVolumeLevel() {
        val fraction = systemVolumeFraction()
        if (fraction < 1f || volumeLevel < 1f) volumeLevel = fraction
    }

    private fun gainMillibels(): Int {
        if (!turboEnabled) return 0
        return ((volumeLevel - 1f).coerceAtLeast(0f) * MAX_GAIN_MB).roundToInt()
    }

    private fun applyVolume() {
        val max = audioManager.getStreamMaxVolume(AudioManager.STREAM_MUSIC)
        val base = volumeLevel.coerceAtMost(1f)
        audioManager.setStreamVolume(AudioManager.STREAM_MUSIC, (base * max).roundToInt(), 0)
        turbo.setGain(gainMillibels())
    }

    private fun toggleTurbo() {
        turboEnabled = !turboEnabled
        if (!turboEnabled) volumeLevel = volumeLevel.coerceAtMost(1f)
        applyVolume()
        updateTurboIcon()
        showHud(getString(if (turboEnabled) R.string.turbo_on else R.string.turbo_off))
    }

    private fun updateTurboIcon() {
        binding.btnTurbo.imageTintList =
            if (turboEnabled) ColorStateList.valueOf(getColor(R.color.turbo_orange)) else null
    }

    // endregion

    // region Layout controls

    private fun cycleAspect() {
        resizeIndex = (resizeIndex + 1) % resizeModes.size
        binding.playerView.resizeMode = resizeModes[resizeIndex]
        resetZoom()
        showHud(getString(resizeLabels[resizeIndex]))
    }

    private fun toggleOrientation() {
        val isLandscape = resources.configuration.orientation == Configuration.ORIENTATION_LANDSCAPE
        requestedOrientation = if (isLandscape) {
            ActivityInfo.SCREEN_ORIENTATION_SENSOR_PORTRAIT
        } else {
            ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE
        }
    }

    private fun setLocked(value: Boolean) {
        locked = value
        binding.playerView.useController = !value
        binding.topBar.visibility = if (value) View.GONE else View.VISIBLE
        binding.btnUnlock.visibility = if (value) View.VISIBLE else View.GONE
        if (!value) binding.playerView.showController()
        showHud(getString(if (value) R.string.locked else R.string.unlocked))
    }

    private fun resetZoom() {
        zoom = 1f
        panX = 0f
        panY = 0f
        applyTransform()
    }

    private fun applyTransform() {
        val surface = binding.playerView.videoSurfaceView ?: return
        val maxPanX = surface.width * (zoom - 1f) / 2f
        val maxPanY = surface.height * (zoom - 1f) / 2f
        panX = panX.coerceIn(-maxPanX, maxPanX)
        panY = panY.coerceIn(-maxPanY, maxPanY)
        surface.scaleX = zoom
        surface.scaleY = zoom
        surface.translationX = panX
        surface.translationY = panY
    }

    private fun currentBrightness(): Float {
        val windowValue = window.attributes.screenBrightness
        if (windowValue >= 0f) return windowValue
        return Settings.System.getInt(contentResolver, Settings.System.SCREEN_BRIGHTNESS, 128) / 255f
    }

    // endregion

    // region Playback helpers

    private fun seekTo(positionMs: Long) {
        val exo = player ?: return
        val duration = exo.duration
        val upper = if (duration == C.TIME_UNSET) Long.MAX_VALUE else duration
        exo.seekTo(positionMs.coerceIn(0L, upper))
    }

    private fun togglePlayback() {
        val exo = player ?: return
        if (exo.isPlaying) {
            exo.pause()
            showHud("⏸")
        } else {
            exo.play()
            showHud("▶")
        }
    }

    private fun showHud(text: String, keep: Boolean = false) {
        binding.hud.text = text
        binding.hud.visibility = View.VISIBLE
        hudHandler.removeCallbacks(hideHud)
        if (!keep) hudHandler.postDelayed(hideHud, HUD_DURATION_MS)
    }

    // endregion

    // region PlayerGestures.Host

    override fun isZoomed(): Boolean = zoom > 1.01f

    override fun onSingleTap() {
        if (binding.playerView.isControllerFullyVisible) {
            binding.playerView.hideController()
        } else {
            binding.playerView.showController()
        }
    }

    override fun onDoubleTap(zone: PlayerGestures.Zone) {
        val exo = player ?: return
        when (zone) {
            PlayerGestures.Zone.START -> {
                seekTo(exo.currentPosition - SEEK_STEP_MS)
                showHud(getString(R.string.hud_rewind, (SEEK_STEP_MS / 1000).toInt()))
            }
            PlayerGestures.Zone.END -> {
                seekTo(exo.currentPosition + SEEK_STEP_MS)
                showHud(getString(R.string.hud_forward, (SEEK_STEP_MS / 1000).toInt()))
            }
            PlayerGestures.Zone.CENTER -> if (isZoomed()) resetZoom() else togglePlayback()
        }
    }

    override fun onSeekStart() {
        seekStartMs = player?.currentPosition ?: 0L
        seekTargetMs = seekStartMs
    }

    override fun onSeekDrag(fraction: Float) {
        val exo = player ?: return
        val duration = exo.duration
        val upper = if (duration == C.TIME_UNSET) Long.MAX_VALUE else duration
        seekTargetMs = (seekStartMs + fraction * SEEK_FULL_WIDTH_MS).toLong().coerceIn(0L, upper)
        val diff = seekTargetMs - seekStartMs
        val sign = if (diff < 0) "-" else "+"
        showHud("${formatDuration(seekTargetMs)}  ($sign${formatDuration(abs(diff))})", keep = true)
    }

    override fun onSeekEnd() {
        seekTo(seekTargetMs)
    }

    override fun onVolumeDrag(delta: Float) {
        if (!volumeGestureActive) {
            volumeGestureActive = true
            syncVolumeLevel()
        }
        val maxLevel = if (turboEnabled) TURBO_MAX_LEVEL else 1f
        volumeLevel = (volumeLevel + delta * VOLUME_SENSITIVITY).coerceIn(0f, maxLevel)
        applyVolume()
        if (volumeLevel > 1f && !turbo.isAvailable) {
            showHud(getString(R.string.turbo_unavailable), keep = true)
            return
        }
        val percent = (volumeLevel * 100).roundToInt()
        val label = if (volumeLevel > 1f) R.string.hud_turbo else R.string.hud_volume
        showHud(getString(label, percent), keep = true)
    }

    override fun onBrightnessDrag(delta: Float) {
        if (brightness < 0f) brightness = currentBrightness()
        brightness = (brightness + delta * BRIGHTNESS_SENSITIVITY).coerceIn(MIN_BRIGHTNESS, 1f)
        window.attributes = window.attributes.apply { screenBrightness = brightness }
        showHud(getString(R.string.hud_brightness, (brightness * 100).roundToInt()), keep = true)
    }

    override fun onLongPressStart() {
        val exo = player ?: return
        speedBeforeLongPress = exo.playbackParameters.speed
        exo.setPlaybackSpeed(LONG_PRESS_SPEED)
        showHud(getString(R.string.hud_fast), keep = true)
    }

    override fun onLongPressEnd() {
        player?.setPlaybackSpeed(speedBeforeLongPress)
    }

    override fun onZoom(factor: Float) {
        zoom = (zoom * factor).coerceIn(1f, MAX_ZOOM)
        applyTransform()
        showHud(getString(R.string.hud_zoom, (zoom * 100).roundToInt()), keep = true)
    }

    override fun onPan(dx: Float, dy: Float) {
        panX += dx
        panY += dy
        applyTransform()
    }

    override fun onGestureEnd() {
        volumeGestureActive = false
        hudHandler.removeCallbacks(hideHud)
        hudHandler.postDelayed(hideHud, HUD_DURATION_MS / 2)
    }

    // endregion

    companion object {
        const val EXTRA_TITLE = "title"

        private const val SEEK_STEP_MS = 10_000L
        private const val SEEK_FULL_WIDTH_MS = 120_000L
        private const val HUD_DURATION_MS = 800L
        private const val MAX_GAIN_MB = 1800
        private const val TURBO_MAX_LEVEL = 2f
        private const val VOLUME_SENSITIVITY = 1.5f
        private const val BRIGHTNESS_SENSITIVITY = 1.2f
        private const val MIN_BRIGHTNESS = 0.02f
        private const val LONG_PRESS_SPEED = 2f
        private const val MAX_ZOOM = 5f
    }
}
