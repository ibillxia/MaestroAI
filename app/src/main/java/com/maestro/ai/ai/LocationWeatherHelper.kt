package com.maestro.ai.ai

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.location.Geocoder
import android.util.Log
import androidx.core.app.ActivityCompat
import com.google.android.gms.location.LocationServices
import com.google.android.gms.location.Priority
import com.google.android.gms.tasks.CancellationTokenSource
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import java.io.BufferedReader
import java.io.InputStreamReader
import java.net.HttpURLConnection
import java.net.URL
import java.util.Locale
import kotlin.coroutines.resume

/**
 * Fetches current city name via FusedLocationProvider + Geocoder,
 * and weather via wttr.in free API. No API key needed.
 */
class LocationWeatherHelper(private val context: Context) {

    companion object {
        private const val TAG = "LocationWeather"
        private const val WEATHER_TIMEOUT_MS = 5000
    }

    data class LocationWeatherInfo(
        val city: String,
        val district: String = "",
        val weather: String = "",       // e.g. "晴, 19°C"
        val temperature: String = "",   // e.g. "19°C"
        val humidity: String = "",
        val description: String = ""    // Full text for AI prompt
    )

    /**
     * Get current location + weather info.
     * Returns null if location permission not granted or location unavailable.
     */
    suspend fun getLocationWeather(): LocationWeatherInfo? {
        if (ActivityCompat.checkSelfPermission(context, Manifest.permission.ACCESS_FINE_LOCATION)
            != PackageManager.PERMISSION_GRANTED &&
            ActivityCompat.checkSelfPermission(context, Manifest.permission.ACCESS_COARSE_LOCATION)
            != PackageManager.PERMISSION_GRANTED
        ) {
            return null
        }

        // 1. Get location
        val location = try {
            getCurrentLocation()
        } catch (e: Exception) {
            Log.w(TAG, "Location fetch failed: ${e.message}")
            null
        } ?: return null

        // 2. Reverse geocode → city name
        val cityInfo = try {
            reverseGeocode(location.first, location.second)
        } catch (e: Exception) {
            Log.w(TAG, "Geocode failed: ${e.message}")
            Pair("Unknown", "")
        }

        // 3. Fetch weather
        val weather = try {
            fetchWeather(cityInfo.first)
        } catch (e: Exception) {
            Log.w(TAG, "Weather fetch failed: ${e.message}")
            null
        }

        val city = cityInfo.first
        val district = cityInfo.second
        val temp = weather?.first ?: ""
        val weatherDesc = weather?.second ?: ""
        val humidity = weather?.third ?: ""

        val description = buildString {
            append("位置: $city")
            if (district.isNotBlank()) append(" $district")
            if (weatherDesc.isNotBlank()) append(", 天气: $weatherDesc")
            if (temp.isNotBlank()) append(", 温度: $temp")
            if (humidity.isNotBlank()) append(", 湿度: $humidity")
        }

        return LocationWeatherInfo(
            city = city,
            district = district,
            weather = if (weatherDesc.isNotBlank() && temp.isNotBlank()) "$weatherDesc, $temp" else "",
            temperature = temp,
            humidity = humidity,
            description = description
        )
    }

    private suspend fun getCurrentLocation(): Pair<Double, Double>? {
        val fusedClient = LocationServices.getFusedLocationProviderClient(context)

        return suspendCancellableCoroutine { cont ->
            val cts = CancellationTokenSource()
            cont.invokeOnCancellation { cts.cancel() }

            try {
                fusedClient.getCurrentLocation(Priority.PRIORITY_BALANCED_POWER_ACCURACY, cts.token)
                    .addOnSuccessListener { loc ->
                        if (loc != null) {
                            cont.resume(Pair(loc.latitude, loc.longitude))
                        } else {
                            // Try last known location as fallback
                            fusedClient.lastLocation.addOnSuccessListener { lastLoc ->
                                if (lastLoc != null) {
                                    cont.resume(Pair(lastLoc.latitude, lastLoc.longitude))
                                } else {
                                    cont.resume(null)
                                }
                            }.addOnFailureListener {
                                cont.resume(null)
                            }
                        }
                    }
                    .addOnFailureListener {
                        cont.resume(null)
                    }
            } catch (e: SecurityException) {
                cont.resume(null)
            }
        }
    }

    @Suppress("DEPRECATION")
    private suspend fun reverseGeocode(lat: Double, lon: Double): Pair<String, String> =
        withContext(Dispatchers.IO) {
            try {
                val geocoder = Geocoder(context, Locale.getDefault())
                val addresses = geocoder.getFromLocation(lat, lon, 1)
                if (!addresses.isNullOrEmpty()) {
                    val addr = addresses[0]
                    val city = addr.locality ?: addr.subAdminArea ?: addr.adminArea ?: "Unknown"
                    val district = addr.subLocality ?: ""
                    Pair(city, district)
                } else {
                    Pair("Unknown", "")
                }
            } catch (e: Exception) {
                Pair("Unknown", "")
            }
        }

    /**
     * Fetch weather from wttr.in (free, no API key).
     * Returns Triple(temperature, weatherDesc, humidity).
     */
    private suspend fun fetchWeather(city: String): Triple<String, String, String>? =
        withContext(Dispatchers.IO) {
            try {
                val encodedCity = java.net.URLEncoder.encode(city, "UTF-8")
                val url = URL("https://wttr.in/$encodedCity?format=j1")
                val conn = url.openConnection() as HttpURLConnection
                conn.connectTimeout = WEATHER_TIMEOUT_MS
                conn.readTimeout = WEATHER_TIMEOUT_MS
                conn.setRequestProperty("User-Agent", "MaestroAI/1.0")

                val response = BufferedReader(InputStreamReader(conn.inputStream)).use {
                    it.readText()
                }

                val json = com.google.gson.JsonParser.parseString(response).asJsonObject
                val current = json.getAsJsonArray("current_condition")
                    ?.firstOrNull()?.asJsonObject ?: return@withContext null

                val tempC = current.get("temp_C")?.asString ?: ""
                val humidity = current.get("humidity")?.asString ?: ""

                // Get Chinese weather description if available
                val weatherDesc = current.getAsJsonArray("lang_zh")
                    ?.firstOrNull()?.asJsonObject
                    ?.get("value")?.asString
                    ?: current.getAsJsonArray("weatherDesc")
                        ?.firstOrNull()?.asJsonObject
                        ?.get("value")?.asString
                    ?: ""

                Triple("${tempC}°C", weatherDesc, "${humidity}%")
            } catch (e: Exception) {
                Log.w(TAG, "Weather API error: ${e.message}")
                null
            }
        }
}
