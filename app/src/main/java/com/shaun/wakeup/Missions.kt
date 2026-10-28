package com.shaun.wakeup

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.graphics.BitmapFactory
import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorEventListener
import android.hardware.SensorManager
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.view.Gravity
import android.view.View
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ProgressBar
import android.widget.TextView
import androidx.camera.view.PreviewView
import androidx.core.content.ContextCompat
import com.google.mlkit.vision.barcode.BarcodeScanning
import com.google.mlkit.vision.label.ImageLabeling
import com.google.mlkit.vision.label.defaults.ImageLabelerOptions
import java.io.File
import kotlin.math.sqrt
import kotlin.random.Random

abstract class Mission(
    protected val act: RingActivity,
    protected val alarm: Alarm,
    private val onDone: () -> Unit
) {
    private var finished = false
    abstract fun build(): View
    open fun stop() {}
    protected fun complete() {
        if (finished) return
        finished = true
        stop()
        Handler(Looper.getMainLooper()).post { onDone() }
    }

    protected fun Context.progressBar(max: Int) =
        ProgressBar(this, null, android.R.attr.progressBarStyleHorizontal).apply {
            this.max = max
            progressTintList = android.content.res.ColorStateList.valueOf(Pal.ACCENT)
        }

    protected fun Context.bigCounter() = label("", 56f, Pal.ACCENT, true).apply { gravity = Gravity.CENTER }
}

// ---------- Math ----------
class MathMission(act: RingActivity, alarm: Alarm, onDone: () -> Unit) : Mission(act, alarm, onDone) {
    private var solved = 0
    private var answer = 0
    private lateinit var question: TextView
    private lateinit var input: TextView
    private lateinit var progress: TextView

    override fun build(): View = with(act) {
        vbox {
            gravity = Gravity.CENTER_HORIZONTAL
            progress = add(label("", 15f, Pal.MUTED).apply { gravity = Gravity.CENTER })
            question = add(label("", 34f, bold = true).apply { gravity = Gravity.CENTER }, top = 20)
            input = add(label("", 40f, Pal.ACCENT, true).apply {
                gravity = Gravity.CENTER
                minHeight = dp(64)
            }, top = 12)
            add(keypad { key(it) }, top = 12)
        }.also { next() }
    }

    private fun Context.keypad(onKey: (String) -> Unit) = vbox {
        val rows = listOf(listOf("1", "2", "3"), listOf("4", "5", "6"), listOf("7", "8", "9"), listOf("⌫", "0", "✓"))
        for (row in rows) {
            add(hbox {
                for (k in row) {
                    val color = when (k) { "✓" -> Pal.ACCENT; else -> Pal.CARD2 }
                    val tc = if (k == "✓") Pal.DARK_TEXT else Pal.TEXT
                    val b = add(btn(k, color, tc) { onKey(k) }.apply { textSize = 24f }, w = 0, h = dp(64), weight = 1f)
                    (b.layoutParams as LinearLayout.LayoutParams).setMargins(dp(4), dp(4), dp(4), dp(4))
                }
            })
        }
    }

    private fun key(k: String) {
        val cur = input.text.toString()
        when (k) {
            "⌫" -> input.text = cur.dropLast(1)
            "✓" -> {
                if (cur.isNotEmpty() && cur.toLongOrNull() == answer.toLong()) {
                    solved++
                    if (solved >= alarm.mathCount) complete() else next()
                } else {
                    input.setTextColor(Pal.DANGER)
                    input.postDelayed({ input.text = ""; input.setTextColor(Pal.ACCENT) }, 400)
                }
            }
            else -> if (cur.length < 7) input.text = cur + k
        }
    }

    private fun next() {
        val r = Random
        val (q, a) = when (alarm.mathDifficulty) {
            0 -> { val x = r.nextInt(10, 50); val y = r.nextInt(10, 50); "$x + $y" to x + y }
            1 -> { val x = r.nextInt(11, 30); val y = r.nextInt(3, 10); val z = r.nextInt(10, 100); "$x × $y + $z" to x * y + z }
            else -> { val x = r.nextInt(101, 500); val y = r.nextInt(3, 10); val z = r.nextInt(100, 1000); "$x × $y − $z" to x * y - z }
        }
        answer = a
        question.text = "$q = ?"
        input.text = ""
        progress.text = "Problem ${solved + 1} of ${alarm.mathCount}"
    }
}

