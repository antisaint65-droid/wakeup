package com.shaun.wakeup

import android.Manifest
import android.app.NotificationManager
import android.content.Intent
import android.content.pm.PackageManager
import android.content.res.ColorStateList
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.PowerManager
import android.provider.Settings
import android.view.Gravity
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.Switch
import android.widget.TextView
import android.widget.Toast
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.ContextCompat

class MainActivity : AppCompatActivity() {
    private lateinit var list: LinearLayout
    private lateinit var warnings: LinearLayout
    private lateinit var nextText: TextView

    private val notifPerm = registerForActivityResult(ActivityResultContracts.RequestPermission()) { refresh() }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val content = vbox(20) {
            add(hbox {
                add(label("WakeUp", 30f, bold = true), w = 0, weight = 1f)
                add(btn("Settings", Pal.CARD2, Pal.TEXT) {
                    startActivity(Intent(this@MainActivity, SettingsActivity::class.java))
                }, w = WRAP)
            })
            nextText = add(label("", 15f, Pal.MUTED), top = 4)
            warnings = add(vbox(), top = 12)
            list = add(vbox(), top = 8)
            add(btn("+ New alarm") { openEditor(null, null) }.apply { textSize = 18f }, h = dp(60), top = 16)
            add(label("Tip: in Spotify, tap Share → WakeUp on any song or playlist to make an alarm with it.", 13f, Pal.MUTED), top = 16)
        }
        setContentView(ScrollView(this).apply {
            setBackgroundColor(Pal.BG)
            addView(content)
        })
        handleShare(intent)
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        handleShare(intent)
    }

    override fun onResume() {
        super.onResume()
        refresh()
    }

    private fun handleShare(i: Intent?) {
        if (i?.action == Intent.ACTION_SEND) {
            val text = i.getStringExtra(Intent.EXTRA_TEXT) ?: return
            i.action = null
            openEditor(null, text)
        }
    }

    private fun openEditor(id: Int?, shared: String?) {
        val i = Intent(this, EditAlarmActivity::class.java)
        if (id != null) i.putExtra(EXTRA_ID, id)
        if (shared != null) i.putExtra(EditAlarmActivity.EXTRA_SHARED, shared)
        startActivity(i)
    }

    private fun refresh() {
        val alarms = AlarmStore.all(this)
        list.removeAllViews()
        if (alarms.isEmpty()) {
            list.add(label("No alarms yet.", 16f, Pal.MUTED).apply { gravity = Gravity.CENTER }, top = 24)
        }
        for (a in alarms) list.add(alarmCard(a), top = 12)

        val next = alarms.filter { it.enabled }.minOfOrNull { AlarmScheduler.nextTime(it) }
        nextText.text = if (next == null) "No alarms on"
        else "Next alarm in ${formatUntil(next - System.currentTimeMillis())}"

        buildWarnings(alarms)
    }

    private fun alarmCard(a: Alarm) = card {
        add(hbox {
            add(vbox {
                add(label(formatTime(a.hour, a.minute), 34f, if (a.enabled) Pal.TEXT else Pal.MUTED, true))
                val sub = listOf(a.daysText(), a.label).filter { it.isNotBlank() }.joinToString(" · ")
                add(label(sub, 14f, Pal.MUTED))
                add(label(
                    if (a.spotifyUri != null) "♪ " + (a.spotifyName ?: SpotifyLink.typeName(a.spotifyUri!!)) else "Alarm sound",
                    14f, if (a.spotifyUri != null) Pal.GREEN else Pal.MUTED
                ), top = 4)
                if (a.missions.isNotEmpty()) add(label(a.missions.joinToString(" · ") { it.title }, 13f, Pal.ACCENT), top = 2)
            }, w = 0, weight = 1f)
            add(Switch(this@MainActivity).apply {
                isChecked = a.enabled
                thumbTintList = ColorStateList.valueOf(if (a.enabled) Pal.ACCENT else Pal.MUTED)
                setOnCheckedChangeListener { _, on ->
                    a.enabled = on
                    AlarmStore.upsert(this@MainActivity, a)
                    AlarmScheduler.schedule(this@MainActivity, a)
                    if (on) Toast.makeText(this@MainActivity,
                        "Rings in ${formatUntil(AlarmScheduler.nextTime(a) - System.currentTimeMillis())}",
                        Toast.LENGTH_SHORT).show()
                    refresh()
                }
            }, w = WRAP)
        })
        setOnClickListener { openEditor(a.id, null) }
    }

    private fun buildWarnings(alarms: List<Alarm>) {
        warnings.removeAllViews()
        fun warn(text: String, action: String, go: () -> Unit) {
            warnings.add(vbox(14) {
                background = rounded(0xFF3A2418.toInt(), dp(14).toFloat())
                add(label(text, 14f))
                add(btn(action) { go() }, w = WRAP, top = 8)
            }, top = 8)
        }
        if (Build.VERSION.SDK_INT >= 33 &&
            ContextCompat.checkSelfPermission(this, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
        ) {
            warn("Notifications are off, so alarms can't show on your lock screen.", "Allow notifications") {
                notifPerm.launch(Manifest.permission.POST_NOTIFICATIONS)
            }
        }
        if (!AlarmScheduler.canExact(this) && Build.VERSION.SDK_INT >= 31) {
            warn("WakeUp needs permission to set exact alarms.", "Allow alarms") {
                startActivity(Intent(Settings.ACTION_REQUEST_SCHEDULE_EXACT_ALARM, Uri.parse("package:$packageName")))
            }
        }
        if (Build.VERSION.SDK_INT >= 34 &&
            !getSystemService(NotificationManager::class.java).canUseFullScreenIntent()
        ) {
            warn("Allow full-screen alerts so the alarm pops up over your lock screen.", "Allow full screen") {
                startActivity(Intent(Settings.ACTION_MANAGE_APP_USE_FULL_SCREEN_INTENT, Uri.parse("package:$packageName")))
            }
        }
        if (!getSystemService(PowerManager::class.java).isIgnoringBatteryOptimizations(packageName)) {
            warn("Turn off battery optimization so your phone never kills an alarm.", "Fix battery setting") {
                try {
                    startActivity(Intent(Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS, Uri.parse("package:$packageName")))
                } catch (_: Exception) {
                    startActivity(Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS))
                }
            }
        }
        if (alarms.any { it.spotifyUri != null } && !SpotifyLink.isAuthorized(this)) {
            warn("Spotify isn't connected yet, so your alarms will use the normal alarm sound.", "Set up Spotify") {
                startActivity(Intent(this, SettingsActivity::class.java))
            }
        }
    }
}
