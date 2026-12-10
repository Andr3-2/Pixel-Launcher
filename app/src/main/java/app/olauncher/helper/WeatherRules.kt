package app.olauncher.helper

import kotlin.math.roundToInt

/** Pure weather helpers: WMO weather codes, units and staleness. Unit tested. */
object WeatherRules {

    /** Refresh when Home is shown and the data is older than this. */
    const val REFRESH_AFTER_MS = 30 * 60 * 1000L

    /** Older data is hidden rather than shown as if current. */
    const val HIDE_AFTER_MS = 6 * 60 * 60 * 1000L

    enum class Condition {
        CLEAR, MAINLY_CLEAR, PARTLY_CLOUDY, OVERCAST, FOG, DRIZZLE, RAIN, SHOWERS, SNOW, THUNDER, UNKNOWN
    }

    /** Open-Meteo's weather_code (WMO 4677) to a condition. */
    fun condition(code: Int): Condition = when (code) {
        0 -> Condition.CLEAR
        1 -> Condition.MAINLY_CLEAR
        2 -> Condition.PARTLY_CLOUDY
        3 -> Condition.OVERCAST
        45, 48 -> Condition.FOG
        in 51..57 -> Condition.DRIZZLE
        in 61..67 -> Condition.RAIN
        in 80..82 -> Condition.SHOWERS
        in 71..77, 85, 86 -> Condition.SNOW
        in 95..99 -> Condition.THUNDER
        else -> Condition.UNKNOWN
    }

    /** Countries that use Fahrenheit day to day. */
    fun usesFahrenheit(country: String): Boolean =
        country.uppercase() in setOf("US", "LR", "MM", "BS", "BZ", "KY", "PW", "FM", "MH")

    /** Coordinates are rounded to 2 decimals (about 1 km) before leaving the phone. */
    fun roundCoordinate(value: Double): Double = (value * 100).roundToInt() / 100.0

    fun isStale(fetchedAt: Long, now: Long): Boolean = now - fetchedAt > REFRESH_AFTER_MS || fetchedAt > now

    fun isTooOld(fetchedAt: Long, now: Long): Boolean = now - fetchedAt > HIDE_AFTER_MS || fetchedAt > now
}
