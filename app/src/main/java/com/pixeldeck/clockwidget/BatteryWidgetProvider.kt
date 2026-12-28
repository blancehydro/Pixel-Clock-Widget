package com.pixeldeck.clockwidget

import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.widget.RemoteViews

class BatteryWidgetProvider : AppWidgetProvider() {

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

    override fun onReceive(context: Context, intent: Intent) {
        super.onReceive(context, intent)
        when (intent.action) {
            Intent.ACTION_POWER_CONNECTED,
            Intent.ACTION_POWER_DISCONNECTED,
            Intent.ACTION_BOOT_COMPLETED,
            Intent.ACTION_MY_PACKAGE_REPLACED -> updateAllWidgets(context)
        }
    }

    companion object {
        @Volatile
        private var lastRenderedSignature: String? = null

        fun updateIfChanged(context: Context) {
            val manager = AppWidgetManager.getInstance(context)
            val ids = manager.getAppWidgetIds(ComponentName(context, BatteryWidgetProvider::class.java))
            if (ids.isEmpty()) return
            val phone = PhoneBatteryHelper.getPhoneBattery(context)
            val bt = BluetoothBatteryHelper.getConnectedDeviceBattery(context)
            val sig = "${phone.percent}:${phone.isCharging}:${bt?.name}:${bt?.batteryPercent}:${bt?.details?.summaryLine()}"
            if (sig == lastRenderedSignature) return
            lastRenderedSignature = sig
            for (id in ids) {
                updateWidget(context, manager, id)
            }
        }

        fun updateAllWidgets(context: Context) {
            lastRenderedSignature = null
            val manager = AppWidgetManager.getInstance(context)
            val ids = manager.getAppWidgetIds(ComponentName(context, BatteryWidgetProvider::class.java))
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
            val phone = PhoneBatteryHelper.getPhoneBattery(context)
            val bt = BluetoothBatteryHelper.getConnectedDeviceBattery(context)

            val options = optionsOverride ?: appWidgetManager.getAppWidgetOptions(appWidgetId)
            val (wDp, hDp) = WeatherForecastWidgetProvider.resolveSizeDp(context, options, 320, 156)

            val bmp = PackWidgetRenderer.renderBattery(context, config, phone, bt, wDp, hDp)
            val views = RemoteViews(context.packageName, R.layout.widget_pack_image)
            views.setImageViewBitmap(R.id.pack_image, bmp)

            val batterySettings = Intent(Intent.ACTION_POWER_USAGE_SUMMARY).apply {
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            val launch = if (batterySettings.resolveActivity(context.packageManager) != null) {
                batterySettings
            } else {
                Intent(context, MainActivity::class.java).apply {
                    putExtra(MainActivity.EXTRA_INITIAL_TAB, MainActivity.TAB_BATTERY)
                    addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP)
                }
            }
            val pi = PendingIntent.getActivity(
                context,
                3000 + appWidgetId,
                launch,
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
            )
            views.setOnClickPendingIntent(android.R.id.background, pi)
            appWidgetManager.updateAppWidget(appWidgetId, views)
        }
    }
}
