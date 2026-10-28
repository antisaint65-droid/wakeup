package com.shaun.wakeup

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.os.Bundle
import android.view.Gravity
import android.widget.Toast
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatActivity
import androidx.camera.view.PreviewView
import androidx.core.content.ContextCompat
import com.google.mlkit.vision.barcode.BarcodeScanning
import com.google.mlkit.vision.label.ImageLabeling
import com.google.mlkit.vision.label.defaults.ImageLabelerOptions
import java.io.File
import java.io.FileOutputStream

/** Used while setting up an alarm: registers a barcode, or learns what an item looks like. */
class ScanActivity : AppCompatActivity() {
    companion object {
        const val MODE = "mode"
        const val MODE_BARCODE = "barcode"
        const val MODE_PHOTO = "photo"
        const val RESULT_VALUE = "value"
        const val RESULT_LABELS = "labels"
        const val RESULT_FILE = "file"
    }

    private var session: CameraSession? = null
    private var latestLabels: List<Pair<String, Float>> = emptyList()
    private var done = false
    private lateinit var pv: PreviewView

    private val perm = registerForActivityResult(ActivityResultContracts.RequestPermission()) { ok ->
        if (ok) startCamera() else {
            Toast.makeText(this, "Camera permission is needed", Toast.LENGTH_LONG).show()
            finish()
        }
    }

    private val mode get() = intent.getStringExtra(MODE) ?: MODE_BARCODE

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        pv = PreviewView(this)
        val status = label(
            if (mode == MODE_BARCODE) "Point at the barcode or QR code you'll scan to turn the alarm off. Put it somewhere away from your bed — like the bathroom."
            else "Point at the item (toothbrush, coffee maker, sink…) and tap Capture.",
            15f, Pal.MUTED
        ).apply { gravity = Gravity.CENTER }
        val seeing = label("", 15f, Pal.GREEN).apply { gravity = Gravity.CENTER }
        setContentView(vbox(16) {
            add(label(if (mode == MODE_BARCODE) "Register a code" else "Register an item", 22f, bold = true))
            add(status, top = 6)
            add(pv, h = 0, weight = 1f, top = 12)
            add(seeing, top = 8)
            if (mode == MODE_PHOTO) add(btn("Capture") { capture() }, h = dp(60), top = 8)
            add(btn("Cancel", Pal.CARD2, Pal.TEXT) { finish() }, h = dp(52), top = 8)
        })
        this.seeing = seeing
        if (ContextCompat.checkSelfPermission(this, Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED) startCamera()
        else perm.launch(Manifest.permission.CAMERA)
    }

    private var seeing: android.widget.TextView? = null

    private fun startCamera() {
        if (mode == MODE_BARCODE) {
            val scanner = BarcodeScanning.getClient()
            session = CameraSession(this, pv) { proxy ->
                val img = proxy.toInputImage()
                if (img == null) proxy.close() else {
                    scanner.process(img)
                        .addOnSuccessListener { codes ->
                            val v = codes.firstNotNullOfOrNull { it.rawValue }
                            if (v != null && !done) {
                                done = true
                                setResult(RESULT_OK, Intent().putExtra(RESULT_VALUE, v))
                                Toast.makeText(this, "Code saved!", Toast.LENGTH_SHORT).show()
                                finish()
                            }
                        }
                        .addOnCompleteListener { proxy.close() }
                }
            }
        } else {
            val labeler = ImageLabeling.getClient(ImageLabelerOptions.Builder().setConfidenceThreshold(0.5f).build())
            session = CameraSession(this, pv) { proxy ->
                val img = proxy.toInputImage()
                if (img == null) proxy.close() else {
                    labeler.process(img)
                        .addOnSuccessListener { labels ->
                            latestLabels = labels
                                .filter { it.text !in GENERIC_LABELS }
                                .map { it.text to it.confidence }
                                .sortedByDescending { it.second }
                            seeing?.text = if (latestLabels.isEmpty()) "Nothing recognized yet…"
                            else "I see: " + latestLabels.take(4).joinToString(", ") { it.first }
                        }
                        .addOnCompleteListener { proxy.close() }
                }
            }
        }
        session?.start()
    }

    private fun capture() {
        val good = latestLabels.filter { it.second >= 0.6f }.take(3).map { it.first }
        if (good.isEmpty()) {
            Toast.makeText(this, "Couldn't recognize it. Try more light, get closer, or pick a different item.", Toast.LENGTH_LONG).show()
            return
        }
        var fileName: String? = null
        pv.bitmap?.let { bmp ->
            val small = Bitmap.createScaledBitmap(bmp, 240, (240f * bmp.height / bmp.width).toInt().coerceAtLeast(1), true)
            fileName = "item_${System.currentTimeMillis()}.jpg"
            FileOutputStream(File(filesDir, fileName!!)).use { small.compress(Bitmap.CompressFormat.JPEG, 85, it) }
        }
        done = true
        setResult(RESULT_OK, Intent()
            .putStringArrayListExtra(RESULT_LABELS, ArrayList(good))
            .putExtra(RESULT_FILE, fileName))
        finish()
    }

    override fun onDestroy() {
        session?.stop()
        super.onDestroy()
    }
}
