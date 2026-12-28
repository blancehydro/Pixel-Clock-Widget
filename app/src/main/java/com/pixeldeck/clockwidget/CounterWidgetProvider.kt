package com.pixeldeck.clockwidget

import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.widget.RemoteViews

class CounterWidgetProvider : AppWidgetProvider() {

    override fun onUpdate(context: Context, appWidgetManager: AppWidgetManager, appWidgetIds: IntArray) {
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

    override fun onDeleted(context: Context, appWidgetIds: IntArray) {
        super.onDeleted(context, appWidgetIds)
        for (id in appWidgetIds) {
            CounterPrefs.deleteForWidget(context, id)
        }
    }

    override fun onReceive(context: Context, intent: Intent) {
        super.onReceive(context, intent)
        val widgetId = intent.getIntExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, AppWidgetManager.INVALID_APPWIDGET_ID)
        when (intent.action) {
            ACTION_MINUS -> {
                if (widgetId != AppWidgetManager.INVALID_APPWIDGET_ID) {
                    CounterPrefs.increment(context, widgetId, -1)
                    updateWidget(context, AppWidgetManager.getInstance(context), widgetId)
                }
            }
            ACTION_PLUS -> {
                if (widgetId != AppWidgetManager.INVALID_APPWIDGET_ID) {
                    CounterPrefs.increment(context, widgetId, +1)
                    updateWidget(context, AppWidgetManager.getInstance(context), widgetId)
                }
            }
            Intent.ACTION_BOOT_COMPLETED,
            Intent.ACTION_MY_PACKAGE_REPLACED -> updateAllWidgets(context)
        }
    }

    companion object {
        const val ACTION_MINUS = "com.pixeldeck.clockwidget.ACTION_COUNTER_MINUS"
        const val ACTION_PLUS = "com.pixeldeck.clockwidget.ACTION_COUNTER_PLUS"

        fun updateAllWidgets(context: Context) {
            val manager = AppWidgetManager.getInstance(context)
            val ids = manager.getAppWidgetIds(ComponentName(context, CounterWidgetProvider::class.java))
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
            val counter = CounterPrefs.loadForWidget(context, appWidgetId)

            val options = optionsOverride ?: appWidgetManager.getAppWidgetOptions(appWidgetId)
            val (wDp, hDp) = WeatherForecastWidgetProvider.resolveSizeDp(context, options, 220, 140)

            val bmp = PackWidgetRenderer.renderCounter(context, config, counter, wDp, hDp)
            val views = RemoteViews(context.packageName, R.layout.widget_pack_counter)
            views.setImageViewBitmap(R.id.pack_image, bmp)

            val minusIntent = Intent(context, CounterWidgetProvider::class.java).apply {
                action = ACTION_MINUS
                putExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, appWidgetId)
            }
            val plusIntent = Intent(context, CounterWidgetProvider::class.java).apply {
                action = ACTION_PLUS
                putExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, appWidgetId)
            }
            val editIntent = Intent(context, MainActivity::class.java).apply {
                putExtra(MainActivity.EXTRA_INITIAL_TAB, MainActivity.TAB_COUNTER)
                putExtra(MainActivity.EXTRA_COUNTER_WIDGET_ID, appWidgetId)
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP)
            }

            views.setOnClickPendingIntent(
                R.id.hit_minus,
                PendingIntent.getBroadcast(
                    context,
                    5000 + appWidgetId * 3,
                    minusIntent,
                    PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
                )
            )
            views.setOnClickPendingIntent(
                R.id.hit_plus,
                PendingIntent.getBroadcast(
                    context,
                    5000 + appWidgetId * 3 + 1,
                    plusIntent,
                    PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
                )
            )
            views.setOnClickPendingIntent(
                R.id.hit_center,
                PendingIntent.getActivity(
                    context,
                    5000 + appWidgetId * 3 + 2,
                    editIntent,
                    PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
                )
            )

            appWidgetManager.updateAppWidget(appWidgetId, views)
        }
    }
}
