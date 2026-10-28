package com.shaun.wakeup

import android.Manifest
import android.app.TimePickerDialog
import android.content.ClipboardManager
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
import android.text.InputType
import android.view.Gravity
import android.view.View
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.ContextCompat
import com.spotify.android.appremote.api.SpotifyAppRemote

class EditAlarmActivity : AppCompatActivity() {
    companion object {
        const val EXTRA_SHARED = "shared_text"
    }

    private lateinit var a: Alarm
    private var isNew = true
    private lateinit var timeText: TextView
    private lateinit var songText: TextView
    private lateinit var linkField: EditText
    private lateinit var previewBtn: android.widget.Button
    private lateinit var barcodeStatus: TextView
    private lateinit var photoStatus: TextView
    private var preview: SpotifyAppRemote? = null

    private val scanLauncher = registerForActivityResult(ActivityResultContracts.StartActivityForResult()) { r ->
        val data = r.data ?: return@registerForActivityResult
        if (r.resultCode != RESULT_OK) return@registerForActivityResult
        data.getStringExtra(ScanActivity.RESULT_VALUE)?.let {
            a.barcodeValue = it
            updateScanStatus()
        }
        data.getStringArrayListExtra(ScanActivity.RESULT_LABELS)?.let {
            a.photoLabels = it.toMutableList()
            a.photoFile = data.getStringExtra(ScanActivity.RESULT_FILE)
            updateScanStatus()
        }
    }

    private val stepsPerm = registerForActivityResult(ActivityResultContracts.RequestPermission()) {}

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val id = intent.getIntExtra(EXTRA_ID, -1)
        val existing = if (id != -1) AlarmStore.get(this, id) else null
        isNew = existing == null
        a = existing ?: Alarm(id = AlarmStore.newId(this))

        val content = vbox(20) {
            add(label(if (isNew) "New alarm" else "Edit alarm", 26f, bold = true))

            // Time
            timeText = add(label(formatTime(a.hour, a.minute), 56f, Pal.ACCENT, true).apply {
                gravity = Gravity.CENTER
                setOnClickListener { pickTime() }
            }, top = 8)
            add(label("Tap the time to change it", 13f, Pal.MUTED).apply { gravity = Gravity.CENTER })

            // Days
            add(daysRow(), top = 16)

            // Label
            add(textField("Label (optional)", a.label) { a.label = it }, top = 16)

            // Sound
            add(card { soundSection() }, top = 20)

            // Missions
            add(label("Wake-up missions", 20f, bold = true), top = 24)
            add(label("All checked missions must be finished to turn the alarm off.", 14f, Pal.MUTED), top = 4)
            for (t in MissionType.values()) add(missionCard(t), top = 12)

            // Snooze
            add(card {
                add(seekRow("Snooze", 0, 15, a.snoozeMinutes, { if (it == 0) "Off" else "$it min" }) { a.snoozeMinutes = it })
            }, top = 20)

            add(btn("Save alarm") { save() }.apply { textSize = 18f }, h = dp(60), top = 24)
            if (!isNew) {
                add(btn("Delete", Pal.CARD2, Pal.DANGER) {
                    AlarmScheduler.cancel(this@EditAlarmActivity, a.id)
                    AlarmStore.delete(this@EditAlarmActivity, a.id)
                    finish()
                }, h = dp(52), top = 10)
            }
        }
        setContentView(ScrollView(this).apply {
            setBackgroundColor(Pal.BG)
            addView(content)
        })

