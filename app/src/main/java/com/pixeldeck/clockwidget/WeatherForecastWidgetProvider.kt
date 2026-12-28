package com.pixeldeck.clockwidget

import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.widget.RemoteViews
import android.widget.Toast

class WeatherForecastWidgetProvider : AppWidgetProvider() {

    override fun onUpdate(context: Context, appWidgetManager: AppWidgetManager, appWidgetIds: IntArray) {
        WeatherRepository.refreshIfStale(context)
        for (id in appWidgetIds) {
            updateWidget(context, appWidgetManager, id)
        }
    }

    override fun onAppWidgetOptionsChanged(
        context: Context,
        appWidgetManager: AppWidgetManager,
        appWidgetId: Int,
        newOptions: Bundle
    ) {
        super.onAppWidgetOptionsChanged(context, appWidgetManager, appWidgetId, newOptions)
        updateWidget(context, appWidgetManager, appWidgetId, newOptions)
    }

    override fun onReceive(context: Context, intent: Intent) {
        super.onReceive(context, intent)
        when (intent.action) {
            ACTION_REFRESH -> {
                WeatherRepository.refreshIfStale(context, force = true) { data ->
                    if (data != null) {
                        Toast.makeText(
                            context,
                            "${data.city} · ${data.tempC}°C (${data.labelFr()})",
                            Toast.LENGTH_SHORT
                        ).show()
                    }
                }
                val weatherApp = context.packageManager.getLaunchIntentForPackage("com.google.android.apps.weather")
                if (weatherApp != null) {
                    weatherApp.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                    try {
                        context.startActivity(weatherApp)
                    } catch (_: Exception) {
                    }
                }
            }
            Intent.ACTION_BOOT_COMPLETED,
            Intent.ACTION_MY_PACKAGE_REPLACED,
            Intent.ACTION_LOCALE_CHANGED -> {
                WeatherRepository.refreshIfStale(context)
                updateAllWidgets(context)
            }
        }
    }

    companion object {
        const val ACTION_REFRESH = "com.pixeldeck.clockwidget.ACTION_WEATHER_WIDGET_TAP"

        fun updateAllWidgets(context: Context) {
            val manager = AppWidgetManager.getInstance(context)
            val ids = manager.getAppWidgetIds(ComponentName(context, WeatherForecastWidgetProvider::class.java))
            for (id in ids) {
                updateWidget(context, manager, id)
            }
        }

        fun updateWidget(
            context: Context,
            appWidgetManager: AppWidgetManager,
            appWidgetId: Int,
            optionsOverride: Bundle? = null
        ) {
            val config = WidgetPrefs.loadDefaults(context)
            val weather = WeatherRepository.getCachedWeather(context)
                ?: WeatherData.samplePreview(WeatherRepository.getLocation(context).city)

            val options = optionsOverride ?: appWidgetManager.getAppWidgetOptions(appWidgetId)
            val (wDp, hDp) = resolveSizeDp(context, options, 320, 170)

            val bmp = PackWidgetRenderer.renderWeather5Day(context, config, weather, wDp, hDp)
            val views = RemoteViews(context.packageName, R.layout.widget_pack_image)
            views.setImageViewBitmap(R.id.pack_image, bmp)

            val tapIntent = Intent(context, WeatherForecastWidgetProvider::class.java).apply {
                action = ACTION_REFRESH
            }
            val pi = PendingIntent.getBroadcast(
                context,
                2000 + appWidgetId,
                tapIntent,
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
            )
            views.setOnClickPendingIntent(android.R.id.background, pi)
            appWidgetManager.updateAppWidget(appWidgetId, views)
        }

        internal fun resolveSizeDp(
            context: Context,
            options: Bundle,
            defaultW: Int,
            defaultH: Int
        ): Pair<Int, Int> {
            val minW = options.getInt(AppWidgetManager.OPTION_APPWIDGET_MIN_WIDTH, defaultW)
            val maxW = options.getInt(AppWidgetManager.OPTION_APPWIDGET_MAX_WIDTH, minW)
            val minH = options.getInt(AppWidgetManager.OPTION_APPWIDGET_MIN_HEIGHT, defaultH)
            val maxH = options.getInt(AppWidgetManager.OPTION_APPWIDGET_MAX_HEIGHT, minH)
            val isLand = context.resources.configuration.orientation ==
                android.content.res.Configuration.ORIENTATION_LANDSCAPE
            val w = if (isLand) maxW else minW
            val h = if (isLand) minH else maxH
            return (if (w > 40) w else defaultW) to (if (h > 40) h else defaultH)
        }
    }
}
