package com.almoheet.tv.data

import android.annotation.SuppressLint
import android.content.Context
import android.location.Geocoder
import android.location.LocationManager
import android.os.Handler
import android.os.Looper
import com.almoheet.tv.model.WeatherLocationState
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONObject
import java.util.Locale
import java.util.TimeZone
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import kotlin.math.roundToInt

object WeatherService {

    private val executor = Executors.newSingleThreadExecutor()
    private val mainHandler = Handler(Looper.getMainLooper())
    private val httpClient = OkHttpClient.Builder()
        .connectTimeout(6, TimeUnit.SECONDS)
        .readTimeout(6, TimeUnit.SECONDS)
        .build()

    fun fetchWeatherAndCity(
        context: Context,
        onResult: (WeatherLocationState) -> Unit
    ) {
        val prefs = AppPreferences(context)
        val customCity = prefs.getCustomCity()

        executor.execute {
            try {
                var lat: Double? = null
                var lon: Double? = null
                var cityName = customCity

                // 1. Try Android LocationManager if permission is granted
                val deviceCoords = getDeviceLastKnownCoordinates(context)
                if (deviceCoords != null) {
                    lat = deviceCoords.first
                    lon = deviceCoords.second
                    if (cityName.isBlank()) {
                        cityName = reverseGeocodeCity(context, lat, lon) ?: ""
                    }
                }

                // 2. If no GPS coordinates (common on Android TV), use IP Geolocation API
                if (lat == null || lon == null || cityName.isBlank()) {
                    val ipGeo = fetchIpGeoLocation()
                    if (ipGeo != null) {
                        lat = lat ?: ipGeo.first
                        lon = lon ?: ipGeo.second
                        if (cityName.isBlank()) {
                            cityName = ipGeo.third
                        }
                    }
                }

                // 3. Fallback to TimeZone-based regional capital if offline
                val fallbackInfo = inferCityFromTimeZone()
                val finalLat = lat ?: fallbackInfo.second
                val finalLon = lon ?: fallbackInfo.third
                val finalCity = if (cityName.isNotBlank()) cityName else fallbackInfo.first

                // 4. Query Open-Meteo for real-time temperature and weather code
                val weatherUrl =
                    "https://api.open-meteo.com/v1/forecast?latitude=$finalLat&longitude=$finalLon&current_weather=true"
                val request = Request.Builder().url(weatherUrl).build()

                httpClient.newCall(request).execute().use { response ->
                    if (response.isSuccessful) {
                        val body = response.body?.string() ?: ""
                        val root = JSONObject(body)
                        val current = root.optJSONObject("current_weather")
                        if (current != null) {
                            val temp = current.optDouble("temperature", 26.0).roundToInt()
                            val code = current.optInt("weathercode", 0)
                            val (condText, emoji) = mapWeatherCode(code)
                            val state = WeatherLocationState(
                                city = finalCity,
                                country = "",
                                tempCelsius = temp,
                                conditionText = condText,
                                iconEmoji = emoji
                            )
                            mainHandler.post { onResult(state) }
                            return@execute
                        }
                    }
                }

                // Offline / fallback weather state
                val fallbackState = WeatherLocationState(
                    city = finalCity,
                    country = "",
                    tempCelsius = 27,
                    conditionText = "صافٍ ومعتدل",
                    iconEmoji = "☀️"
                )
                mainHandler.post { onResult(fallbackState) }
            } catch (_: Exception) {
                val (fallbackCity, _, _) = inferCityFromTimeZone()
                val city = if (customCity.isNotBlank()) customCity else fallbackCity
                mainHandler.post {
                    onResult(
                        WeatherLocationState(
                            city = city,
                            country = "",
                            tempCelsius = 27,
                            conditionText = "أجواء صافية",
                            iconEmoji = "☀️"
                        )
                    )
                }
            }
        }
    }

    @SuppressLint("MissingPermission")
    private fun getDeviceLastKnownCoordinates(context: Context): Pair<Double, Double>? {
        return try {
            val lm = context.getSystemService(Context.LOCATION_SERVICE) as? LocationManager
                ?: return null
            val providers = lm.getProviders(true)
            for (provider in providers) {
                val loc = lm.getLastKnownLocation(provider)
                if (loc != null) {
                    return Pair(loc.latitude, loc.longitude)
                }
            }
            null
        } catch (_: SecurityException) {
            null
        } catch (_: Exception) {
            null
        }
    }

