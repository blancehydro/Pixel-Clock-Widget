package com.pixeldeck.clockwidget

import android.content.Context
import android.os.Handler
import android.os.Looper
import org.json.JSONArray
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder
import java.text.SimpleDateFormat
import java.util.Locale
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicBoolean
import kotlin.math.roundToInt

data class WeatherLocation(
    val city: String = "Paris",
    val lat: Double = 48.8566,
    val lon: Double = 2.3522
)

data class DailyForecast(
    val dateIso: String,
    val dayShort: String,
    val weatherCode: Int,
    val maxC: Int,
    val minC: Int,
    val precipProb: Int
) {
    fun iconRes(): Int = WeatherData.iconResFor(weatherCode, isDay = true)
}

data class WeatherData(
    val city: String,
    val tempC: Int,
    val weatherCode: Int,
    val isDay: Boolean,
    val fetchedAtMs: Long,
    val daily: List<DailyForecast> = emptyList()
) {
    fun iconRes(): Int = iconResFor(weatherCode, isDay)

    fun labelFr(): String = labelFrFor(weatherCode)

    companion object {
        fun iconResFor(code: Int, isDay: Boolean): Int = when {
            code == 0 -> if (isDay) R.drawable.ic_weather_sunny else R.drawable.ic_weather_clear_night
            code <= 2 -> if (isDay) R.drawable.ic_weather_partly_cloudy_day else R.drawable.ic_weather_partly_cloudy_night
            code == 3 -> R.drawable.ic_weather_cloud
            code == 45 || code == 48 -> R.drawable.ic_weather_foggy
            code in 51..67 || code in 80..82 -> R.drawable.ic_weather_rainy
            code in 71..77 || code == 85 || code == 86 -> R.drawable.ic_weather_weather_snowy
            code >= 95 -> R.drawable.ic_weather_thunderstorm
            else -> if (isDay) R.drawable.ic_weather_partly_cloudy_day else R.drawable.ic_weather_partly_cloudy_night
        }

        fun labelFrFor(code: Int): String = when {
            code == 0 -> "Ciel dégagé"
            code <= 2 -> "Partiellement nuageux"
            code == 3 -> "Couvert"
            code == 45 || code == 48 -> "Brouillard"
            code in 51..67 || code in 80..82 -> "Pluie"
            code in 71..77 || code == 85 || code == 86 -> "Neige"
            code >= 95 -> "Orage"
            else -> "Météo"
        }

        fun samplePreview(city: String): WeatherData = WeatherData(
            city = city,
            tempC = 9,
            weatherCode = 0,
            isDay = true,
            fetchedAtMs = 0L,
            daily = listOf(
                DailyForecast("2026-12-28", "Lun", 0, 12, 3, 5),
                DailyForecast("2026-12-29", "Mar", 2, 11, 2, 15),
                DailyForecast("2026-12-30", "Mer", 61, 8, 4, 70),
                DailyForecast("2026-12-31", "Jeu", 3, 9, 1, 20),
                DailyForecast("2027-01-01", "Ven", 0, 13, 2, 0)
            )
        )
    }
}

object WeatherRepository {

    private const val PREFS_NAME = "pixel_clock_weather_prefs"
    private const val KEY_CITY = "loc_city"
    private const val KEY_LAT = "loc_lat"
    private const val KEY_LON = "loc_lon"
    private const val KEY_TEMP = "cache_temp"
    private const val KEY_CODE = "cache_code"
    private const val KEY_IS_DAY = "cache_is_day"
    private const val KEY_CACHE_CITY = "cache_city"
    private const val KEY_FETCHED_AT = "cache_fetched_at"
    private const val KEY_DAILY_JSON = "cache_daily_json"

    private const val CACHE_TTL_MS = 20 * 60_000L
    private const val RETRY_COOLDOWN_MS = 60_000L

    private val executor = Executors.newSingleThreadExecutor()
    private val mainHandler = Handler(Looper.getMainLooper())
    private val inFlight = AtomicBoolean(false)

    @Volatile
    private var memoryCache: WeatherData? = null

    @Volatile
    private var lastAttemptMs: Long = 0L

    fun getLocation(context: Context): WeatherLocation {
        val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        val city = prefs.getString(KEY_CITY, null)
        if (city.isNullOrBlank() || !prefs.contains(KEY_LAT) || !prefs.contains(KEY_LON)) {
            return WeatherLocation()
        }
        return WeatherLocation(
            city = city,
            lat = java.lang.Double.longBitsToDouble(prefs.getLong(KEY_LAT, 0L)),
            lon = java.lang.Double.longBitsToDouble(prefs.getLong(KEY_LON, 0L))
        )
    }

    fun saveLocation(context: Context, loc: WeatherLocation) {
        val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        prefs.edit()
            .putString(KEY_CITY, loc.city)
            .putLong(KEY_LAT, java.lang.Double.doubleToRawLongBits(loc.lat))
            .putLong(KEY_LON, java.lang.Double.doubleToRawLongBits(loc.lon))
            .apply()
        PrayerRepository.invalidate()
    }

