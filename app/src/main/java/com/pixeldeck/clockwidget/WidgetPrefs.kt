package com.pixeldeck.clockwidget

import android.content.Context
import android.graphics.Color
import android.os.Build
import androidx.core.content.ContextCompat
import kotlin.math.roundToInt

enum class ThemePalette(val key: String) {
    LAVENDER("lavender"),
    LAVENDER_VIVID("lavender_vivid"),
    BLUE("blue"),
    GREEN("green"),
    AMBER("amber"),
    DYNAMIC("dynamic"),
    CUSTOM("custom");

    companion object {
        fun fromKey(key: String?): ThemePalette =
            entries.firstOrNull { it.key == key } ?: LAVENDER
    }
}

enum class SecondsStyle(val key: String) {
    HIDDEN("hidden"),
    NORMAL("normal"),
    COMPACT("compact");

    companion object {
        fun fromKey(key: String?): SecondsStyle =
            entries.firstOrNull { it.key == key } ?: NORMAL
    }
}

enum class ClockLayoutMode(val key: String) {
    HORIZONTAL("horizontal"),
    STACKED("stacked");

    companion object {
        fun fromKey(key: String?): ClockLayoutMode =
            entries.firstOrNull { it.key == key } ?: HORIZONTAL
    }
}

enum class TapAction(val key: String) {
    OPEN_CLOCK("clock"),
    OPEN_SETTINGS("settings");

    companion object {
        fun fromKey(key: String?): TapAction =
            entries.firstOrNull { it.key == key } ?: OPEN_CLOCK
    }
}

data class ResolvedPalette(
    val digitColor: Int,
    val colonColor: Int,
    val dateColor: Int,
    val bgBaseColor: Int
)

data class ClockWidgetConfig(
    val palette: ThemePalette = ThemePalette.LAVENDER,
    val customHex: String = "#D0BCFF",
    val bgOpacity: Int = 100, // 0..100
    val textScale: Int = 100, // 70..100
    val secondsStyle: SecondsStyle = SecondsStyle.NORMAL,
    val layoutMode: ClockLayoutMode = ClockLayoutMode.HORIZONTAL,
    val pulseColons: Boolean = false,
    val use24Hour: Boolean = true,
    val showDate: Boolean = false,
    val showWeather: Boolean = true,
    val showBluetooth: Boolean = false,
    val showAlarm: Boolean = false,
    val showPrayer: Boolean = false,
    val hourlyChime: Boolean = false,
    val chimeQuietNight: Boolean = true,
    val tapAction: TapAction = TapAction.OPEN_CLOCK
) {
    val showSeconds: Boolean
        get() = secondsStyle != SecondsStyle.HIDDEN

    val needsPerSecondTick: Boolean
        get() = showSeconds || pulseColons

    fun resolvePalette(context: Context): ResolvedPalette {
        val digitColor = when (palette) {
            ThemePalette.LAVENDER -> Color.parseColor("#D0BCFF")
            ThemePalette.LAVENDER_VIVID -> Color.parseColor("#BFA2FF")
            ThemePalette.BLUE -> Color.parseColor("#AAC7FF")
            ThemePalette.GREEN -> Color.parseColor("#8DD8A0")
            ThemePalette.AMBER -> Color.parseColor("#FFB870")
            ThemePalette.DYNAMIC -> {
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                    ContextCompat.getColor(context, android.R.color.system_accent1_200)
                } else {
                    Color.parseColor("#D0BCFF")
                }
            }
            ThemePalette.CUSTOM -> parseHexColorOrDefault(customHex, Color.parseColor("#D0BCFF"))
        }

        // Exact 72% opacity of digit color -> blends to #9D8EC0 over #141218
        val colonColor = Color.argb(
            184,
            Color.red(digitColor),
            Color.green(digitColor),
            Color.blue(digitColor)
        )

        val dateColor = when (palette) {
            ThemePalette.LAVENDER -> Color.parseColor("#CAC4D0")
            ThemePalette.LAVENDER_VIVID -> Color.parseColor("#C7BFE0")
            ThemePalette.BLUE -> Color.parseColor("#C4C6D0")
            ThemePalette.GREEN -> Color.parseColor("#C2C9C2")
            ThemePalette.AMBER -> Color.parseColor("#D0C4B8")
            ThemePalette.DYNAMIC -> {
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                    ContextCompat.getColor(context, android.R.color.system_neutral2_200)
                } else {
                    Color.parseColor("#CAC4D0")
                }
            }
            ThemePalette.CUSTOM -> Color.parseColor("#CAC4D0")
        }

        val bgBaseColor = when (palette) {
            ThemePalette.LAVENDER, ThemePalette.LAVENDER_VIVID, ThemePalette.CUSTOM -> Color.parseColor("#141218")
            ThemePalette.BLUE -> Color.parseColor("#111318")
            ThemePalette.GREEN -> Color.parseColor("#101511")
            ThemePalette.AMBER -> Color.parseColor("#16130F")
            ThemePalette.DYNAMIC -> {
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                    ContextCompat.getColor(context, android.R.color.system_neutral1_900)
                } else {
                    Color.parseColor("#141218")
                }
            }
        }

        return ResolvedPalette(
            digitColor = digitColor,
            colonColor = colonColor,
            dateColor = dateColor,
            bgBaseColor = bgBaseColor
        )
    }

    fun resolvedBgColor(context: Context): Int {
        val base = resolvePalette(context).bgBaseColor
        val alpha = ((bgOpacity.coerceIn(0, 100) / 100f) * 255f).roundToInt()
        return Color.argb(alpha, Color.red(base), Color.green(base), Color.blue(base))
    }

    companion object {
        fun parseHexColorOrDefault(raw: String?, fallback: Int): Int {
            if (raw.isNullOrBlank()) return fallback
            val cleaned = raw.trim().let { if (it.startsWith("#")) it else "#$it" }
            return try {
                if (cleaned.length == 7 || cleaned.length == 9) {
                    Color.parseColor(cleaned)
                } else {
                    fallback
                }
            } catch (_: Exception) {
                fallback
            }
        }
    }
}

