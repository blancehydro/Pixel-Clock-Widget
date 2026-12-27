package com.pixeldeck.clockwidget

import android.app.AlarmManager
import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.provider.AlarmClock
import android.view.View
import android.widget.RemoteViews
import android.widget.Toast
import java.util.Date

class PixelClockWidgetProvider : AppWidgetProvider() {

    override fun onEnabled(context: Context) {
        super.onEnabled(context)
        ClockTickerService.ensureRunning(context)
    }

    override fun onDisabled(context: Context) {
        super.onDisabled(context)
        ClockTickerService.stop(context)
    }

    override fun onUpdate(
        context: Context,
        appWidgetManager: AppWidgetManager,
        appWidgetIds: IntArray
    ) {
        val now = Date()
        for (appWidgetId in appWidgetIds) {
            updateWidget(context, appWidgetManager, appWidgetId, now)
        }
        ClockTickerService.ensureRunning(context)
    }

    override fun onAppWidgetOptionsChanged(
        context: Context,
        appWidgetManager: AppWidgetManager,
        appWidgetId: Int,
        newOptions: Bundle
    ) {
        super.onAppWidgetOptionsChanged(context, appWidgetManager, appWidgetId, newOptions)
        updateWidget(context, appWidgetManager, appWidgetId, Date(), newOptions)
        ClockTickerService.ensureRunning(context)
    }

    override fun onReceive(context: Context, intent: Intent) {
        super.onReceive(context, intent)
        when (intent.action) {
            ACTION_GLANCE_TAP -> {
                handleGlanceTap(context)
            }
            Intent.ACTION_BOOT_COMPLETED,
            Intent.ACTION_MY_PACKAGE_REPLACED,
            Intent.ACTION_TIME_CHANGED,
            Intent.ACTION_TIMEZONE_CHANGED,
            Intent.ACTION_LOCALE_CHANGED,
            AlarmManager.ACTION_NEXT_ALARM_CLOCK_CHANGED -> {
                updateAllWidgets(context)
                ClockTickerService.ensureRunning(context)
            }
        }
    }

    override fun onDeleted(context: Context, appWidgetIds: IntArray) {
        super.onDeleted(context, appWidgetIds)
        for (appWidgetId in appWidgetIds) {
            WidgetPrefs.deleteForWidget(context, appWidgetId)
        }
    }

    private fun handleGlanceTap(context: Context) {
        WeatherRepository.refreshIfStale(context, force = true) { data ->
            if (data != null) {
                Toast.makeText(
                    context,
                    "${data.city} · ${data.tempC}°C (${data.labelFr()})",
                    Toast.LENGTH_SHORT
                ).show()
            }
        }
        PrayerRepository.refreshIfStale(context, force = true)
        updateAllWidgets(context)
        ClockTickerService.ensureRunning(context)

        // Open Pixel Weather app directly if installed
        val weatherIntent = context.packageManager.getLaunchIntentForPackage("com.google.android.apps.weather")
        if (weatherIntent != null) {
            weatherIntent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            try {
                context.startActivity(weatherIntent)
            } catch (_: Exception) {
            }
        }
    }