        intent.getStringExtra(EXTRA_SHARED)?.let { shared ->
            linkField.setText(shared)
            applyLink(shared)
        }
    }

    // ---------- Time & days ----------
    private fun pickTime() {
        TimePickerDialog(this, { _, h, m ->
            a.hour = h; a.minute = m
            timeText.text = formatTime(h, m)
        }, a.hour, a.minute, false).show()
    }

    private fun daysRow(): View = hbox {
        val names = listOf(1 to "S", 2 to "M", 3 to "T", 4 to "W", 5 to "T", 6 to "F", 7 to "S")
        for ((d, n) in names) {
            val tv = label(n, 16f, bold = true).apply { gravity = Gravity.CENTER }
            fun paint() {
                val on = d in a.days
                tv.background = rounded(if (on) Pal.ACCENT else Pal.CARD2, dp(22).toFloat())
                tv.setTextColor(if (on) Pal.DARK_TEXT else Pal.TEXT)
            }
            paint()
            tv.setOnClickListener {
                if (d in a.days) a.days.remove(d) else a.days.add(d)
                paint()
            }
            val v = add(tv, w = 0, h = dp(44), weight = 1f)
            (v.layoutParams as LinearLayout.LayoutParams).setMargins(dp(3), 0, dp(3), 0)
        }
    }

    private fun textField(hint: String, value: String, onChange: (String) -> Unit) = EditText(this).apply {
        this.hint = hint
        setText(value)
        setTextColor(Pal.TEXT)
        setHintTextColor(Pal.MUTED)
        inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_CAP_SENTENCES
        background = rounded(Pal.CARD2, dp(12).toFloat())
        setPadding(dp(14), dp(12), dp(14), dp(12))
        addTextChangedListener(object : android.text.TextWatcher {
            override fun afterTextChanged(s: android.text.Editable?) = onChange(s?.toString() ?: "")
            override fun beforeTextChanged(s: CharSequence?, st: Int, c: Int, af: Int) {}
            override fun onTextChanged(s: CharSequence?, st: Int, b: Int, c: Int) {}
        })
    }

    // ---------- Sound ----------
    private fun LinearLayout.soundSection() {
        add(label("Sound", 20f, bold = true))
        songText = add(label(songDescription(), 16f, if (a.spotifyUri != null) Pal.GREEN else Pal.MUTED), top = 6)
        linkField = add(EditText(this@EditAlarmActivity).apply {
            hint = "Paste a Spotify link (Share → Copy link)"
            setTextColor(Pal.TEXT)
            setHintTextColor(Pal.MUTED)
            textSize = 14f
            inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_URI
            background = rounded(Pal.CARD2, dp(12).toFloat())
            setPadding(dp(14), dp(12), dp(14), dp(12))
        }, top = 10)
        add(hbox {
            val paste = add(btn("Paste", Pal.CARD2, Pal.TEXT) {
                val clip = getSystemService(ClipboardManager::class.java).primaryClip
                val text = clip?.getItemAt(0)?.coerceToText(this@EditAlarmActivity)?.toString()
                if (text.isNullOrBlank()) toast("Clipboard is empty") else {
                    linkField.setText(text)
                    applyLink(text)
                }
            }, w = 0, weight = 1f)
            (paste.layoutParams as LinearLayout.LayoutParams).marginEnd = dp(8)
            add(btn("Use link", Pal.GREEN) { applyLink(linkField.text.toString()) }, w = 0, weight = 1f)
        }, top = 8)
        add(hbox {
            previewBtn = add(btn("▶ Preview", Pal.CARD2, Pal.TEXT) { togglePreview() }, w = 0, weight = 1f)
            (previewBtn.layoutParams as LinearLayout.LayoutParams).marginEnd = dp(8)
            add(btn("Use alarm sound", Pal.CARD2, Pal.TEXT) {
                stopPreview()
                a.spotifyUri = null; a.spotifyName = null
                linkField.setText("")
                updateSong()
            }, w = 0, weight = 1f)
        }, top = 8)
        add(check("Shuffle playlists & albums", a.shuffle) { a.shuffle = it }, top = 8)
        add(seekRow("Volume", 10, 100, a.volume, { "$it%" }) { a.volume = it }, top = 8)
        add(seekRow("Fade in", 0, 60, a.rampSeconds, { if (it == 0) "Off" else "$it sec" }) { a.rampSeconds = it }, top = 8)
        add(check("Vibrate", a.vibrate) { a.vibrate = it }, top = 8)
    }

    private fun songDescription(): String {
        val uri = a.spotifyUri ?: return "Phone alarm sound"
        return "♪ " + (a.spotifyName?.let { "$it (${SpotifyLink.typeName(uri)})" } ?: SpotifyLink.typeName(uri))
    }

    private fun updateSong() {
        songText.text = songDescription()
        songText.setTextColor(if (a.spotifyUri != null) Pal.GREEN else Pal.MUTED)
    }

    private fun applyLink(text: String) {
        if (text.isBlank()) return
        songText.text = "Checking link…"
        SpotifyLink.resolve(text) { uri, name ->
            if (uri == null) {
                updateSong()
                toast("That doesn't look like a Spotify song, album or playlist link.")
            } else {
                stopPreview()
                a.spotifyUri = uri
                a.spotifyName = name
                updateSong()
                if (!SpotifyLink.isAuthorized(this)) toast("Got it! Finish Spotify setup in Settings so it can play.")
            }
        }
    }

    private fun togglePreview() {
        if (preview != null) { stopPreview(); return }
        val uri = a.spotifyUri ?: run { toast("Pick a Spotify song or playlist first"); return }
        previewBtn.text = "Connecting…"
        SpotifyLink.connect(this, true, ok = { r ->
            preview = r
            previewBtn.text = "■ Stop"
            if (!uri.contains(":track:")) r.playerApi.setShuffle(a.shuffle)
            r.playerApi.play(uri)
        }, fail = { t ->
            previewBtn.text = "▶ Preview"
            toast("Spotify: ${t.message ?: "couldn't connect"}")
        })
    }

    private fun stopPreview() {
        preview?.let { r ->
            try { r.playerApi.pause() } catch (_: Exception) {}
            previewBtn.postDelayed({ SpotifyAppRemote.disconnect(r) }, 800)
        }
        preview = null
        if (::previewBtn.isInitialized) previewBtn.text = "▶ Preview"
    }

    // ---------- Missions ----------
    private fun missionCard(t: MissionType): View = card {
        val settings = vbox()
        add(check(t.title, t in a.missions) { on ->
            if (on) {
                if (t !in a.missions) a.missions.add(t)
                a.missions.sortBy { it.ordinal }
                onMissionTurnedOn(t)
            } else a.missions.remove(t)
            settings.visibility = if (on) View.VISIBLE else View.GONE
        })
        settings.visibility = if (t in a.missions) View.VISIBLE else View.GONE
        add(settings, top = 4)
        with(settings) {
            when (t) {
                MissionType.MATH -> {
                    add(seekRow("Difficulty", 0, 2, a.mathDifficulty, { listOf("Easy", "Medium", "Hard")[it] }) { a.mathDifficulty = it })
                    add(seekRow("Problems", 1, 10, a.mathCount) { a.mathCount = it }, top = 6)
                }
                MissionType.SHAKE -> add(seekRow("Shakes", 10, 150, a.shakeCount) { a.shakeCount = it })
                MissionType.STEPS -> add(seekRow("Steps", 10, 200, a.stepCount) { a.stepCount = it })
                MissionType.BARCODE -> {
                    barcodeStatus = add(label("", 14f, Pal.MUTED))
                    add(btn("Register code", Pal.CARD2, Pal.TEXT) {
                        scanLauncher.launch(Intent(this@EditAlarmActivity, ScanActivity::class.java)
                            .putExtra(ScanActivity.MODE, ScanActivity.MODE_BARCODE))
                    }, top = 6)
                }
                MissionType.PHOTO -> {
                    photoStatus = add(label("", 14f, Pal.MUTED))
                    add(btn("Register item", Pal.CARD2, Pal.TEXT) {
                        scanLauncher.launch(Intent(this@EditAlarmActivity, ScanActivity::class.java)
                            .putExtra(ScanActivity.MODE, ScanActivity.MODE_PHOTO))
                    }, top = 6)
                }
            }
        }
        if (t == MissionType.PHOTO || t == MissionType.BARCODE) post { updateScanStatus() }
    }

    private fun onMissionTurnedOn(t: MissionType) {
        if (t == MissionType.STEPS && Build.VERSION.SDK_INT >= 29 &&
            ContextCompat.checkSelfPermission(this, Manifest.permission.ACTIVITY_RECOGNITION) != PackageManager.PERMISSION_GRANTED
        ) {
            stepsPerm.launch(Manifest.permission.ACTIVITY_RECOGNITION)
        }
    }

    private fun updateScanStatus() {
        if (::barcodeStatus.isInitialized) {
            barcodeStatus.text = if (a.barcodeValue.isNullOrBlank()) "No code registered yet"
            else "Code registered ✓"
            barcodeStatus.setTextColor(if (a.barcodeValue.isNullOrBlank()) Pal.MUTED else Pal.GREEN)
        }
        if (::photoStatus.isInitialized) {
            photoStatus.text = if (a.photoLabels.isEmpty()) "No item registered yet"
            else "Item registered ✓ (${a.photoLabels.joinToString(", ")})"
            photoStatus.setTextColor(if (a.photoLabels.isEmpty()) Pal.MUTED else Pal.GREEN)
        }
    }

    // ---------- Save ----------
    private fun save() {
        if (MissionType.BARCODE in a.missions && a.barcodeValue.isNullOrBlank()) {
            toast("Register a code for the barcode mission first"); return
        }
        if (MissionType.PHOTO in a.missions && a.photoLabels.isEmpty()) {
            toast("Register an item for the photo mission first"); return
        }
        stopPreview()
        a.enabled = true
        AlarmStore.upsert(this, a)
        val ok = AlarmScheduler.schedule(this, a)
        if (!ok) {
            toast("Saved, but WakeUp needs the \"Alarms & reminders\" permission. Check the main screen.")
        } else {
            toast("Alarm set for ${formatUntil(AlarmScheduler.nextTime(a) - System.currentTimeMillis())} from now")
        }
        finish()
    }

    private fun toast(s: String) = Toast.makeText(this, s, Toast.LENGTH_LONG).show()

    override fun onDestroy() {
        stopPreview()
        super.onDestroy()
    }
}