object WidgetPrefs {
    private const val PREFS_NAME = "pixel_clock_widget_prefs"
    private const val DEFAULT_PREFIX = "default_"

    private fun prefix(appWidgetId: Int): String =
        if (appWidgetId <= 0) DEFAULT_PREFIX else "widget_${appWidgetId}_"

    fun loadDefaults(context: Context): ClockWidgetConfig =
        loadWithPrefix(context, DEFAULT_PREFIX, fallback = ClockWidgetConfig())

    fun saveDefaults(context: Context, config: ClockWidgetConfig) {
        saveWithPrefix(context, DEFAULT_PREFIX, config)
    }

    fun loadForWidget(context: Context, appWidgetId: Int): ClockWidgetConfig {
        val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        val p = prefix(appWidgetId)
        val defaults = loadDefaults(context)
        if (!prefs.contains("${p}palette")) {
            return defaults
        }
        return loadWithPrefix(context, p, fallback = defaults)
    }

    fun saveForWidget(context: Context, appWidgetId: Int, config: ClockWidgetConfig) {
        saveWithPrefix(context, prefix(appWidgetId), config)
    }

    fun deleteForWidget(context: Context, appWidgetId: Int) {
        val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        val p = prefix(appWidgetId)
        prefs.edit()
            .remove("${p}palette")
            .remove("${p}custom_hex")
            .remove("${p}bg")
            .remove("${p}bg_opacity")
            .remove("${p}text_scale")
            .remove("${p}seconds")
            .remove("${p}seconds_style")
            .remove("${p}layout_mode")
            .remove("${p}pulse_colons")
            .remove("${p}24h")
            .remove("${p}date")
            .remove("${p}weather")
            .remove("${p}bluetooth")
            .remove("${p}alarm")
            .remove("${p}prayer")
            .remove("${p}chime")
            .remove("${p}chime_quiet")
            .remove("${p}tap")
            .apply()
    }

