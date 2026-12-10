package app.olauncher.ui

import android.app.ActivityOptions
import android.app.PendingIntent
import android.content.Context
import android.media.MediaMetadata
import android.media.session.MediaController
import android.media.session.MediaSessionManager
import android.media.session.PlaybackState
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import androidx.core.view.isVisible
import app.olauncher.R
import app.olauncher.databinding.FragmentHomeBinding
import app.olauncher.listener.MediaNotificationListener
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch

/**
 * The home music player. It follows the active media sessions, which Android only
 * shares with apps that have notification access ([MediaNotificationListener]).
 * Call [start] and [stop] with the screen; [onVisibilityChanged] fires when the bar
 * appears or goes, so the grid can resize its rows.
 */
class HomePlayer(
    private val context: Context,
    private val binding: FragmentHomeBinding,
    private val scope: CoroutineScope,
    private val onVisibilityChanged: () -> Unit,
) {
    private val sessionManager = context.getSystemService(MediaSessionManager::class.java)
    private val mainHandler = Handler(Looper.getMainLooper())

    private var controllers: List<MediaController> = emptyList()
    private var controller: MediaController? = null
    private var started = false
    private var tickJob: Job? = null

    /** Off while editing the home screen, or when the setting is off. */
    var enabled = true
        set(value) {
            field = value
            render()
        }

    /** The track the user closed with ×. It stays hidden until another track plays or it plays again. */
    private var dismissedKey: String? = null

    // Set once the closed track has stopped or paused, so playing it again brings the bar back
    private var dismissedStopped = false

    private val sessionsListener = MediaSessionManager.OnActiveSessionsChangedListener { list ->
        setControllers(list.orEmpty())
    }

    private val callback = object : MediaController.Callback() {
        override fun onPlaybackStateChanged(state: PlaybackState?) = refresh()
        override fun onMetadataChanged(metadata: MediaMetadata?) = refresh()
        override fun onSessionDestroyed() = refresh()
    }

    init {
        binding.playerPrev.setOnClickListener { controller?.transportControls?.skipToPrevious() }
        binding.playerNext.setOnClickListener { controller?.transportControls?.skipToNext() }
        binding.playerPlay.setOnClickListener {
            val c = controller ?: return@setOnClickListener
            if (isPlaying(c.playbackState)) c.transportControls.pause() else c.transportControls.play()
        }
        binding.playerClose.setOnClickListener {
            val c = controller ?: return@setOnClickListener
            dismissedKey = trackKey(c)
            dismissedStopped = false
            c.transportControls.stop()
            render()
        }
        binding.playerBar.setOnClickListener { openPlayerApp() }
    }

    fun start() {
        if (started) return
        started = true
        val list = try {
            sessionManager.addOnActiveSessionsChangedListener(
                sessionsListener, MediaNotificationListener.component(context), mainHandler
            )
            sessionManager.getActiveSessions(MediaNotificationListener.component(context))
        } catch (_: SecurityException) {
            // No notification access: the player stays hidden and edit mode offers to turn it on
            emptyList()
        }
        setControllers(list)
        tickJob = scope.launch {
            while (isActive) {
                updateProgress()
                delay(1000)
            }
        }
    }

    fun stop() {
        if (!started) return
        started = false
        tickJob?.cancel()
        tickJob = null
        try {
            sessionManager.removeOnActiveSessionsChangedListener(sessionsListener)
        } catch (_: Exception) {
        }
        setControllers(emptyList())
    }

    private fun setControllers(list: List<MediaController>) {
        controllers.forEach { it.unregisterCallback(callback) }
        controllers = if (started) list else emptyList()
        controllers.forEach { it.registerCallback(callback, mainHandler) }
        refresh()
    }

    /** Follows the session that is playing; otherwise the first paused one with a track. */
    private fun refresh() {
        controller = controllers.firstOrNull { isPlaying(it.playbackState) }
            ?: controllers.firstOrNull { it.metadata != null && isShowable(it.playbackState) }
        render()
    }

    private fun render() {
        val c = controller
        val wasVisible = binding.playerBar.isVisible
        val state = c?.playbackState
        val playing = isPlaying(state)
        if (dismissedKey != null) {
            if (!playing) dismissedStopped = true
            if (c != null && (trackKey(c) != dismissedKey || (playing && dismissedStopped))) dismissedKey = null
        }
        val show = enabled && started && c != null && isShowable(state) &&
                (dismissedKey == null || trackKey(c) != dismissedKey)
        binding.playerBar.isVisible = show
        if (show && c != null) {
            val metadata = c.metadata
            binding.playerTitle.text = metadata?.getString(MediaMetadata.METADATA_KEY_TITLE)
                ?.takeIf { it.isNotBlank() }
                ?: metadata?.getString(MediaMetadata.METADATA_KEY_DISPLAY_TITLE)?.takeIf { it.isNotBlank() }
                ?: context.getString(R.string.player_unknown_title)
            val artist = listOf(
                MediaMetadata.METADATA_KEY_ARTIST,
                MediaMetadata.METADATA_KEY_ALBUM_ARTIST,
                MediaMetadata.METADATA_KEY_DISPLAY_SUBTITLE,
            ).firstNotNullOfOrNull { key -> metadata?.getString(key)?.takeIf { it.isNotBlank() } }
            val stateText = context.getString(if (playing) R.string.player_playing else R.string.player_paused)
            binding.playerSubtitle.text =
                if (artist == null) stateText else context.getString(R.string.player_subtitle, artist, stateText)
            binding.playerPlay.setImageResource(if (playing) R.drawable.ic_pixel_pause else R.drawable.ic_pixel_play)
            updateProgress()
        }
        if (show != wasVisible) onVisibilityChanged()
    }

    private fun updateProgress() {
        val c = controller ?: return
        if (!binding.playerBar.isVisible) return
        val duration = c.metadata?.getLong(MediaMetadata.METADATA_KEY_DURATION) ?: 0L
        val state = c.playbackState
        if (duration <= 0L || state == null) {
            binding.playerProgress.fraction = 0f
            return
        }
        var position = state.position
        if (state.state == PlaybackState.STATE_PLAYING && state.lastPositionUpdateTime > 0) {
            val elapsed = SystemClock.elapsedRealtime() - state.lastPositionUpdateTime
            position += (elapsed * state.playbackSpeed).toLong()
        }
        binding.playerProgress.fraction = position.toFloat() / duration
    }

    /** Opens the app that is playing, at its player screen when it offers one. */
    private fun openPlayerApp() {
        val c = controller ?: return
        val session = c.sessionActivity
        if (session != null) {
            try {
                val options = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
                    ActivityOptions.makeBasic().apply {
                        @Suppress("DEPRECATION")
                        setPendingIntentBackgroundActivityStartMode(ActivityOptions.MODE_BACKGROUND_ACTIVITY_START_ALLOWED)
                    }.toBundle()
                } else null
                session.send(context, 0, null, null, null, null, options)
                return
            } catch (_: PendingIntent.CanceledException) {
            }
        }
        context.packageManager.getLaunchIntentForPackage(c.packageName)?.let { context.startActivity(it) }
    }

    private fun trackKey(c: MediaController): String =
        c.packageName + "|" + c.metadata?.getString(MediaMetadata.METADATA_KEY_TITLE).orEmpty()

    private fun isPlaying(state: PlaybackState?): Boolean = when (state?.state) {
        PlaybackState.STATE_PLAYING,
        PlaybackState.STATE_BUFFERING,
        PlaybackState.STATE_CONNECTING,
        PlaybackState.STATE_FAST_FORWARDING,
        PlaybackState.STATE_REWINDING,
        PlaybackState.STATE_SKIPPING_TO_NEXT,
        PlaybackState.STATE_SKIPPING_TO_PREVIOUS,
        PlaybackState.STATE_SKIPPING_TO_QUEUE_ITEM -> true
        else -> false
    }

    /** Playing or paused: a stopped, failed or empty session has nothing to show. */
    private fun isShowable(state: PlaybackState?): Boolean =
        isPlaying(state) || state?.state == PlaybackState.STATE_PAUSED
}
