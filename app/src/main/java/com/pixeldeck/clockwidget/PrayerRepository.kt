package com.pixeldeck.clockwidget

import android.content.Context
import android.os.Handler
import android.os.Looper
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicBoolean

data class PrayerSchedule(
    val city: String,
    val dateKey: String,
    val fajr: String,
    val dhuhr: String,
    val asr: String,
    val maghrib: String,
    val isha: String
) {
    fun orderedEntries(): List<Pair<String, String>> = listOf(
        "Fajr" to fajr,
        "Dhuhr" to dhuhr,
        "Asr" to asr,
        "Maghrib" to maghrib,
        "Isha" to isha
    )

    fun nextPrayer(now: Date = Date()): NextPrayer? = nextPrayerInfo(now)?.next

    fun nextPrayerInfo(now: Date = Date()): NextPrayerInfo? {
        val cal = Calendar.getInstance().apply { time = now }
        val nowMin = cal.get(Calendar.HOUR_OF_DAY) * 60 + cal.get(Calendar.MINUTE)
        val ordered = orderedEntries()
        for (idx in ordered.indices) {
            val (name, timeStr) = ordered[idx]
            val mins = parseMinutes(timeStr) ?: continue
            if (mins > nowMin) {
                val diff = mins - nowMin
                return NextPrayerInfo(
                    next = NextPrayer(name, timeStr),
                    index = idx,
                    countdown = formatCountdown(diff)
                )
            }
        }
        val fajrMin = parseMinutes(fajr)
        if (fajr.isNotBlank() && fajrMin != null) {
            val diff = (24 * 60 - nowMin) + fajrMin
            return NextPrayerInfo(
                next = NextPrayer("Fajr", fajr),
                index = 0,
                countdown = formatCountdown(diff)
            )
        }
        return null
    }

    private fun parseMinutes(hhmm: String): Int? {
        val parts = hhmm.split(":")
        if (parts.size < 2) return null
        val h = parts[0].trim().toIntOrNull() ?: return null
        val m = parts[1].trim().take(2).toIntOrNull() ?: return null
        return h * 60 + m
    }

    private fun formatCountdown(diffMinutes: Int): String {
        val h = diffMinutes / 60
        val m = diffMinutes % 60
        return when {
            h > 0 && m > 0 -> "dans ${h}h ${m.toString().padStart(2, '0')}"
            h > 0 -> "dans ${h}h"
            else -> "dans ${m} min"
        }
    }

    companion object {
        fun samplePreview(city: String): PrayerSchedule = PrayerSchedule(
            city = city,
            dateKey = "2026-12-28",
            fajr = "06:48",
            dhuhr = "12:41",
            asr = "14:52",
            maghrib = "17:04",
            isha = "18:40"
        )
    }
}

data class NextPrayer(
    val name: String,
    val time: String
) {
    fun shortLabel(): String = "$name $time"
}

data class NextPrayerInfo(
    val next: NextPrayer,
    val index: Int,
    val countdown: String
)

object PrayerRepository {

    private const val PREFS_NAME = "pixel_clock_prayer_prefs"
    private const val KEY_CITY = "p_city"
    private const val KEY_DATE = "p_date"
    private const val KEY_FAJR = "p_fajr"
    private const val KEY_DHUHR = "p_dhuhr"
    private const val KEY_ASR = "p_asr"
    private const val KEY_MAGHRIB = "p_maghrib"
    private const val KEY_ISHA = "p_isha"

    private const val RETRY_COOLDOWN_MS = 120_000L

    private val executor = Executors.newSingleThreadExecutor()
    private val mainHandler = Handler(Looper.getMainLooper())
    private val inFlight = AtomicBoolean(false)

    @Volatile
    private var memoryCache: PrayerSchedule? = null

    @Volatile
    private var lastAttemptMs: Long = 0L

    private fun todayKey(now: Date = Date()): String =
        SimpleDateFormat("yyyy-MM-dd", Locale.US).format(now)