    fun getCachedWeather(context: Context): WeatherData? {
        memoryCache?.let { return it }
        val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        if (!prefs.contains(KEY_FETCHED_AT)) return null
        val daily = deserializeDaily(prefs.getString(KEY_DAILY_JSON, null))
        val data = WeatherData(
            city = prefs.getString(KEY_CACHE_CITY, getLocation(context).city) ?: "Paris",
            tempC = prefs.getInt(KEY_TEMP, 0),
            weatherCode = prefs.getInt(KEY_CODE, 0),
            isDay = prefs.getBoolean(KEY_IS_DAY, true),
            fetchedAtMs = prefs.getLong(KEY_FETCHED_AT, 0L),
            daily = daily
        )
        memoryCache = data
        return data
    }

    private fun saveCache(context: Context, data: WeatherData) {
        memoryCache = data
        val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        prefs.edit()
            .putString(KEY_CACHE_CITY, data.city)
            .putInt(KEY_TEMP, data.tempC)
            .putInt(KEY_CODE, data.weatherCode)
            .putBoolean(KEY_IS_DAY, data.isDay)
            .putLong(KEY_FETCHED_AT, data.fetchedAtMs)
            .putString(KEY_DAILY_JSON, serializeDaily(data.daily))
            .apply()
    }

    fun refreshIfStale(context: Context, force: Boolean = false, onUpdated: ((WeatherData?) -> Unit)? = null) {
        val appCtx = context.applicationContext
        val now = System.currentTimeMillis()
        val cached = getCachedWeather(appCtx)
        val loc = getLocation(appCtx)

        val isFresh = cached != null &&
            cached.city == loc.city &&
            cached.daily.isNotEmpty() &&
            (now - cached.fetchedAtMs) < CACHE_TTL_MS

        if (!force && isFresh) return
        if (!force && (now - lastAttemptMs) < RETRY_COOLDOWN_MS) return
        if (!inFlight.compareAndSet(false, true)) return

        lastAttemptMs = now
        executor.execute {
            var result: WeatherData? = null
            try {
                result = fetchForecastBlocking(loc)
                if (result != null) {
                    saveCache(appCtx, result)
                }
            } catch (_: Exception) {
            } finally {
                inFlight.set(false)
            }
            mainHandler.post {
                if (result != null) {
                    PixelClockWidgetProvider.updateAllWidgets(appCtx)
                    WeatherForecastWidgetProvider.updateAllWidgets(appCtx)
                }
                onUpdated?.invoke(result)
            }
        }
    }

    fun searchAndApplyCity(
        context: Context,
        cityQuery: String,
        onResult: (Result<WeatherData>) -> Unit
    ) {
        val appCtx = context.applicationContext
        val trimmed = cityQuery.trim()
        if (trimmed.isEmpty()) {
            onResult(Result.failure(IllegalArgumentException("Nom de ville vide")))
            return
        }

        executor.execute {
            val outcome: Result<WeatherData> = try {
                val encoded = URLEncoder.encode(trimmed, "UTF-8")
                val geoUrl = "https://geocoding-api.open-meteo.com/v1/search?name=$encoded&count=1&language=fr&format=json"
                val geoJson = JSONObject(httpGet(geoUrl))
                val results = geoJson.optJSONArray("results")
                if (results == null || results.length() == 0) {
                    Result.failure(IllegalStateException("Ville introuvable : $trimmed"))
                } else {
                    val hit = results.getJSONObject(0)
                    val loc = WeatherLocation(
                        city = hit.optString("name", trimmed),
                        lat = hit.getDouble("latitude"),
                        lon = hit.getDouble("longitude")
                    )
                    saveLocation(appCtx, loc)
                    val data = fetchForecastBlocking(loc)
                        ?: throw IllegalStateException("Météo indisponible")
                    saveCache(appCtx, data)
                    Result.success(data)
                }
            } catch (e: Exception) {
                Result.failure(e)
            }

            mainHandler.post {
                if (outcome.isSuccess) {
                    PixelClockWidgetProvider.updateAllWidgets(appCtx)
                    WeatherForecastWidgetProvider.updateAllWidgets(appCtx)
                }
                onResult(outcome)
            }
        }
    }

    fun applyCoordinates(
        context: Context,
        lat: Double,
        lon: Double,
        cityLabel: String,
        onResult: (Result<WeatherData>) -> Unit
    ) {
        val appCtx = context.applicationContext
        executor.execute {
            val outcome: Result<WeatherData> = try {
                val loc = WeatherLocation(city = cityLabel, lat = lat, lon = lon)
                saveLocation(appCtx, loc)
                val data = fetchForecastBlocking(loc)
                    ?: throw IllegalStateException("Météo indisponible")
                saveCache(appCtx, data)
                Result.success(data)
            } catch (e: Exception) {
                Result.failure(e)
            }

            mainHandler.post {
                if (outcome.isSuccess) {
                    PixelClockWidgetProvider.updateAllWidgets(appCtx)
                    WeatherForecastWidgetProvider.updateAllWidgets(appCtx)
                }
                onResult(outcome)
            }
        }
    }