// ---------- Shake ----------
class ShakeMission(act: RingActivity, alarm: Alarm, onDone: () -> Unit) :
    Mission(act, alarm, onDone), SensorEventListener {
    private val sm = act.getSystemService(SensorManager::class.java)
    private var count = 0
    private var last = 0L
    private lateinit var counter: TextView
    private lateinit var bar: ProgressBar

    override fun build(): View = with(act) {
        vbox {
            gravity = Gravity.CENTER
            add(label("Shake your phone hard!", 22f, bold = true).apply { gravity = Gravity.CENTER })
            counter = add(bigCounter(), top = 24)
            bar = add(progressBar(alarm.shakeCount), top = 16)
        }.also {
            update()
            val acc = sm.getDefaultSensor(Sensor.TYPE_ACCELEROMETER)
            if (acc == null) complete() else sm.registerListener(this@ShakeMission, acc, SensorManager.SENSOR_DELAY_GAME)
        }
    }

    private fun update() {
        counter.text = "$count / ${alarm.shakeCount}"
        bar.progress = count
    }

    override fun onSensorChanged(e: SensorEvent) {
        val (x, y, z) = Triple(e.values[0], e.values[1], e.values[2])
        val g = sqrt(x * x + y * y + z * z) / SensorManager.GRAVITY_EARTH
        val now = SystemClock.elapsedRealtime()
        if (g > 2.3f && now - last > 250) {
            last = now
            count++
            update()
            if (count >= alarm.shakeCount) complete()
        }
    }

    override fun onAccuracyChanged(s: Sensor?, a: Int) {}
    override fun stop() = sm.unregisterListener(this)
}

// ---------- Steps ----------
class StepsMission(act: RingActivity, alarm: Alarm, onDone: () -> Unit) :
    Mission(act, alarm, onDone), SensorEventListener {
    private val sm = act.getSystemService(SensorManager::class.java)
    private var count = 0
    private var usingDetector = false
    private var peak = false
    private var last = 0L
    private lateinit var counter: TextView
    private lateinit var bar: ProgressBar

    override fun build(): View = with(act) {
        vbox {
            gravity = Gravity.CENTER
            add(label("Get up and walk", 22f, bold = true).apply { gravity = Gravity.CENTER })
            add(label("Hold the phone or keep it in your hand while you walk.", 14f, Pal.MUTED).apply { gravity = Gravity.CENTER }, top = 6)
            counter = add(bigCounter(), top = 24)
            bar = add(progressBar(alarm.stepCount), top = 16)
        }.also {
            update()
            val allowed = Build.VERSION.SDK_INT < 29 ||
                ContextCompat.checkSelfPermission(act, Manifest.permission.ACTIVITY_RECOGNITION) == PackageManager.PERMISSION_GRANTED
            val detector = if (allowed) sm.getDefaultSensor(Sensor.TYPE_STEP_DETECTOR) else null
            if (detector != null) {
                usingDetector = true
                sm.registerListener(this@StepsMission, detector, SensorManager.SENSOR_DELAY_FASTEST)
            } else {
                val acc = sm.getDefaultSensor(Sensor.TYPE_ACCELEROMETER)
                if (acc == null) complete() else sm.registerListener(this@StepsMission, acc, SensorManager.SENSOR_DELAY_GAME)
            }
        }
    }

    private fun update() {
        counter.text = "$count / ${alarm.stepCount}"
        bar.progress = count
    }

    private fun step() {
        count++
        update()
        if (count >= alarm.stepCount) complete()
    }

    override fun onSensorChanged(e: SensorEvent) {
        if (e.sensor.type == Sensor.TYPE_STEP_DETECTOR) {
            step()
            return
        }
        // Simple peak detector fallback
        val (x, y, z) = Triple(e.values[0], e.values[1], e.values[2])
        val g = sqrt(x * x + y * y + z * z) / SensorManager.GRAVITY_EARTH
        val now = SystemClock.elapsedRealtime()
        if (!peak && g > 1.25f && now - last > 300) {
            peak = true
            last = now
            step()
        } else if (peak && g < 1.05f) {
            peak = false
        }
    }

    override fun onAccuracyChanged(s: Sensor?, a: Int) {}
    override fun stop() = sm.unregisterListener(this)
}

