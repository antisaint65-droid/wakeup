package com.shaun.wakeup

import android.util.Log
import androidx.annotation.OptIn
import androidx.appcompat.app.AppCompatActivity
import androidx.camera.core.CameraSelector
import androidx.camera.core.ExperimentalGetImage
import androidx.camera.core.ImageAnalysis
import androidx.camera.core.ImageProxy
import androidx.camera.core.Preview
import androidx.camera.lifecycle.ProcessCameraProvider
import androidx.camera.view.PreviewView
import androidx.core.content.ContextCompat
import com.google.mlkit.vision.common.InputImage
import java.util.concurrent.Executors

/** Back camera preview + a frame analyzer, bound to the activity's lifecycle. */
class CameraSession(
    private val act: AppCompatActivity,
    private val pv: PreviewView,
    private val analyze: (ImageProxy) -> Unit
) {
    private val exec = Executors.newSingleThreadExecutor()
    private var provider: ProcessCameraProvider? = null
    private var stopped = false

    fun start() {
        val future = ProcessCameraProvider.getInstance(act)
        future.addListener({
            if (stopped) return@addListener
            try {
                val p = future.get()
                provider = p
                val preview = Preview.Builder().build()
                preview.setSurfaceProvider(pv.surfaceProvider)
                val analysis = ImageAnalysis.Builder()
                    .setBackpressureStrategy(ImageAnalysis.STRATEGY_KEEP_ONLY_LATEST)
                    .build()
                analysis.setAnalyzer(exec) { img -> analyze(img) }
                p.unbindAll()
                p.bindToLifecycle(act, CameraSelector.DEFAULT_BACK_CAMERA, preview, analysis)
            } catch (e: Exception) {
                Log.e("CameraSession", "Camera failed", e)
            }
        }, ContextCompat.getMainExecutor(act))
    }

    fun stop() {
        stopped = true
        try { provider?.unbindAll() } catch (_: Exception) {}
        exec.shutdown()
    }
}

@OptIn(ExperimentalGetImage::class)
fun ImageProxy.toInputImage(): InputImage? {
    val media = image ?: return null
    return InputImage.fromMediaImage(media, imageInfo.rotationDegrees)
}

/** Labels too generic to prove you're looking at a specific item. */
val GENERIC_LABELS = setOf(
    "Room", "Interior design", "Wall", "Floor", "Flooring", "Ceiling", "Window",
    "Building", "Sky", "Hand", "Finger", "Darkness", "Pattern", "Font", "Rectangle",
    "Circle", "Event", "Fun", "Selfie", "Smile", "Skin", "Person", "Arm", "Leg", "Wood"
)
