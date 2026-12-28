package com.pixeldeck.clockwidget

import android.content.Context

data class CounterConfig(
    val title: String = "Objectif",
    val count: Int = 3,
    val target: Int = 8,
    val step: Int = 1
)

object CounterPrefs {
    private const val PREFS_NAME = "pixel_clock_counter_prefs"
    private const val DEFAULT_PREFIX = "default_"

    private fun prefix(appWidgetId: Int): String =
        if (appWidgetId <= 0) DEFAULT_PREFIX else "counter_${appWidgetId}_"

    fun loadDefaults(context: Context): CounterConfig =
        loadWithPrefix(context, DEFAULT_PREFIX, CounterConfig())

    fun saveDefaults(context: Context, cfg: CounterConfig) {
        saveWithPrefix(context, DEFAULT_PREFIX, cfg)
    }

    fun loadForWidget(context: Context, appWidgetId: Int): CounterConfig {
        val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        val p = prefix(appWidgetId)
        val def = loadDefaults(context)
        if (!prefs.contains("${p}title")) return def
        return loadWithPrefix(context, p, def)
    }

    fun saveForWidget(context: Context, appWidgetId: Int, cfg: CounterConfig) {
        saveWithPrefix(context, prefix(appWidgetId), cfg)
    }

    fun increment(context: Context, appWidgetId: Int, deltaSign: Int): CounterConfig {
        val cur = loadForWidget(context, appWidgetId)
        val nextCount = (cur.count + deltaSign * cur.step.coerceAtLeast(1)).coerceAtLeast(0)
        val updated = cur.copy(count = nextCount)
        saveForWidget(context, appWidgetId, updated)
        return updated
    }

    fun reset(context: Context, appWidgetId: Int): CounterConfig {
        val cur = loadForWidget(context, appWidgetId)
        val updated = cur.copy(count = 0)
        saveForWidget(context, appWidgetId, updated)
        return updated
    }

    fun deleteForWidget(context: Context, appWidgetId: Int) {
        val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        val p = prefix(appWidgetId)
        prefs.edit()
            .remove("${p}title")
            .remove("${p}count")
            .remove("${p}target")
            .remove("${p}step")
            .apply()
    }

    private fun loadWithPrefix(context: Context, p: String, fallback: CounterConfig): CounterConfig {
        val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        return CounterConfig(
            title = prefs.getString("${p}title", fallback.title) ?: fallback.title,
            count = prefs.getInt("${p}count", fallback.count).coerceAtLeast(0),
            target = prefs.getInt("${p}target", fallback.target).coerceAtLeast(0),
            step = prefs.getInt("${p}step", fallback.step).coerceAtLeast(1)
        )
    }

    private fun saveWithPrefix(context: Context, p: String, cfg: CounterConfig) {
        val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        prefs.edit()
            .putString("${p}title", cfg.title.ifBlank { "Objectif" })
            .putInt("${p}count", cfg.count.coerceAtLeast(0))
            .putInt("${p}target", cfg.target.coerceAtLeast(0))
            .putInt("${p}step", cfg.step.coerceAtLeast(1))
            .apply()
    }
}