    private fun fetchForecastBlocking(loc: WeatherLocation): WeatherData? {
        val url = String.format(
            Locale.US,
            "https://api.open-meteo.com/v1/forecast?latitude=%.5f&longitude=%.5f" +
                "&current=temperature_2m,weather_code,is_day" +
                "&daily=weather_code,temperature_2m_max,temperature_2m_min,precipitation_probability_max" +
                "&forecast_days=5&timezone=auto",
            loc.lat,
            loc.lon
        )
        val json = JSONObject(httpGet(url))
        val cur = json.optJSONObject("current") ?: return null
        val temp = cur.optDouble("temperature_2m", Double.NaN)
        if (temp.isNaN()) return null

        val dailyList = mutableListOf<DailyForecast>()
        val dailyObj = json.optJSONObject("daily")
        if (dailyObj != null) {
            val dates = dailyObj.optJSONArray("time")
            val codes = dailyObj.optJSONArray("weather_code")
            val maxs = dailyObj.optJSONArray("temperature_2m_max")
            val mins = dailyObj.optJSONArray("temperature_2m_min")
            val probs = dailyObj.optJSONArray("precipitation_probability_max")
            val count = minOf(
                dates?.length() ?: 0,
                codes?.length() ?: 0,
                maxs?.length() ?: 0,
                mins?.length() ?: 0
            ).coerceAtMost(5)

            val parser = SimpleDateFormat("yyyy-MM-dd", Locale.US)
            val locale = Locale.getDefault()
            val dayFmt = SimpleDateFormat("EEE", locale)

            for (i in 0 until count) {
                val iso = dates!!.optString(i, "")
                val shortName = try {
                    val d = parser.parse(iso)
                    if (d != null) {
                        dayFmt.format(d).replace(".", "").take(3).replaceFirstChar {
                            if (it.isLowerCase()) it.titlecase(locale) else it.toString()
                        }
                    } else iso.takeLast(2)
                } catch (_: Exception) {
                    iso.takeLast(2)
                }
                dailyList.add(
                    DailyForecast(
                        dateIso = iso,
                        dayShort = shortName,
                        weatherCode = codes!!.optInt(i, 0),
                        maxC = maxs!!.optDouble(i, 0.0).roundToInt(),
                        minC = mins!!.optDouble(i, 0.0).roundToInt(),
                        precipProb = probs?.optInt(i, 0) ?: 0
                    )
                )
            }
        }

        return WeatherData(
            city = loc.city,
            tempC = temp.roundToInt(),
            weatherCode = cur.optInt("weather_code", 0),
            isDay = cur.optInt("is_day", 1) == 1,
            fetchedAtMs = System.currentTimeMillis(),
            daily = dailyList
        )
    }

    private fun serializeDaily(list: List<DailyForecast>): String {
        val arr = JSONArray()
        for (d in list) {
            arr.put(
                JSONObject()
                    .put("iso", d.dateIso)
                    .put("day", d.dayShort)
                    .put("code", d.weatherCode)
                    .put("max", d.maxC)
                    .put("min", d.minC)
                    .put("prob", d.precipProb)
            )
        }
        return arr.toString()
    }

    private fun deserializeDaily(raw: String?): List<DailyForecast> {
        if (raw.isNullOrBlank()) return emptyList()
        return try {
            val arr = JSONArray(raw)
            val out = mutableListOf<DailyForecast>()
            for (i in 0 until arr.length()) {
                val o = arr.getJSONObject(i)
                out.add(
                    DailyForecast(
                        dateIso = o.optString("iso", ""),
                        dayShort = o.optString("day", ""),
                        weatherCode = o.optInt("code", 0),
                        maxC = o.optInt("max", 0),
                        minC = o.optInt("min", 0),
                        precipProb = o.optInt("prob", 0)
                    )
                )
            }
            out
        } catch (_: Exception) {
            emptyList()
        }
    }

    private fun httpGet(urlString: String): String {
        val conn = (URL(urlString).openConnection() as HttpURLConnection).apply {
            requestMethod = "GET"
            connectTimeout = 8000
            readTimeout = 8000
            setRequestProperty("User-Agent", "PixelClockWidget/2.0")
        }
        try {
            val code = conn.responseCode
            if (code !in 200..299) {
                throw IllegalStateException("HTTP $code")
            }
            return conn.inputStream.bufferedReader(Charsets.UTF_8).use { it.readText() }
        } finally {
            conn.disconnect()
        }
    }
}
