package com.pixeldeck.clockwidget

import android.app.AlarmManager
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.appwidget.AppWidgetManager
import android.bluetooth.BluetoothDevice
import android.bluetooth.BluetoothHeadset
import android.content.BroadcastReceiver
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.os.PowerManager
import androidx.core.app.NotificationCompat
import androidx.core.content.ContextCompat
import java.util.Date

class ClockTickerService : Service() {

    private val handler = Handler(Looper.getMainLooper())
    private var receiverRegistered = false
    private var lastWakeRefreshMs = 0L

    private val tickRunnable = Runnable {
        if (!hasPlacedClockWidgets()) {
            stopSelf()
            return@Runnable
        }
        val now = Date()
        checkHourlyChime(now)
        if (isScreenInteractive()) {
            PixelClockWidgetProvider.updateAllWidgets(applicationContext, now)
            scheduleNextTick()
        }
    }

    private val systemReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) {
            when (intent.action) {
                Intent.ACTION_SCREEN_OFF -> {
                    handler.removeCallbacks(tickRunnable)
                }
                BluetoothBatteryHelper.ACTION_BATTERY_LEVEL_CHANGED -> {
                    BluetoothBatteryHelper.onBatteryBroadcast(intent)
                    if (isScreenInteractive()) {
                        PixelClockWidgetProvider.updateAllWidgets(applicationContext)
                        BatteryWidgetProvider.updateAllWidgets(applicationContext)
                    }
                }
                BluetoothDevice.ACTION_ACL_CONNECTED -> {
                    BluetoothBatteryHelper.triggerFastPairBatteryScan(applicationContext)
                    if (isScreenInteractive()) {
                        PixelClockWidgetProvider.updateAllWidgets(applicationContext)
                        BatteryWidgetProvider.updateAllWidgets(applicationContext)
                    }
                }
                BluetoothDevice.ACTION_ACL_DISCONNECTED -> {
                    BluetoothBatteryHelper.onDeviceDisconnected(intent)
                    if (isScreenInteractive()) {
                        PixelClockWidgetProvider.updateAllWidgets(applicationContext)
                        BatteryWidgetProvider.updateAllWidgets(applicationContext)
                    }
                }
                BluetoothHeadset.ACTION_VENDOR_SPECIFIC_HEADSET_EVENT -> {
                    if (BluetoothBatteryHelper.onVendorHeadsetEvent(intent) && isScreenInteractive()) {
                        BatteryWidgetProvider.updateAllWidgets(applicationContext)
                        PixelClockWidgetProvider.updateAllWidgets(applicationContext)
                    }
                }
                Intent.ACTION_BATTERY_CHANGED,
                Intent.ACTION_POWER_CONNECTED,
                Intent.ACTION_POWER_DISCONNECTED -> {
                    if (isScreenInteractive()) {
                        BatteryWidgetProvider.updateAllWidgets(applicationContext)
                    }
                }
                AlarmManager.ACTION_NEXT_ALARM_CLOCK_CHANGED -> {
                    if (isScreenInteractive()) {
                        PixelClockWidgetProvider.updateAllWidgets(applicationContext)
                    }
                }
                Intent.ACTION_TIME_TICK -> {
                    if (!hasPlacedClockWidgets()) {
                        stopSelf()
                        return
                    }
                    val now = Date()
                    checkHourlyChime(now)
                    if (isScreenInteractive()) {
                        PixelClockWidgetProvider.updateAllWidgets(applicationContext, now)
                        PrayerTimesWidgetProvider.updateAllWidgets(applicationContext, now)
                        BatteryWidgetProvider.updateIfChanged(applicationContext)
                        scheduleNextTick()
                    }
                }
                PowerManager.ACTION_POWER_SAVE_MODE_CHANGED -> {
                    if (hasPlacedClockWidgets() && isScreenInteractive()) {
                        PixelClockWidgetProvider.updateAllWidgets(applicationContext)
                        scheduleNextTick()
                    }
                }
                Intent.ACTION_SCREEN_ON,
                Intent.ACTION_USER_PRESENT -> {
                    if (!hasPlacedClockWidgets()) {
                        stopSelf()
                        return
                    }
                    val nowMs = System.currentTimeMillis()
                    if (nowMs - lastWakeRefreshMs < 600L) return
                    lastWakeRefreshMs = nowMs
                    val now = Date(nowMs)
                    PixelClockWidgetProvider.updateAllWidgets(applicationContext, now)
                    PrayerTimesWidgetProvider.updateAllWidgets(applicationContext, now)
                    BatteryWidgetProvider.updateIfChanged(applicationContext)
                    scheduleNextTick()
                }
                Intent.ACTION_TIME_CHANGED,
                Intent.ACTION_TIMEZONE_CHANGED,
                Intent.ACTION_LOCALE_CHANGED -> {
                    if (!hasPlacedClockWidgets()) {
                        stopSelf()
                        return
                    }
                    val now = Date()
                    PixelClockWidgetProvider.updateAllWidgets(applicationContext, now)
                    PrayerTimesWidgetProvider.updateAllWidgets(applicationContext, now)
                    BatteryWidgetProvider.updateIfChanged(applicationContext)
                    scheduleNextTick()
                }
            }
        }
    }

    override fun onCreate() {
        super.onCreate()
        ensureForeground()
        registerSystemReceiver()
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        ensureForeground()
        if (!hasPlacedClockWidgets()) {
            stopSelf()
            return START_NOT_STICKY
        }
        PixelClockWidgetProvider.updateAllWidgets(applicationContext)
        scheduleNextTick()
        return START_STICKY
    }

    override fun onDestroy() {
        handler.removeCallbacks(tickRunnable)
        if (receiverRegistered) {
            try {
                unregisterReceiver(systemReceiver)
            } catch (_: IllegalArgumentException) {
            }
            receiverRegistered = false
        }
        super.onDestroy()
    }

    override fun onBind(intent: Intent?): IBinder? = null

    private fun ensureForeground() {
        val channelId = CHANNEL_ID
        val nm = getSystemService(NotificationManager::class.java)
        if (nm.getNotificationChannel(channelId) == null) {
            val channel = NotificationChannel(
                channelId,
                getString(R.string.notif_channel_name),
                NotificationManager.IMPORTANCE_MIN
            ).apply {
                description = getString(R.string.notif_channel_desc)
                setShowBadge(false)
                enableLights(false)
                enableVibration(false)
                setSound(null, null)
            }
            nm.createNotificationChannel(channel)
        }

        val openAppIntent = PendingIntent.getActivity(
            this,
            0,
            Intent(this, MainActivity::class.java).apply {
                flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP
            },
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val notification: Notification = NotificationCompat.Builder(this, channelId)
            .setSmallIcon(R.drawable.ic_notif_clock)
            .setContentTitle(getString(R.string.app_name))
            .setContentText(getString(R.string.notif_running))
            .setOngoing(true)
            .setSilent(true)
            .setPriority(NotificationCompat.PRIORITY_MIN)
            .setCategory(NotificationCompat.CATEGORY_SERVICE)
            .setContentIntent(openAppIntent)
            .build()

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            startForeground(
                NOTIFICATION_ID,
                notification,
                ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE
            )
        } else {
            startForeground(NOTIFICATION_ID, notification)
        }
    }

    private fun registerSystemReceiver() {
        if (receiverRegistered) return
        val filter = IntentFilter().apply {
            addAction(Intent.ACTION_SCREEN_ON)
            addAction(Intent.ACTION_SCREEN_OFF)
            addAction(Intent.ACTION_USER_PRESENT)
            addAction(Intent.ACTION_TIME_TICK)
            addAction(Intent.ACTION_TIME_CHANGED)
            addAction(Intent.ACTION_TIMEZONE_CHANGED)
            addAction(Intent.ACTION_LOCALE_CHANGED)
            addAction(Intent.ACTION_POWER_CONNECTED)
            addAction(Intent.ACTION_POWER_DISCONNECTED)
            addAction(PowerManager.ACTION_POWER_SAVE_MODE_CHANGED)
            addAction(AlarmManager.ACTION_NEXT_ALARM_CLOCK_CHANGED)
            addAction(BluetoothDevice.ACTION_ACL_CONNECTED)
            addAction(BluetoothDevice.ACTION_ACL_DISCONNECTED)
            addAction(BluetoothBatteryHelper.ACTION_BATTERY_LEVEL_CHANGED)
            addAction(BluetoothHeadset.ACTION_VENDOR_SPECIFIC_HEADSET_EVENT)
        }
        ContextCompat.registerReceiver(
            this,
            systemReceiver,
            filter,
            ContextCompat.RECEIVER_EXPORTED
        )
        receiverRegistered = true
    }

    private fun isScreenInteractive(): Boolean {
        val pm = getSystemService(PowerManager::class.java)
        return pm?.isInteractive ?: true
    }

    private fun hasPlacedClockWidgets(): Boolean = getPlacedClockWidgetIds().isNotEmpty()

    private fun getPlacedClockWidgetIds(): IntArray {
        val manager = AppWidgetManager.getInstance(applicationContext)
        val component = ComponentName(applicationContext, PixelClockWidgetProvider::class.java)
        return manager.getAppWidgetIds(component)
    }

    private fun anyWidgetNeedsPerSecondTick(): Boolean {
        if (ClockBitmapRenderer.isPowerSaveActive(applicationContext)) return false
        for (id in getPlacedClockWidgetIds()) {
            if (WidgetPrefs.loadForWidget(applicationContext, id).needsPerSecondTick) {
                return true
            }
        }
        return false
    }

    private fun checkHourlyChime(now: Date) {
        for (id in getPlacedClockWidgetIds()) {
            val cfg = WidgetPrefs.loadForWidget(applicationContext, id)
            if (cfg.hourlyChime) {
                HourlyChimePlayer.checkAndPlayHourlyChime(applicationContext, cfg.chimeQuietNight, now)
                return
            }
        }
    }

    private fun scheduleNextTick() {
        handler.removeCallbacks(tickRunnable)
        if (!isScreenInteractive()) return
        val now = System.currentTimeMillis()
        val delayMs = if (anyWidgetNeedsPerSecondTick()) {
            (1000L - (now % 1000L)).coerceAtLeast(16L)
        } else {
            (60_000L - (now % 60_000L)).coerceAtLeast(50L)
        }
        handler.postDelayed(tickRunnable, delayMs)
    }

    companion object {
        private const val CHANNEL_ID = "pixel_clock_live_ticker"
        private const val NOTIFICATION_ID = 1311

        fun ensureRunning(context: Context) {
            val appCtx = context.applicationContext
            val manager = AppWidgetManager.getInstance(appCtx)
            val ids = manager.getAppWidgetIds(
                ComponentName(appCtx, PixelClockWidgetProvider::class.java)
            )
            if (ids.isEmpty()) {
                stop(appCtx)
                return
            }
            val intent = Intent(appCtx, ClockTickerService::class.java)
            try {
                ContextCompat.startForegroundService(appCtx, intent)
            } catch (_: Exception) {
            }
        }

        fun stop(context: Context) {
            try {
                context.applicationContext.stopService(
                    Intent(context.applicationContext, ClockTickerService::class.java)
                )
            } catch (_: Exception) {
            }
        }
    }
}
