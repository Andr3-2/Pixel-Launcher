package app.olauncher.helper

import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
import android.provider.Settings
import app.olauncher.data.PixelTheme
import app.olauncher.data.Prefs
import org.json.JSONObject

/**
 * Sets the phone's Material You colours (Android 12+) from the launcher tint, by writing the
 * same secure setting the system's Wallpaper & style screen writes. That needs
 * WRITE_SECURE_SETTINGS, which only adb can grant:
 *   adb shell pm grant <package> android.permission.WRITE_SECURE_SETTINGS
 * The setting as it was before is kept, so turning this off puts the phone's own choice back.
 */
object SystemColors {

    private const val KEY = "theme_customization_overlay_packages"
    private const val PREFIX = "android.theme.customization."

    fun isSupported(): Boolean = Build.VERSION.SDK_INT >= Build.VERSION_CODES.S

    fun canWrite(context: Context): Boolean = isSupported() &&
            context.checkSelfPermission(android.Manifest.permission.WRITE_SECURE_SETTINGS) ==
            PackageManager.PERMISSION_GRANTED

    fun grantCommand(context: Context) =
        "adb shell pm grant ${context.packageName} android.permission.WRITE_SECURE_SETTINGS"

    /** Applies the tint as the phone's colours. Returns false if it could not. */
    fun apply(context: Context, prefs: Prefs, tint: PixelTheme.Tint): Boolean {
        if (!canWrite(context)) return false
        return try {
            val resolver = context.contentResolver
            val current = Settings.Secure.getString(resolver, KEY)
            if (prefs.systemColorsBackup == null) prefs.systemColorsBackup = current ?: ""
            val json = runCatching { JSONObject(current ?: "{}") }.getOrDefault(JSONObject())
            val seed = String.format("%06X", seedColor(tint) and 0xFFFFFF)
            json.put("${PREFIX}color_source", "preset")
            json.put("${PREFIX}system_palette", seed)
            json.put("${PREFIX}accent_color", seed)
            json.put("${PREFIX}theme_style", style(tint))
            json.put("_applied_timestamp", System.currentTimeMillis())
            Settings.Secure.putString(resolver, KEY, json.toString())
        } catch (e: Exception) {
            false
        }
    }

    /** Puts back the phone's colours from before the launcher changed them. */
    fun restore(context: Context, prefs: Prefs) {
        val backup = prefs.systemColorsBackup ?: return
        if (!canWrite(context)) return
        try {
            val json = runCatching { JSONObject(backup.ifEmpty { "{}" }) }.getOrDefault(JSONObject())
            // A new timestamp so the system notices the change
            json.put("_applied_timestamp", System.currentTimeMillis())
            Settings.Secure.putString(context.contentResolver, KEY, json.toString())
            prefs.systemColorsBackup = null
        } catch (_: Exception) {
        }
    }

    /** The tint's more colourful half: the ink for Amber or Terminal, the ground for Classic. */
    fun seedColor(tint: PixelTheme.Tint): Int =
        if (spread(tint.ink) >= spread(tint.ground)) tint.ink else tint.ground

    /** Grey tints (Paper, Dark) get a grey phone; the rest keep their colour as close as possible. */
    fun style(tint: PixelTheme.Tint): String = when {
        spread(seedColor(tint)) < GREY_SPREAD -> "MONOCHROMATIC"
        Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE -> "FIDELITY"
        else -> "CONTENT"
    }

    private const val GREY_SPREAD = 16

    private fun spread(color: Int): Int {
        val r = (color shr 16) and 0xFF
        val g = (color shr 8) and 0xFF
        val b = color and 0xFF
        return maxOf(r, g, b) - minOf(r, g, b)
    }
}