    private fun loadWithPrefix(
        context: Context,
        p: String,
        fallback: ClockWidgetConfig
    ): ClockWidgetConfig {
        val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

        // Migrate legacy background style ("solid" / "glass" / "transparent") smoothly
        val bgOpacity = if (prefs.contains("${p}bg_opacity")) {
            prefs.getInt("${p}bg_opacity", fallback.bgOpacity).coerceIn(0, 100)
        } else if (prefs.contains("${p}bg")) {
            when (prefs.getString("${p}bg", "solid")) {
                "transparent" -> 0
                "glass" -> 72
                else -> 100
            }
        } else {
            fallback.bgOpacity
        }

        // Migrate legacy boolean "seconds" smoothly
        val secondsStyle = if (prefs.contains("${p}seconds_style")) {
            SecondsStyle.fromKey(prefs.getString("${p}seconds_style", fallback.secondsStyle.key))
        } else if (prefs.contains("${p}seconds")) {
            if (prefs.getBoolean("${p}seconds", true)) SecondsStyle.NORMAL else SecondsStyle.HIDDEN
        } else {
            fallback.secondsStyle
        }

        return ClockWidgetConfig(
            palette = ThemePalette.fromKey(prefs.getString("${p}palette", fallback.palette.key)),
            customHex = prefs.getString("${p}custom_hex", fallback.customHex) ?: fallback.customHex,
            bgOpacity = bgOpacity,
            textScale = prefs.getInt("${p}text_scale", fallback.textScale).coerceIn(70, 100),
            secondsStyle = secondsStyle,
            layoutMode = ClockLayoutMode.fromKey(prefs.getString("${p}layout_mode", fallback.layoutMode.key)),
            pulseColons = prefs.getBoolean("${p}pulse_colons", fallback.pulseColons),
            use24Hour = prefs.getBoolean("${p}24h", fallback.use24Hour),
            showDate = prefs.getBoolean("${p}date", fallback.showDate),
            showWeather = prefs.getBoolean("${p}weather", fallback.showWeather),
            showBluetooth = prefs.getBoolean("${p}bluetooth", fallback.showBluetooth),
            showAlarm = prefs.getBoolean("${p}alarm", fallback.showAlarm),
            showPrayer = prefs.getBoolean("${p}prayer", fallback.showPrayer),
            hourlyChime = prefs.getBoolean("${p}chime", fallback.hourlyChime),
            chimeQuietNight = prefs.getBoolean("${p}chime_quiet", fallback.chimeQuietNight),
            tapAction = TapAction.fromKey(prefs.getString("${p}tap", fallback.tapAction.key))
        )
    }

    private fun saveWithPrefix(context: Context, p: String, config: ClockWidgetConfig) {
        val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        prefs.edit()
            .putString("${p}palette", config.palette.key)
            .putString("${p}custom_hex", config.customHex)
            .putInt("${p}bg_opacity", config.bgOpacity.coerceIn(0, 100))
            .putInt("${p}text_scale", config.textScale.coerceIn(70, 100))
            .putString("${p}seconds_style", config.secondsStyle.key)
            .putString("${p}layout_mode", config.layoutMode.key)
            .putBoolean("${p}pulse_colons", config.pulseColons)
            .putBoolean("${p}24h", config.use24Hour)
            .putBoolean("${p}date", config.showDate)
            .putBoolean("${p}weather", config.showWeather)
            .putBoolean("${p}bluetooth", config.showBluetooth)
            .putBoolean("${p}alarm", config.showAlarm)
            .putBoolean("${p}prayer", config.showPrayer)
            .putBoolean("${p}chime", config.hourlyChime)
            .putBoolean("${p}chime_quiet", config.chimeQuietNight)
            .putString("${p}tap", config.tapAction.key)
            .apply()
    }
}
