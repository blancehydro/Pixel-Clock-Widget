package com.pixeldeck.clockwidget

import android.app.AlarmManager
import android.content.Context
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

object NextAlarmHelper {

    fun getNextAlarmLabel(context: Context, use24Hour: Boolean): String? {
        val am = context.getSystemService(AlarmManager::class.java) ?: return null
        val info = try {
            am.nextAlarmClock
        } catch (_: Exception) {
            null
        } ?: return null

        val triggerMs = info.triggerTime
        if (triggerMs <= System.currentTimeMillis()) return null

        val pattern = if (use24Hour) "HH:mm" else "hh:mm"
        return SimpleDateFormat(pattern, Locale.getDefault()).format(Date(triggerMs))
    }
}