// ---------- Barcode / QR ----------
class BarcodeMission(act: RingActivity, alarm: Alarm, onDone: () -> Unit) : Mission(act, alarm, onDone) {
    private var session: CameraSession? = null
    private val scanner = BarcodeScanning.getClient()

    override fun build(): View = with(act) {
        val pv = PreviewView(this)
        val status = label("Point the camera at the code you registered", 15f, Pal.MUTED).apply { gravity = Gravity.CENTER }
        vbox {
            add(label("Scan your code", 22f, bold = true).apply { gravity = Gravity.CENTER })
            add(status, top = 6)
            add(pv, h = 0, weight = 1f, top = 12)
        }.also {
            act.withCamera { ok ->
                if (!ok) { status.text = "Camera permission is needed for this mission."; return@withCamera }
                session = CameraSession(act, pv) { proxy ->
                    val img = proxy.toInputImage()
                    if (img == null) proxy.close() else {
                        scanner.process(img)
                            .addOnSuccessListener { codes ->
                                val values = codes.mapNotNull { it.rawValue }
                                if (values.any { it == alarm.barcodeValue }) complete()
                                else if (values.isNotEmpty()) status.text = "That's a different code. Find the one you registered."
                            }
                            .addOnCompleteListener { proxy.close() }
                    }
                }.also { it.start() }
            }
        }
    }

    override fun stop() {
        session?.stop()
        session = null
    }
}

// ---------- Photo of an item ----------
class PhotoMission(act: RingActivity, alarm: Alarm, onDone: () -> Unit) : Mission(act, alarm, onDone) {
    private var session: CameraSession? = null
    private var streak = 0
    private val labeler = ImageLabeling.getClient(
        ImageLabelerOptions.Builder().setConfidenceThreshold(0.5f).build()
    )

    override fun build(): View = with(act) {
        val pv = PreviewView(this)
        val seeing = label("", 14f, Pal.MUTED).apply { gravity = Gravity.CENTER }
        val needed = minOf(2, alarm.photoLabels.size)
        vbox {
            add(label("Find your item", 22f, bold = true).apply { gravity = Gravity.CENTER })
            add(hbox {
                gravity = Gravity.CENTER
                alarm.photoFile?.let { f ->
                    val file = File(filesDir, f)
                    if (file.exists()) {
                        val iv = ImageView(this@with).apply {
                            setImageBitmap(BitmapFactory.decodeFile(file.absolutePath))
                            scaleType = ImageView.ScaleType.CENTER_CROP
                            background = rounded(Pal.CARD2, dp(10).toFloat())
                            clipToOutline = true
                        }
                        add(iv, w = dp(72), h = dp(72))
                    }
                }
                add(label("Looking for:\n" + alarm.photoLabels.joinToString(", "), 15f).apply {
                    setPadding(dp(12), 0, 0, 0)
                }, w = WRAP)
            }, top = 8)
            add(seeing, top = 8)
            add(pv, h = 0, weight = 1f, top = 8)
        }.also {
            act.withCamera { ok ->
                if (!ok) { seeing.text = "Camera permission is needed for this mission."; return@withCamera }
                session = CameraSession(act, pv) { proxy ->
                    val img = proxy.toInputImage()
                    if (img == null) proxy.close() else {
                        labeler.process(img)
                            .addOnSuccessListener { labels ->
                                val strong = labels.filter { it.confidence >= 0.55f }.map { it.text }
                                seeing.text = if (strong.isEmpty()) "I don't recognize anything yet…"
                                else "I see: " + strong.take(4).joinToString(", ")
                                val hits = alarm.photoLabels.count { it in strong }
                                streak = if (hits >= needed) streak + 1 else 0
                                if (streak >= 4) complete()
                            }
                            .addOnCompleteListener { proxy.close() }
                    }
                }.also { it.start() }
            }
        }
    }

    override fun stop() {
        session?.stop()
        session = null
    }
}

fun createMission(type: MissionType, act: RingActivity, a: Alarm, onDone: () -> Unit): Mission? = when (type) {
    MissionType.MATH -> MathMission(act, a, onDone)
    MissionType.SHAKE -> ShakeMission(act, a, onDone)
    MissionType.STEPS -> StepsMission(act, a, onDone)
    MissionType.BARCODE -> if (a.barcodeValue.isNullOrBlank()) null else BarcodeMission(act, a, onDone)
    MissionType.PHOTO -> if (a.photoLabels.isEmpty()) null else PhotoMission(act, a, onDone)
}
