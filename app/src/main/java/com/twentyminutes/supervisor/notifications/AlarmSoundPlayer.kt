package com.twentyminutes.supervisor.notifications

import android.content.Context
import android.media.AudioAttributes
import android.media.Ringtone
import android.media.RingtoneManager
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.provider.Settings

/**
 * Notification channels are forced back onto the notification audio stream on
 * some OEM builds. Playing the default alarm tone directly keeps the cue on the
 * alarm stream, independently from a silenced notification volume.
 */
class AlarmSoundPlayer(context: Context) {
    private val appContext = context.applicationContext
    private val handler = Handler(Looper.getMainLooper())
    private var ringtone: Ringtone? = null
    private val stopRunnable = Runnable { stop() }

    fun play() {
        stop()
        val uri = RingtoneManager.getDefaultUri(RingtoneManager.TYPE_ALARM)
            ?: Settings.System.DEFAULT_ALARM_ALERT_URI
        val next = runCatching { RingtoneManager.getRingtone(appContext, uri) }.getOrNull() ?: return
        next.audioAttributes = AudioAttributes.Builder()
            .setUsage(AudioAttributes.USAGE_ALARM)
            .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
            .build()
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            next.volume = 1f
            next.isLooping = false
        }
        runCatching { next.play() }.onSuccess {
            ringtone = next
            handler.postDelayed(stopRunnable, PLAY_DURATION_MILLIS)
        }.onFailure { next.stop() }
    }

    fun stop() {
        handler.removeCallbacks(stopRunnable)
        ringtone?.let { runCatching { it.stop() } }
        ringtone = null
    }

    companion object {
        private const val PLAY_DURATION_MILLIS = 6_000L
    }
}
