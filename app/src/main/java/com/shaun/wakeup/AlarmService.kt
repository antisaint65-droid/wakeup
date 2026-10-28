package com.shaun.wakeup

import android.app.Notification
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.IBinder
import android.os.PowerManager
import androidx.core.app.NotificationCompat
import androidx.core.app.ServiceCompat

class AlarmService : Service() {
    companion object {
        const val ACTION_STOP = "com.shaun.wakeup.STOP"
        const val ACTION_SNOOZE = "com.shaun.wakeup.SNOOZE"
        const val NOTIF_ID = 42

        var ringingId: Int = -1
            private set
        var player: AlarmPlayer? = null
            private set

        fun stop(c: Context) =
            c.startService(Intent(c, AlarmService::class.java).setAction(ACTION_STOP))

        fun snooze(c: Context) =
            c.startService(Intent(c, AlarmService::class.java).setAction(ACTION_SNOOZE))
    }

    private var wakeLock: PowerManager.WakeLock? = null

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            ACTION_STOP -> {
                finishRinging()
                return START_NOT_STICKY
            }
            ACTION_SNOOZE -> {
                val a = AlarmStore.get(this, ringingId)
                if (a != null && a.snoozeMinutes > 0) AlarmScheduler.snooze(this, a.id, a.snoozeMinutes)
                finishRinging()
                return START_NOT_STICKY
            }
        }

        val id = intent?.getIntExtra(EXTRA_ID, -1) ?: -1
        val a = AlarmStore.get(this, id)
        if (a == null) {
            stopSelf()
            return START_NOT_STICKY
        }

        val type = if (Build.VERSION.SDK_INT >= 29) ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PLAYBACK else 0
        ServiceCompat.startForeground(this, NOTIF_ID, buildNotification(a), type)

        player?.stop()
        ringingId = id

        if (wakeLock == null) {
            wakeLock = getSystemService(PowerManager::class.java)
                .newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "WakeUp:ring")
                .apply { acquire(30 * 60 * 1000L) }
        }

        player = AlarmPlayer(this, a).also { it.start() }

        // Works when the screen is on; the full-screen notification covers the locked case.
        try {
            startActivity(ringIntent(id).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        } catch (_: Exception) {}

        return START_NOT_STICKY
    }

    private fun ringIntent(id: Int) = Intent(this, RingActivity::class.java).putExtra(EXTRA_ID, id)

    private fun buildNotification(a: Alarm): Notification {
        val full = PendingIntent.getActivity(
            this, 1, ringIntent(a.id).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        val title = if (a.label.isNotBlank()) a.label else "Wake up!"
        return NotificationCompat.Builder(this, CHANNEL_RING)
            .setSmallIcon(R.drawable.ic_alarm)
            .setContentTitle(title)
            .setContentText("${formatTime(a.hour, a.minute)} · Tap to turn it off")
            .setCategory(NotificationCompat.CATEGORY_ALARM)
            .setPriority(NotificationCompat.PRIORITY_MAX)
            .setVisibility(NotificationCompat.VISIBILITY_PUBLIC)
            .setOngoing(true)
            .setAutoCancel(false)
            .setContentIntent(full)
            .setFullScreenIntent(full, true)
            .build()
    }

    private fun finishRinging() {
        player?.stop()
        player = null
        ringingId = -1
        wakeLock?.let { if (it.isHeld) it.release() }
        wakeLock = null
        ServiceCompat.stopForeground(this, ServiceCompat.STOP_FOREGROUND_REMOVE)
        // Let the player finish pausing Spotify before the process may be trimmed
        android.os.Handler(mainLooper).postDelayed({ stopSelf() }, 2500)
    }

    override fun onDestroy() {
        player?.stop()
        player = null
        ringingId = -1
        wakeLock?.let { if (it.isHeld) it.release() }
        super.onDestroy()
    }
}
