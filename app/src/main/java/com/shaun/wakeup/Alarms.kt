package com.shaun.wakeup

import android.app.AlarmManager
import android.app.Application
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.os.Build
import androidx.core.content.ContextCompat
import com.google.gson.Gson
import com.google.gson.reflect.TypeToken
import java.util.Calendar

const val EXTRA_ID = "alarm_id"
const val EXTRA_SNOOZE = "snooze"
const val CHANNEL_RING = "ringing"

enum class MissionType(val title: String) {
    MATH("Math problems"),
    SHAKE("Shake the phone"),
    BARCODE("Scan a barcode/QR"),
    STEPS("Walk steps"),
    PHOTO("Photo of an item")
}

data class Alarm(
    var id: Int = 0,
    var hour: Int = 7,
    var minute: Int = 0,
    var days: MutableList<Int> = mutableListOf(), // Calendar.SUNDAY..SATURDAY; empty = once
    var enabled: Boolean = true,
    var label: String = "",
    var spotifyUri: String? = null,
    var spotifyName: String? = null,
    var shuffle: Boolean = true,
    var volume: Int = 80,
    var rampSeconds: Int = 30,
    var vibrate: Boolean = true,
    var missions: MutableList<MissionType> = mutableListOf(MissionType.MATH),
    var mathDifficulty: Int = 1,
    var mathCount: Int = 3,
    var shakeCount: Int = 30,
    var stepCount: Int = 30,
    var barcodeValue: String? = null,
    var photoLabels: MutableList<String> = mutableListOf(),
    var photoFile: String? = null,
    var snoozeMinutes: Int = 5
) {
    fun daysText(): String {
        if (days.isEmpty()) return "Once"
        if (days.size == 7) return "Every day"
        val wk = listOf(2, 3, 4, 5, 6)
        if (days.toSet() == wk.toSet()) return "Weekdays"
        if (days.toSet() == setOf(1, 7)) return "Weekends"
        val names = mapOf(1 to "Sun", 2 to "Mon", 3 to "Tue", 4 to "Wed", 5 to "Thu", 6 to "Fri", 7 to "Sat")
        return days.sorted().joinToString(" ") { names[it] ?: "" }
    }
}

object AlarmStore {
    private val gson = Gson()
    private fun prefs(c: Context) = c.getSharedPreferences("alarms", Context.MODE_PRIVATE)

    fun all(c: Context): MutableList<Alarm> {
        val json = prefs(c).getString("list", null) ?: return mutableListOf()
        return try {
            val type = object : TypeToken<MutableList<Alarm>>() {}.type
            val list: MutableList<Alarm> = gson.fromJson(json, type) ?: mutableListOf()
            // Guard against nulls from older saves
            list.forEach {
                @Suppress("SENSELESS_COMPARISON")
                if (it.missions == null) it.missions = mutableListOf()
                @Suppress("SENSELESS_COMPARISON")
                if (it.days == null) it.days = mutableListOf()
                @Suppress("SENSELESS_COMPARISON")
                if (it.photoLabels == null) it.photoLabels = mutableListOf()
            }
            list.sortedWith(compareBy({ it.hour }, { it.minute })).toMutableList()
        } catch (e: Exception) {
            mutableListOf()
        }
    }

    private fun saveAll(c: Context, list: List<Alarm>) {
        prefs(c).edit().putString("list", gson.toJson(list)).apply()
    }

    fun get(c: Context, id: Int) = all(c).find { it.id == id }

    fun upsert(c: Context, a: Alarm) {
        val l = all(c)
        val i = l.indexOfFirst { it.id == a.id }
        if (i >= 0) l[i] = a else l.add(a)
        saveAll(c, l)
    }

    fun delete(c: Context, id: Int) {
        saveAll(c, all(c).filter { it.id != id })
    }

    fun newId(c: Context) = (all(c).maxOfOrNull { it.id } ?: 0) + 1
}

