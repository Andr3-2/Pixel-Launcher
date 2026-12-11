package app.olauncher.helper

import android.app.KeyguardManager
import android.app.WallpaperManager
import android.content.BroadcastReceiver
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.SharedPreferences
import android.graphics.Canvas
import android.graphics.Color
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.os.PowerManager
import android.provider.Settings
import android.service.wallpaper.WallpaperService
import android.view.SurfaceHolder
import androidx.core.content.ContextCompat
import app.olauncher.data.PixelTheme
import app.olauncher.data.Prefs

/**
 * Live wallpaper that animates the lock art while the phone is locked.
 *
 * Android lets the user, not the app, choose a live wallpaper, so Theme opens the system picker
 * for it. Depending on the phone the picker sets it on the lock screen only or on both screens.
 * When it is on both, it draws the art only while the keyguard shows and the plain tint ground
 * once unlocked, so Home looks the same as with the still wallpapers.
 *
 * It reads the tint and art from the launcher's prefs (same process) and redraws when they change.
 * Frames are drawn only while it is visible, the screen is on and the phone is locked.
 */
class LockArtWallpaper : WallpaperService() {

    override fun onCreateEngine(): Engine = ArtEngine()

    private inner class ArtEngine : Engine(), SharedPreferences.OnSharedPreferenceChangeListener {
        private val handler = Handler(Looper.getMainLooper())
        private val prefs = Prefs(this@LockArtWallpaper)
        private val sharedPrefs = getSharedPreferences(Prefs.FILE_NAME, MODE_PRIVATE)
        private val keyguard = getSystemService(KEYGUARD_SERVICE) as KeyguardManager
        private val power = getSystemService(POWER_SERVICE) as PowerManager
        private var visible = false
        private var frame = 0
        private var width = 0
        private var height = 0

        private val tick = object : Runnable {
            override fun run() {
                frame++
                draw()
                if (shouldAnimate()) handler.postDelayed(this, FRAME_MS)
            }
        }

        private val screenReceiver = object : BroadcastReceiver() {
            override fun onReceive(context: Context, intent: Intent) = restart()
        }

        override fun onCreate(surfaceHolder: SurfaceHolder) {
            super.onCreate(surfaceHolder)
            sharedPrefs.registerOnSharedPreferenceChangeListener(this)
            val filter = IntentFilter().apply {
                addAction(Intent.ACTION_USER_PRESENT)
                addAction(Intent.ACTION_SCREEN_ON)
                addAction(Intent.ACTION_SCREEN_OFF)
            }
            ContextCompat.registerReceiver(this@LockArtWallpaper, screenReceiver, filter, ContextCompat.RECEIVER_NOT_EXPORTED)
        }

        override fun onDestroy() {
            handler.removeCallbacks(tick)
            sharedPrefs.unregisterOnSharedPreferenceChangeListener(this)
            unregisterReceiver(screenReceiver)
            super.onDestroy()
        }

        override fun onSurfaceChanged(holder: SurfaceHolder, format: Int, width: Int, height: Int) {
            super.onSurfaceChanged(holder, format, width, height)
            this.width = width
            this.height = height
            restart()
        }

        override fun onVisibilityChanged(visible: Boolean) {
            this.visible = visible
            restart()
        }

        override fun onSurfaceDestroyed(holder: SurfaceHolder) {
            visible = false
            handler.removeCallbacks(tick)
            super.onSurfaceDestroyed(holder)
        }

        override fun onSharedPreferenceChanged(sharedPreferences: SharedPreferences?, key: String?) = restart()

        /** Draws the current state now and starts or stops the frames to match it. */
        private fun restart() {
            handler.removeCallbacks(tick)
            if (!visible) return
            draw()
            if (shouldAnimate()) handler.postDelayed(tick, FRAME_MS)
        }

        /** The art shows on the lock screen and in the picker's preview; Home gets the plain ground. */
        private fun showsArt(): Boolean {
            if (isPreview) return true
            if (Build.VERSION.SDK_INT >= 34 && wallpaperFlags == WallpaperManager.FLAG_LOCK) return true
            return keyguard.isKeyguardLocked
        }

        private fun shouldAnimate(): Boolean =
            visible && power.isInteractive && showsArt() && prefs.lockArt != "plain" &&
                    Settings.Global.getFloat(contentResolver, Settings.Global.ANIMATOR_DURATION_SCALE, 1f) > 0f

        private fun draw() {
            if (width == 0 || height == 0) return
            val holder = surfaceHolder
            var canvas: Canvas? = null
            try {
                canvas = if (Build.VERSION.SDK_INT >= 26) holder.lockHardwareCanvas() else holder.lockCanvas()
                if (canvas == null) return
                val tint = PixelTheme.tint(prefs.tint)
                val ground = tint?.ground ?: Color.BLACK
                val ink = tint?.ink ?: Color.WHITE
                val art = if (showsArt()) prefs.lockArt else "plain"
                PixelArt.drawWallpaper(canvas, art, ground, ink, width, height, frame)
            } catch (e: Exception) {
                e.printStackTrace()
            } finally {
                canvas?.let { runCatching { holder.unlockCanvasAndPost(it) } }
            }
        }
    }

    companion object {
        private const val FRAME_MS = 140L

        fun component(context: Context) = ComponentName(context, LockArtWallpaper::class.java)

        /** Which of FLAG_SYSTEM / FLAG_LOCK currently show this live wallpaper (0 = neither). */
        fun activeFlags(context: Context): Int {
            val manager = WallpaperManager.getInstance(context)
            val ours = { info: android.app.WallpaperInfo? -> info?.component == component(context) }
            var flags = 0
            val system = ours(manager.wallpaperInfo)
            if (system) flags = flags or WallpaperManager.FLAG_SYSTEM
            val lock = if (Build.VERSION.SDK_INT >= 34) ours(manager.getWallpaperInfo(WallpaperManager.FLAG_LOCK))
            else false
            // No separate lock wallpaper means the lock screen shows the home one
            val lockSharesHome = Build.VERSION.SDK_INT >= 24 && manager.getWallpaperId(WallpaperManager.FLAG_LOCK) < 0
            if (lock || (system && lockSharesHome)) flags = flags or WallpaperManager.FLAG_LOCK
            return flags
        }

        fun isActive(context: Context) = activeFlags(context) != 0

        /** Opens the system's preview of this wallpaper; the user taps Set to apply it. */
        fun pickerIntent(context: Context): Intent =
            Intent(WallpaperManager.ACTION_CHANGE_LIVE_WALLPAPER)
                .putExtra(WallpaperManager.EXTRA_LIVE_WALLPAPER_COMPONENT, component(context))
    }
}