    fun invalidate() {
        memoryCache = null
        lastAttemptMs = 0L
    }

    fun getCachedSchedule(context: Context): PrayerSchedule? {
        memoryCache?.let { return it }
        val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        val dateKey = prefs.getString(KEY_DATE, null) ?: return null
        val city = prefs.getString(KEY_CITY, null) ?: return null
        val fajr = prefs.getString(KEY_FAJR, "") ?: ""
        if (fajr.isBlank()) return null
        val sched = PrayerSchedule(
            city = city,
            dateKey = dateKey,
            fajr = fajr,
            dhuhr = prefs.getString(KEY_DHUHR, "") ?: "",
            asr = prefs.getString(KEY_ASR, "") ?: "",
            maghrib = prefs.getString(KEY_MAGHRIB, "") ?: "",
            isha = prefs.getString(KEY_ISHA, "") ?: ""
        )
        memoryCache = sched
        return sched
    }

    fun getNextPrayer(context: Context, now: Date = Date()): NextPrayer? =
        getCachedSchedule(context)?.nextPrayer(now)

    fun refreshIfStale(context: Context, force: Boolean = false, onUpdated: (() -> Unit)? = null) {
        val appCtx = context.applicationContext
        val loc = WeatherRepository.getLocation(appCtx)
        val today = todayKey()
        val cached = getCachedSchedule(appCtx)

        val isFresh = cached != null && cached.city == loc.city && cached.dateKey == today
        val now = System.currentTimeMillis()
        if (!force && isFresh) return
        if (!force && (now - lastAttemptMs) < RETRY_COOLDOWN_MS) return
        if (!inFlight.compareAndSet(false, true)) return

        lastAttemptMs = now
        executor.execute {
            var updated = false
            try {
                val url = String.format(
                    Locale.US,
                    "https://api.aladhan.com/v1/timings?latitude=%.5f&longitude=%.5f&method=12",
                    loc.lat,
                    loc.lon
                )
                val conn = (URL(url).openConnection() as HttpURLConnection).apply {
                    requestMethod = "GET"
                    connectTimeout = 8000
                    readTimeout = 8000
                    setRequestProperty("User-Agent", "PixelClockWidget/2.0")
                }
                val body = try {
                    if (conn.responseCode !in 200..299) null
                    else conn.inputStream.bufferedReader(Charsets.UTF_8).use { it.readText() }
                } finally {
                    conn.disconnect()
                }
                if (body != null) {
                    val timings = JSONObject(body).optJSONObject("data")?.optJSONObject("timings")
                    if (timings != null) {
                        fun clean(k: String): String =
                            timings.optString(k, "").replace(Regex("\\s*\\(.*\\)$"), "").trim()

                        val sched = PrayerSchedule(
                            city = loc.city,
                            dateKey = today,
                            fajr = clean("Fajr"),
                            dhuhr = clean("Dhuhr"),
                            asr = clean("Asr"),
                            maghrib = clean("Maghrib"),
                            isha = clean("Isha")
                        )
                        if (sched.fajr.isNotBlank()) {
                            memoryCache = sched
                            appCtx.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE).edit()
                                .putString(KEY_CITY, sched.city)
                                .putString(KEY_DATE, sched.dateKey)
                                .putString(KEY_FAJR, sched.fajr)
                                .putString(KEY_DHUHR, sched.dhuhr)
                                .putString(KEY_ASR, sched.asr)
                                .putString(KEY_MAGHRIB, sched.maghrib)
                                .putString(KEY_ISHA, sched.isha)
                                .apply()
                            updated = true
                        }
                    }
                }
            } catch (_: Exception) {
            } finally {
                inFlight.set(false)
            }
            mainHandler.post {
                if (updated) {
                    PixelClockWidgetProvider.updateAllWidgets(appCtx)
                    PrayerTimesWidgetProvider.updateAllWidgets(appCtx)
                }
                onUpdated?.invoke()
            }
        }
    }
}
