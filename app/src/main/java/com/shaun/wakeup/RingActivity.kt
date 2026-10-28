package com.shaun.wakeup

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Bundle
import android.view.Gravity
import android.view.WindowManager
import android.widget.FrameLayout
import android.widget.TextView
import android.widget.Toast
import androidx.activity.OnBackPressedCallback
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.ContextCompat
import java.util.Calendar

class RingActivity : AppCompatActivity() {
    private lateinit var root: FrameLayout
    private var alarm: Alarm? = null
    private var missionQueue = listOf<MissionType>()
    private var index = 0
    private var current: Mission? = null
    private var clock: TextView? = null
    private var permCallback: ((Boolean) -> Unit)? = null

    private val permLauncher = registerForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        permCallback?.invoke(granted)
        permCallback = null
    }

    private val tick = object : Runnable {
        override fun run() {
            val c = Calendar.getInstance()
            clock?.text = formatTime(c.get(Calendar.HOUR_OF_DAY), c.get(Calendar.MINUTE))
            root.postDelayed(this, 5000)
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        if (android.os.Build.VERSION.SDK_INT >= 27) {
            setShowWhenLocked(true)
            setTurnScreenOn(true)
        } else {
            @Suppress("DEPRECATION")
            window.addFlags(
                WindowManager.LayoutParams.FLAG_SHOW_WHEN_LOCKED or
                    WindowManager.LayoutParams.FLAG_TURN_SCREEN_ON
            )
        }
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        root = FrameLayout(this).apply { setBackgroundColor(Pal.BG) }
        setContentView(root)
        onBackPressedDispatcher.addCallback(this, object : OnBackPressedCallback(true) {
            override fun handleOnBackPressed() { /* no escaping the alarm */ }
        })
        load(intent)
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        load(intent)
    }

    private fun load(i: Intent) {
        val id = if (AlarmService.ringingId != -1) AlarmService.ringingId else i.getIntExtra(EXTRA_ID, -1)
        if (AlarmService.ringingId == -1) {
            // Nothing is ringing any more (stale notification)
            finish()
            return
        }
        if (alarm?.id == id && current != null) return
        alarm = AlarmStore.get(this, id)
        if (alarm == null) {
            AlarmService.stop(this)
            finish()
            return
        }
        showHome()
    }

    fun withCamera(cb: (Boolean) -> Unit) {
        if (ContextCompat.checkSelfPermission(this, Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED) {
            cb(true)
        } else {
            permCallback = cb
            permLauncher.launch(Manifest.permission.CAMERA)
        }
    }

    private fun setScreen(v: android.view.View) {
        root.removeAllViews()
        root.addView(v, FrameLayout.LayoutParams(MATCH, MATCH))
    }

    private fun showHome() {
        current?.stop()
        current = null
        val a = alarm ?: return
        val playing = label("♪ " + (AlarmService.player?.nowPlaying ?: ""), 15f, Pal.GREEN).apply { gravity = Gravity.CENTER }
        AlarmService.player?.onNowPlaying = { s -> runOnUiThread { playing.text = "♪ $s" } }
        val screen = vbox(24) {
            gravity = Gravity.CENTER
            clock = add(label("", 64f, bold = true).apply { gravity = Gravity.CENTER })
            if (a.label.isNotBlank()) add(label(a.label, 20f, Pal.MUTED).apply { gravity = Gravity.CENTER }, top = 4)
            add(playing, top = 16)
            val missionsText = a.missions.joinToString(" → ") { it.title }
            if (missionsText.isNotBlank()) {
                add(label("To turn off: $missionsText", 14f, Pal.MUTED).apply { gravity = Gravity.CENTER }, top = 24)
            }
            add(btn("I'm up — turn it off") { startMissions() }.apply { textSize = 20f }, h = dp(72), top = 32)
            if (a.snoozeMinutes > 0) {
                add(btn("Snooze ${a.snoozeMinutes} min", Pal.CARD2, Pal.TEXT) {
                    AlarmService.snooze(this@RingActivity)
                    Toast.makeText(this@RingActivity, "Snoozed for ${a.snoozeMinutes} min", Toast.LENGTH_SHORT).show()
                    finish()
                }, h = dp(56), top = 12)
            }
        }
        setScreen(screen)
        root.removeCallbacks(tick)
        root.post(tick)
    }

    private fun startMissions() {
        val a = alarm ?: return
        missionQueue = a.missions.toList()
        index = 0
        nextMission()
    }

    private fun nextMission() {
        current?.stop()
        current = null
        val a = alarm ?: return
        while (index < missionQueue.size) {
            val type = missionQueue[index]
            val m = createMission(type, this, a) { index++; nextMission() }
            if (m == null) { index++; continue }
            current = m
            val screen = vbox(20) {
                add(hbox {
                    add(label("Mission ${index + 1} of ${missionQueue.size}", 14f, Pal.MUTED), w = 0, weight = 1f)
                    add(label(type.title, 14f, Pal.ACCENT, true), w = WRAP)
                })
                add(m.build(), h = 0, weight = 1f, top = 16)
            }
            setScreen(screen)
            return
        }
        allDone()
    }

    private fun allDone() {
        AlarmService.stop(this)
        Toast.makeText(this, "Good morning! ☀️", Toast.LENGTH_LONG).show()
        finish()
    }

    override fun onDestroy() {
        root.removeCallbacks(tick)
        current?.stop()
        AlarmService.player?.onNowPlaying = null
        super.onDestroy()
    }
}
