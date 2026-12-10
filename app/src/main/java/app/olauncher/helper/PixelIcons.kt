package app.olauncher.helper

import android.content.Context
import android.content.pm.LauncherApps
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.drawable.AdaptiveIconDrawable
import android.graphics.drawable.Drawable
import android.os.Build
import android.util.LruCache
import app.olauncher.data.HomeItem
import java.io.File
import java.security.MessageDigest

/**
 * Real app icons made into n × n pixel icons on the device.
 * The result is a white mask on transparent: tint it with the ink colour and draw it without
 * filtering. Cached in memory and on disk per app, size and app version, so an app update
 * rebuilds its icon. Call [get] off the main thread.
 */
object PixelIcons {
    /** Icon detail choices, in icon pixels; finer ones keep more of the real icon. */
    val DETAILS = listOf(24, 32, 40, 48, 64)
    const val DEFAULT_DETAIL = 32

    /** Bump when the pixelation changes so old cached files are not reused. */
    private const val VERSION = 1

    private val memory = LruCache<String, Bitmap>(96)

    fun get(context: Context, item: HomeItem, n: Int): Bitmap? {
        val key = "v$VERSION|${item.key}|$n|${lastUpdate(context, item.pkg)}"
        memory.get(key)?.let { return it }

        val file = File(cacheDir(context), md5(key) + ".png")
        if (file.exists()) {
            BitmapFactory.decodeFile(file.path)?.let {
                memory.put(key, it)
                return it
            }
        }

        val source = source(context, item) ?: return null
        val bitmap = pixelate(source, n)
        memory.put(key, bitmap)
        try {
            file.outputStream().use { bitmap.compress(Bitmap.CompressFormat.PNG, 100, it) }
        } catch (e: Exception) {
            e.printStackTrace()
        }
        return bitmap
    }

    /** Drops old cached files, e.g. from before app updates. Keeps the [keep] newest. */
    fun trimDiskCache(context: Context, keep: Int = 400) {
        val files = cacheDir(context).listFiles() ?: return
        if (files.size <= keep) return
        files.sortedByDescending { it.lastModified() }.drop(keep).forEach { it.delete() }
    }

    fun pixelate(drawable: Drawable, n: Int): Bitmap {
        val size = n * PixelMask.SAMPLE
        val layerMask = adaptiveLayer(drawable)?.let { PixelMask.mask(render(it, size, crop = true), n) }
        // Not adaptive, or an empty layer: use the whole icon
        val mask = if (layerMask != null && layerMask.any { it }) layerMask
        else PixelMask.mask(render(drawable, size, crop = false), n)
        val pixels = IntArray(n * n) { if (mask[it]) Color.WHITE else Color.TRANSPARENT }
        return Bitmap.createBitmap(pixels, n, n, Bitmap.Config.ARGB_8888)
    }

    /** The themed-icon (monochrome) layer on Android 13+, else the adaptive foreground. */
    private fun adaptiveLayer(drawable: Drawable): Drawable? {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O || drawable !is AdaptiveIconDrawable) return null
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) drawable.monochrome?.let { return it }
        return drawable.foreground
    }

    private fun render(drawable: Drawable, size: Int, crop: Boolean): IntArray {
        val bitmap = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888)
        val oldBounds = drawable.copyBounds()
        // Adaptive layers are 108dp with the icon in the middle 72dp: draw 1.5x and keep the middle
        val pad = if (crop) size / 4 else 0
        drawable.setBounds(-pad, -pad, size + pad, size + pad)
        drawable.draw(Canvas(bitmap))
        drawable.bounds = oldBounds
        val pixels = IntArray(size * size)
        bitmap.getPixels(pixels, 0, size, 0, 0, size, size)
        bitmap.recycle()
        return pixels
    }

    /** Unbadged launcher icon of the app, or the pinned shortcut's icon. */
    private fun source(context: Context, item: HomeItem): Drawable? {
        val launcherApps = context.getSystemService(Context.LAUNCHER_APPS_SERVICE) as LauncherApps
        val user = getUserHandleFromString(context, item.user)
        val density = context.resources.displayMetrics.densityDpi
        return try {
            if (item.isShortcut) {
                val query = LauncherApps.ShortcutQuery().apply {
                    setPackage(item.pkg)
                    setQueryFlags(LauncherApps.ShortcutQuery.FLAG_MATCH_PINNED)
                }
                launcherApps.getShortcuts(query, user)?.find { it.id == item.shortcutId }
                    ?.let { launcherApps.getShortcutIconDrawable(it, density) }
                    ?: context.packageManager.getApplicationIcon(item.pkg)
            } else {
                val activities = launcherApps.getActivityList(item.pkg, user)
                val activity = activities.find { it.componentName.className == item.activity }
                    ?: activities.firstOrNull()
                activity?.getIcon(density)
            }
        } catch (e: Exception) {
            null
        }
    }

    private fun lastUpdate(context: Context, pkg: String): Long = try {
        context.packageManager.getPackageInfo(pkg, 0).lastUpdateTime
    } catch (e: Exception) {
        0L
    }

    private fun cacheDir(context: Context) = File(context.cacheDir, "pixel_icons").apply { mkdirs() }

    private fun md5(text: String): String =
        MessageDigest.getInstance("MD5").digest(text.toByteArray()).joinToString("") { "%02x".format(it) }
}