    @Suppress("DEPRECATION")
    private fun reverseGeocodeCity(context: Context, lat: Double, lon: Double): String? {
        return try {
            val geocoder = Geocoder(context, Locale.forLanguageTag("ar"))
            val addresses = geocoder.getFromLocation(lat, lon, 1)
            val addr = addresses?.firstOrNull()
            addr?.locality ?: addr?.subAdminArea ?: addr?.adminArea
        } catch (_: Exception) {
            null
        }
    }

    private fun fetchIpGeoLocation(): Triple<Double, Double, String>? {
        return try {
            val req = Request.Builder()
                .url("https://ipwho.is/?lang=ar")
                .build()
            httpClient.newCall(req).execute().use { resp ->
                if (resp.isSuccessful) {
                    val json = JSONObject(resp.body?.string() ?: "")
                    if (json.optBoolean("success", true)) {
                        val lat = json.optDouble("latitude", Double.NaN)
                        val lon = json.optDouble("longitude", Double.NaN)
                        val city = json.optString("city", "")
                        if (!lat.isNaN() && !lon.isNaN() && city.isNotBlank()) {
                            return Triple(lat, lon, translateCommonCityName(city))
                        }
                    }
                }
            }
            null
        } catch (_: Exception) {
            null
        }
    }

    private fun translateCommonCityName(rawCity: String): String {
        val map = mapOf(
            "Riyadh" to "الرياض",
            "Jeddah" to "جدة",
            "Dammam" to "الدمام",
            "Mecca" to "مكة المكرمة",
            "Medina" to "المدينة المنورة",
            "Dubai" to "دبي",
            "Abu Dhabi" to "أبوظبي",
            "Doha" to "الدوحة",
            "Kuwait City" to "الكويت",
            "Manama" to "المنامة",
            "Muscat" to "مسقط",
            "Cairo" to "القاهرة",
            "Alexandria" to "الإسكندرية",
            "Amman" to "عمّان",
            "Baghdad" to "بغداد",
            "Beirut" to "بيروت",
            "Damascus" to "دمشق",
            "Casablanca" to "الدار البيضاء",
            "Rabat" to "الرباط",
            "Algiers" to "الجزائر",
            "Tunis" to "تونس",
            "Sanaa" to "صنعاء",
            "Khartoum" to "الخرطوم"
        )
        return map[rawCity] ?: rawCity
    }

    private fun inferCityFromTimeZone(): Triple<String, Double, Double> {
        val tzId = TimeZone.getDefault().id
        return when {
            tzId.contains("Riyadh") -> Triple("الرياض", 24.7136, 46.6753)
            tzId.contains("Dubai") || tzId.contains("Muscat") -> Triple("دبي", 25.2048, 55.2708)
            tzId.contains("Baghdad") -> Triple("بغداد", 33.3152, 44.3661)
            tzId.contains("Kuwait") -> Triple("الكويت", 29.3759, 47.9774)
            tzId.contains("Qatar") -> Triple("الدوحة", 25.2854, 51.5310)
            tzId.contains("Cairo") -> Triple("القاهرة", 30.0444, 31.2357)
            tzId.contains("Amman") -> Triple("عمّان", 31.9454, 35.9284)
            tzId.contains("Casablanca") -> Triple("الدار البيضاء", 33.5731, -7.5898)
            tzId.contains("Algiers") -> Triple("الجزائر", 36.7538, 3.0588)
            tzId.contains("Tunis") -> Triple("تونس", 36.8065, 10.1815)
            else -> Triple("الرياض", 24.7136, 46.6753)
        }
    }

    private fun mapWeatherCode(code: Int): Pair<String, String> {
        return when (code) {
            0 -> Pair("سماء صافية", "☀️")
            1, 2 -> Pair("غائم جزئياً", "⛅")
            3 -> Pair("غائم", "☁️")
            45, 48 -> Pair("ضبابي", "🌫️")
            51, 53, 55, 61, 63, 65 -> Pair("أمطار خفيفة", "🌧️")
            80, 81, 82 -> Pair("زخات مطر", "🌦️")
            95, 96, 99 -> Pair("عواصف رعدية", "⛈️")
            else -> Pair("أجواء معتدلة", "🌤️")
        }
    }
}
