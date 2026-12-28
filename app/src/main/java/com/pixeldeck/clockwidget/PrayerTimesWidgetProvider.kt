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
import java.util.Date

class PrayerTimesWidgetProvider : AppWidgetProvider() {

    override fun onUpdate(context: Context, appWidgetManager: AppWidgetManager, appWidgetIds: IntArray) {
        PrayerRepository.refreshIfStale(context)
        val now = Date()
        for (id in appWidgetIds) {
            updateWidget(context, appWidgetManager, id, now)
        }
    }

    override fun onAppWidgetOptionsChanged(
        context: Context,
        appWidgetManager: AppWidgetManager,
        appWidgetId: Int,
        newOptions: Bundle
    ) {
        super.onAppWidgetOptionsChanged(context, appWidgetManager, appWidgetId, newOptions)
        updateWidget(context, appWidgetManager, appWidgetId, Date(), newOptions)
    }

    override fun onReceive(context: Context, intent: Intent) {
        super.onReceive(context, intent)
        when (intent.action) {
            ACTION_REFRESH -> {
                PrayerRepository.refreshIfStale(context, force = true) {
                    val next = PrayerRepository.getCachedSchedule(context)?.nextPrayerInfo()
                    if (next != null) {
                        Toast.makeText(
                            context,
                            "${next.next.name} à ${next.next.time} (${next.countdown})",
                            Toast.LENGTH_SHORT
                        ).show()
                    }
                }
                updateAllWidgets(context)
            }
            Intent.ACTION_BOOT_COMPLETED,
            Intent.ACTION_MY_PACKAGE_REPLACED,
            Intent.ACTION_TIME_CHANGED,
            Intent.ACTION_TIMEZONE_CHANGED -> {
                PrayerRepository.refreshIfStale(context)
                updateAllWidgets(context)
            }
        }
    }

    companion object {
        const val ACTION_REFRESH = "com.pixeldeck.clockwidget.ACTION_PRAYER_WIDGET_TAP"

        fun updateAllWidgets(context: Context, now: Date = Date()) {
            val manager = AppWidgetManager.getInstance(context)
            val ids = manager.getAppWidgetIds(ComponentName(context, PrayerTimesWidgetProvider::class.java))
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
            val config = WidgetPrefs.loadDefaults(context)
            val schedule = PrayerRepository.getCachedSchedule(context)
                ?: PrayerSchedule.samplePreview(WeatherRepository.getLocation(context).city)

            val options = optionsOverride ?: appWidgetManager.getAppWidgetOptions(appWidgetId)
            val (wDp, hDp) = WeatherForecastWidgetProvider.resolveSizeDp(context, options, 320, 145)

            val bmp = PackWidgetRenderer.renderPrayerTimes(context, config, schedule, wDp, hDp, now)
            val views = RemoteViews(context.packageName, R.layout.widget_pack_image)
            views.setImageViewBitmap(R.id.pack_image, bmp)

            val tapIntent = Intent(context, PrayerTimesWidgetProvider::class.java).apply {
                action = ACTION_REFRESH
            }
            val pi = PendingIntent.getBroadcast(
                context,
                4000 + appWidgetId,
                tapIntent,
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
            )
            views.setOnClickPendingIntent(android.R.id.background, pi)
            appWidgetManager.updateAppWidget(appWidgetId, views)
        }
    }
}