object AlarmScheduler {
    fun nextTime(a: Alarm, now: Long = System.currentTimeMillis()): Long {
        val cal = Calendar.getInstance().apply {
            timeInMillis = now
            set(Calendar.HOUR_OF_DAY, a.hour)
            set(Calendar.MINUTE, a.minute)
            set(Calendar.SECOND, 0)
            set(Calendar.MILLISECOND, 0)
        }
        if (cal.timeInMillis <= now) cal.add(Calendar.DAY_OF_YEAR, 1)
        if (a.days.isNotEmpty()) {
            var guard = 0
            while (cal.get(Calendar.DAY_OF_WEEK) !in a.days && guard++ < 8) {
                cal.add(Calendar.DAY_OF_YEAR, 1)
            }
        }
        return cal.timeInMillis
    }

    private fun pi(c: Context, id: Int, snooze: Boolean): PendingIntent {
        val i = Intent(c, AlarmReceiver::class.java)
            .putExtra(EXTRA_ID, id)
            .putExtra(EXTRA_SNOOZE, snooze)
        return PendingIntent.getBroadcast(
            c, if (snooze) 100_000 + id else id, i,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
    }

    fun canExact(c: Context): Boolean {
        if (Build.VERSION.SDK_INT < 31) return true
        return c.getSystemService(AlarmManager::class.java).canScheduleExactAlarms()
    }

    private fun setAt(c: Context, id: Int, time: Long, snooze: Boolean): Boolean {
        val am = c.getSystemService(AlarmManager::class.java)
        val show = PendingIntent.getActivity(
            c, 200_000 + id, Intent(c, MainActivity::class.java),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        return try {
            am.setAlarmClock(AlarmManager.AlarmClockInfo(time, show), pi(c, id, snooze))
            true
        } catch (e: SecurityException) {
            false
        }
    }

    fun schedule(c: Context, a: Alarm): Boolean {
        val am = c.getSystemService(AlarmManager::class.java)
        am.cancel(pi(c, a.id, false))
        return if (a.enabled) setAt(c, a.id, nextTime(a), false) else true
    }

    fun snooze(c: Context, id: Int, minutes: Int) {
        setAt(c, id, System.currentTimeMillis() + minutes * 60_000L, true)
    }

    fun cancel(c: Context, id: Int) {
        val am = c.getSystemService(AlarmManager::class.java)
        am.cancel(pi(c, id, false))
        am.cancel(pi(c, id, true))
    }

    fun rescheduleAll(c: Context) {
        AlarmStore.all(c).forEach { schedule(c, it) }
    }
}

class AlarmReceiver : BroadcastReceiver() {
    override fun onReceive(c: Context, i: Intent) {
        val id = i.getIntExtra(EXTRA_ID, -1)
        val a = AlarmStore.get(c, id) ?: return
        val isSnooze = i.getBooleanExtra(EXTRA_SNOOZE, false)
        if (!isSnooze) {
            if (a.days.isEmpty()) {
                a.enabled = false
                AlarmStore.upsert(c, a)
            } else {
                AlarmScheduler.schedule(c, a)
            }
        }
        ContextCompat.startForegroundService(
            c, Intent(c, AlarmService::class.java).putExtra(EXTRA_ID, id)
        )
    }
}

class BootReceiver : BroadcastReceiver() {
    override fun onReceive(c: Context, i: Intent) {
        AlarmScheduler.rescheduleAll(c)
    }
}

class App : Application() {
    override fun onCreate() {
        super.onCreate()
        val nm = getSystemService(NotificationManager::class.java)
        val ch = NotificationChannel(CHANNEL_RING, "Ringing alarms", NotificationManager.IMPORTANCE_HIGH).apply {
            description = "Shown while an alarm is going off"
            setSound(null, null)
            enableVibration(false)
            lockscreenVisibility = android.app.Notification.VISIBILITY_PUBLIC
        }
        nm.createNotificationChannel(ch)
    }
}
