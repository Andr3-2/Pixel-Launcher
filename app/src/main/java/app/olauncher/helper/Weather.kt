package app.olauncher.helper

import android.Manifest
import android.annotation.SuppressLint
import android.content.Context
import android.content.pm.PackageManager
import android.location.Geocoder
import android.location.Location
import android.location.LocationListener
import android.location.LocationManager
import android.os.Build
import android.os.Looper
import androidx.core.content.ContextCompat
import app.olauncher.data.Prefs
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import java.util.Locale
import kotlin.coroutines.resume
import kotlin.math.abs
import kotlin.math.roundToInt

/** What the info box shows. Temperatures are already in the user's unit. */
data class WeatherNow(
    val temperature: Int,
    val code: Int,
    val isDay: Boolean,
    val high: Int,
    val low: Int,
    val fahrenheit: Boolean,
    val city: String?,
    val fetchedAt: Long,
    // Rounded coordinates, kept so the city is looked up again only after a move
    val latitude: Double,
    val longitude: Double,
) {
    fun toJson(): String = JSONObject()
        .put("t", temperature).put("c", code).put("d", isDay).put("h", high).put("l", low)
        .put("f", fahrenheit).put("city", city ?: "").put("at", fetchedAt)
        .put("lat", latitude).put("lon", longitude)
        .toString()

    companion object {
        fun fromJson(json: String?): WeatherNow? = try {
            json?.let {
                val o = JSONObject(it)
                WeatherNow(
                    o.getInt("t"), o.getInt("c"), o.getBoolean("d"), o.getInt("h"), o.getInt("l"),
                    o.getBoolean("f"), o.getString("city").ifBlank { null }, o.getLong("at"),
                    o.getDouble("lat"), o.getDouble("lon"),
                )
            }
        } catch (_: Exception) {
            null
        }
    }
}

/**
 * Weather from Open-Meteo (free, no key, no account) for the phone's rough location.
 * Only rounded coordinates are sent. Runs while Home is in view, never in the background.
 */
object Weather {

    fun hasPermission(context: Context): Boolean =
        ContextCompat.checkSelfPermission(context, Manifest.permission.ACCESS_COARSE_LOCATION) ==
                PackageManager.PERMISSION_GRANTED

    fun cached(prefs: Prefs): WeatherNow? = WeatherNow.fromJson(prefs.weatherCache)

    /** Fetches fresh weather and stores it. Returns null, keeping the old data, if anything fails. */
    suspend fun refresh(context: Context, prefs: Prefs): WeatherNow? {
        if (!hasPermission(context)) return null
        val location = currentLocation(context) ?: return null
        val lat = WeatherRules.roundCoordinate(location.latitude)
        val lon = WeatherRules.roundCoordinate(location.longitude)
        val fahrenheit = WeatherRules.usesFahrenheit(Locale.getDefault().country)
        return withContext(Dispatchers.IO) {
            try {
                val json = fetch(lat, lon, fahrenheit)
                val current = json.getJSONObject("current")
                val daily = json.getJSONObject("daily")
                val old = cached(prefs)
                // Look the city up again only after moving a few km
                val city = if (old?.city != null && abs(old.latitude - lat) < 0.05 && abs(old.longitude - lon) < 0.05)
                    old.city else cityName(context, lat, lon)
                val now = WeatherNow(
                    temperature = current.getDouble("temperature_2m").roundToInt(),
                    code = current.getInt("weather_code"),
                    isDay = current.optInt("is_day", 1) == 1,
                    high = daily.getJSONArray("temperature_2m_max").getDouble(0).roundToInt(),
                    low = daily.getJSONArray("temperature_2m_min").getDouble(0).roundToInt(),
                    fahrenheit = fahrenheit,
                    city = city,
                    fetchedAt = System.currentTimeMillis(),
                    latitude = lat,
                    longitude = lon,
                )
                prefs.weatherCache = now.toJson()
                now
            } catch (_: Exception) {
                null
            }
        }
    }

    private fun fetch(lat: Double, lon: Double, fahrenheit: Boolean): JSONObject {
        val url = URL(
            "https://api.open-meteo.com/v1/forecast?latitude=$lat&longitude=$lon" +
                    "&current=temperature_2m,weather_code,is_day" +
                    "&daily=temperature_2m_max,temperature_2m_min&forecast_days=1&timezone=auto" +
                    if (fahrenheit) "&temperature_unit=fahrenheit" else ""
        )
        val connection = url.openConnection() as HttpURLConnection
        try {
            connection.connectTimeout = 10_000
            connection.readTimeout = 10_000
            if (connection.responseCode != 200) error("HTTP ${connection.responseCode}")
            return JSONObject(connection.inputStream.bufferedReader().use { it.readText() })
        } finally {
            connection.disconnect()
        }
    }

    @Suppress("DEPRECATION")
    private fun cityName(context: Context, lat: Double, lon: Double): String? = try {
        if (!Geocoder.isPresent()) null
        else Geocoder(context, Locale.getDefault()).getFromLocation(lat, lon, 1)?.firstOrNull()?.let {
            it.locality ?: it.subAdminArea ?: it.adminArea
        }
    } catch (_: Exception) {
        null
    }

    /** The last known rough location, or one fresh fix (up to 15 s) if there is none. */
    @SuppressLint("MissingPermission")
    private suspend fun currentLocation(context: Context): Location? {
        val manager = context.getSystemService(LocationManager::class.java) ?: return null
        val known = listOf(LocationManager.NETWORK_PROVIDER, LocationManager.PASSIVE_PROVIDER, LocationManager.GPS_PROVIDER)
            .mapNotNull { provider ->
                try {
                    manager.getLastKnownLocation(provider)
                } catch (_: Exception) {
                    null
                }
            }
            .maxByOrNull { it.time }
        if (known != null && System.currentTimeMillis() - known.time < 3 * 60 * 60 * 1000L) return known

        val provider = LocationManager.NETWORK_PROVIDER
        if (!manager.isProviderEnabled(provider)) return known
        val fresh = withTimeoutOrNull(15_000) {
            suspendCancellableCoroutine { cont ->
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                    val signal = android.os.CancellationSignal()
                    cont.invokeOnCancellation { signal.cancel() }
                    try {
                        manager.getCurrentLocation(provider, signal, context.mainExecutor) { cont.resume(it) }
                    } catch (_: Exception) {
                        cont.resume(null)
                    }
                } else {
                    val listener = object : LocationListener {
                        override fun onLocationChanged(location: Location) {
                            if (cont.isActive) cont.resume(location)
                        }

                        @Deprecated("Deprecated in Java")
                        override fun onStatusChanged(provider: String?, status: Int, extras: android.os.Bundle?) {
                        }
                    }
                    cont.invokeOnCancellation { manager.removeUpdates(listener) }
                    try {
                        @Suppress("DEPRECATION")
                        manager.requestSingleUpdate(provider, listener, Looper.getMainLooper())
                    } catch (_: Exception) {
                        cont.resume(null)
                    }
                }
            }
        }
        return fresh ?: known
    }
}