    companion object {
        const val ACTION_GLANCE_TAP = "com.pixeldeck.clockwidget.ACTION_GLANCE_TAP"

        fun updateAllWidgets(context: Context, now: Date = Date()) {
            val manager = AppWidgetManager.getInstance(context)
            val component = ComponentName(context, PixelClockWidgetProvider::class.java)
            val ids = manager.getAppWidgetIds(component)
            for (id in ids) {
                updateWidget(context, manager, id, now)
            }
        }

        fun updateWidget(
            context: Context,
            appWidgetManager: AppWidgetManager,
            appWidgetId: Int,
            now: Date = Date(),
            optionsOverride: Bundle? = null
        ) {
            val config = WidgetPrefs.loadForWidget(context, appWidgetId)

            if (config.showWeather) {
                WeatherRepository.refreshIfStale(context)
            }
            if (config.showPrayer) {
                PrayerRepository.refreshIfStale(context)
            }

            val options = optionsOverride ?: appWidgetManager.getAppWidgetOptions(appWidgetId)
            val minW = options.getInt(AppWidgetManager.OPTION_APPWIDGET_MIN_WIDTH, 320)
            val maxW = options.getInt(AppWidgetManager.OPTION_APPWIDGET_MAX_WIDTH, minW)
            val minH = options.getInt(AppWidgetManager.OPTION_APPWIDGET_MIN_HEIGHT, 96)
            val maxH = options.getInt(AppWidgetManager.OPTION_APPWIDGET_MAX_HEIGHT, minH)

            val isLandscape = context.resources.configuration.orientation ==
                android.content.res.Configuration.ORIENTATION_LANDSCAPE
            val widthDp = if (isLandscape) maxW else minW
            val heightDp = if (isLandscape) minH else maxH

            val safeWidthDp = if (widthDp > 40) widthDp else 320
            val safeHeightDp = if (heightDp > 30) heightDp else 104

            val rendered = ClockBitmapRenderer.render(
                context = context,
                config = config,
                widthDp = safeWidthDp,
                heightDp = safeHeightDp,
                now = now
            )

            // Full updateAppWidget (never partiallyUpdateAppWidget with bitmaps)
            val views = RemoteViews(context.packageName, R.layout.widget_pixel_clock)
            views.setImageViewBitmap(R.id.clock_image, rendered.bitmap)

            val clockClickIntent = buildClockClickPendingIntent(context, appWidgetId, config.tapAction)
            views.setOnClickPendingIntent(R.id.hit_clock, clockClickIntent)
            views.setOnClickPendingIntent(android.R.id.background, clockClickIntent)

            if (rendered.hasGlanceRow) {
                views.setViewVisibility(R.id.hit_glance, View.VISIBLE)
                views.setOnClickPendingIntent(R.id.hit_glance, buildGlanceClickPendingIntent(context, appWidgetId))
            } else {
                views.setViewVisibility(R.id.hit_glance, View.GONE)
            }

            appWidgetManager.updateAppWidget(appWidgetId, views)
        }

        private fun buildGlanceClickPendingIntent(context: Context, appWidgetId: Int): PendingIntent {
            val intent = Intent(context, PixelClockWidgetProvider::class.java).apply {
                action = ACTION_GLANCE_TAP
                putExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, appWidgetId)
            }
            return PendingIntent.getBroadcast(
                context,
                appWidgetId * 10 + 9,
                intent,
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
            )
        }

        private fun buildClockClickPendingIntent(
            context: Context,
            appWidgetId: Int,
            tapAction: TapAction
        ): PendingIntent {
            val launchIntent = when (tapAction) {
                TapAction.OPEN_CLOCK -> resolveClockAppIntent(context)
                TapAction.OPEN_SETTINGS -> Intent(context, MainActivity::class.java).apply {
                    putExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, appWidgetId)
                    flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP
                }
            }

            return PendingIntent.getActivity(
                context,
                appWidgetId * 10 + tapAction.ordinal,
                launchIntent,
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
            )
        }

        private fun resolveClockAppIntent(context: Context): Intent {
            val pm = context.packageManager
            val knownClockPackages = listOf(
                "com.google.android.deskclock",
                "com.sec.android.app.clockpackage",
                "com.android.deskclock",
                "com.oneplus.deskclock",
                "com.miui.clock",
                "com.coloros.alarmclock",
                "com.nothing.clock"
            )
            for (pkg in knownClockPackages) {
                val intent = pm.getLaunchIntentForPackage(pkg)
                if (intent != null) {
                    intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                    return intent
                }
            }

            val showAlarms = Intent(AlarmClock.ACTION_SHOW_ALARMS).apply {
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            if (showAlarms.resolveActivity(pm) != null) {
                return showAlarms
            }

            return Intent(context, MainActivity::class.java).apply {
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP)
            }
        }
    }
}
