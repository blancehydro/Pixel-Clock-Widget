package com.pixeldeck.clockwidget

import android.content.Context
import android.media.AudioAttributes
import android.media.AudioManager
import android.media.MediaPlayer
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale

object HourlyChimePlayer {

    private const val PREFS_NAME = "pixel_clock_chime_prefs"
    private const val KEY_LAST_HOUR = "last_chimed_hour"

    fun checkAndPlayHourlyChime(context: Context, quietNight: Boolean, now: Date = Date()) {
        val cal = Calendar.getInstance().apply { time = now }
        val minute = cal.get(Calendar.MINUTE)
        val second = cal.get(Calendar.SECOND)
        if (minute != 0 || second > 3) return

        val hour = cal.get(Calendar.HOUR_OF_DAY)
        if (quietNight && (hour >= 22 || hour < 8)) return

        val hourKey = SimpleDateFormat("yyyy-MM-dd-HH", Locale.US).format(now)
        val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        if (prefs.getString(KEY_LAST_HOUR, null) == hourKey) return

        val am = context.getSystemService(AudioManager::class.java)
        if (am != null && am.ringerMode != AudioManager.RINGER_MODE_NORMAL) {
            // Respect silent / vibrate mode and mark hour as handled
            prefs.edit().putString(KEY_LAST_HOUR, hourKey).apply()
            return
        }

        prefs.edit().putString(KEY_LAST_HOUR, hourKey).apply()
        playChime(context, AudioAttributes.USAGE_NOTIFICATION)
    }

    fun playTestChime(context: Context) {
        playChime(context, AudioAttributes.USAGE_MEDIA)
    }

    private fun playChime(context: Context, usage: Int) {
        try {
            val afd = context.resources.openRawResourceFd(R.raw.pixel_chime) ?: return
            val player = MediaPlayer()
            player.setAudioAttributes(
                AudioAttributes.Builder()
                    .setUsage(usage)
                    .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
                    .build()
            )
            player.setDataSource(afd.fileDescriptor, afd.startOffset, afd.length)
            afd.close()
            player.setOnPreparedListener { it.start() }
            player.setOnCompletionListener { it.release() }
            player.setOnErrorListener { mp, _, _ ->
                mp.release()
                true
            }
            player.prepareAsync()
        } catch (_: Exception) {
        }
    }
}
