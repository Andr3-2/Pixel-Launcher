package app.olauncher.data

import androidx.annotation.StyleRes
import app.olauncher.R

/**
 * The pixel launcher's look: a two-tone screen tint, one typeface and the art drawn
 * on the lock-screen wallpaper. Each option is stored in [Prefs] by its id.
 */
object PixelTheme {

    /** A screen tint: [ground] is the wallpaper, [ink] is everything drawn on it. */
    data class Tint(val id: String, val label: String, val ground: Int, val ink: Int, @StyleRes val style: Int) {
        val isDark: Boolean get() = luminance(ground) < 0.5
    }

    data class Typeface(val id: String, val label: String, @StyleRes val style: Int, val scale: Float = 1f)

    data class Art(val id: String, val label: String)

    /** Tint id that keeps Olauncher's original black/white look and allows the daily wallpaper. */
    const val TINT_NONE = "none"
    const val TYPEFACE_SYSTEM = "system"

    val tints = listOf(
        Tint("classic", "Classic", 0xFFC4CFA1.toInt(), 0xFF1F2A12.toInt(), R.style.Tint_Classic),
        Tint("paper", "Paper", 0xFFE9E7DF.toInt(), 0xFF161614.toInt(), R.style.Tint_Paper),
        Tint("amber", "Amber", 0xFF1B1408.toInt(), 0xFFFFB000.toInt(), R.style.Tint_Amber),
        Tint("ice", "Ice", 0xFFD6E6EC.toInt(), 0xFF0F2530.toInt(), R.style.Tint_Ice),
        Tint("terminal", "Terminal", 0xFF0C120C.toInt(), 0xFF5CF07A.toInt(), R.style.Tint_Terminal),
        Tint("dark", "Dark", 0xFF141414.toInt(), 0xFFE8E6DC.toInt(), R.style.Tint_Dark),
        Tint("backlight", "Backlight", 0xFF9FD3C7.toInt(), 0xFF0F2A24.toInt(), R.style.Tint_Backlight),
        Tint("forest", "Forest", 0xFF1F3A2E.toInt(), 0xFFF3ECD8.toInt(), R.style.Tint_Forest),
    )

    val typefaces = listOf(
        // VT323 has a small x-height, so it is drawn larger to match the others
        Typeface("terminal", "Terminal", R.style.Typeface_Terminal, scale = 1.3f),
        Typeface("pixel", "Pixel", R.style.Typeface_Pixel),
        Typeface("blocky", "Blocky", R.style.Typeface_Blocky),
        Typeface("dot", "Dot", R.style.Typeface_Dot),
        Typeface("mono", "Mono", R.style.Typeface_Mono),
    )

    val arts = listOf(
        Art("plain", "Plain"),
        Art("sunset", "Sunset"),
        Art("city", "City"),
        Art("moon", "Moon"),
        Art("tape", "Tape"),
        Art("tv", "TV"),
        Art("globe", "Globe"),
    )

    fun tint(id: String): Tint? = tints.firstOrNull { it.id == id }
    fun typeface(id: String): Typeface? = typefaces.firstOrNull { it.id == id }

    fun luminance(color: Int): Double {
        val r = (color shr 16) and 0xFF
        val g = (color shr 8) and 0xFF
        val b = color and 0xFF
        return (0.299 * r + 0.587 * g + 0.114 * b) / 255.0
    }
}
