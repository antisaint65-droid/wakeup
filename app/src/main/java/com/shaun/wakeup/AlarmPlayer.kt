package com.shaun.wakeup

import android.content.Context
import android.media.AudioAttributes
import android.media.AudioManager
import android.media.MediaPlayer
import android.media.RingtoneManager
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.os.VibrationEffect
import android.os.Vibrator
import android.os.VibratorManager
import android.util.Log
import com.spotify.android.appremote.api.SpotifyAppRemote
import kotlin.math.max
import kotlin.math.roundToInt

/**
 * Plays the alarm: Spotify through the App Remote SDK when possible,
 * otherwise the phone's alarm sound. Ramps the volume up gradually and
 * keeps Spotify playing if someone tries to pause it.
 */
class AlarmPlayer(private val c: Context, private val a: Alarm) {
    private val tag = "AlarmPlayer"
    private val am = c.getSystemService(AudioManager::class.java)
    private val h = Handler(Looper.getMainLooper())
    private var remote: SpotifyAppRemote? = null
    private var mp: MediaPlayer? = null
    private var stopped = false
    private var spotifyPlaying = false
    private val originalVolumes = mutableMapOf<Int, Int>()
    private var rampRunnable: Runnable? = null

    var nowPlaying: String = "Alarm sound"
        private set
    var onNowPlaying: ((String) -> Unit)? = null

    private val vibrator: Vibrator? = if (Build.VERSION.SDK_INT >= 31) {
        c.getSystemService(VibratorManager::class.java)?.defaultVibrator
    } else {
        @Suppress("DEPRECATION")
        c.getSystemService(Vibrator::class.java)
    }

    fun start() {
        if (a.vibrate) {
            vibrator?.vibrate(VibrationEffect.createWaveform(longArrayOf(0, 800, 600), 0))
        }
        val uri = a.spotifyUri
        if (uri != null && SpotifyLink.clientId(c).isNotBlank() && SpotifyLink.isInstalled(c)) {
            startSpotify(uri)
        } else {
            startFallback()
        }
    }

    private fun setNowPlaying(s: String) {
        nowPlaying = s
        onNowPlaying?.invoke(s)
    }

    private fun startSpotify(uri: String) {
        val timeout = Runnable {
            if (!spotifyPlaying && !stopped) {
                Log.w(tag, "Spotify took too long, using fallback")
                startFallback()
            }
        }
        h.postDelayed(timeout, 12_000)
        SpotifyLink.connect(c, false, ok = { r ->
            if (stopped) {
                SpotifyAppRemote.disconnect(r)
                return@connect
            }
            remote = r
            ramp(AudioManager.STREAM_MUSIC)
            val api = r.playerApi
            if (!uri.contains(":track:")) api.setShuffle(a.shuffle)
            api.play(uri)
                .setResultCallback {
                    h.removeCallbacks(timeout)
                    spotifyPlaying = true
                    setNowPlaying(a.spotifyName ?: SpotifyLink.typeName(uri))
                }
                .setErrorCallback { t ->
                    Log.w(tag, "Spotify play failed", t)
                    h.removeCallbacks(timeout)
                    startFallback()
                }
            // If playback gets paused (e.g. from the notification), resume it.
            api.subscribeToPlayerState().setEventCallback { st ->
                if (stopped || mp != null) return@setEventCallback
                val t = st.track
                if (t != null) setNowPlaying("${t.name} — ${t.artist?.name ?: ""}".trimEnd(' ', '—'))
                if (spotifyPlaying && st.isPaused) api.resume()
            }
        }, fail = { t ->
            Log.w(tag, "Spotify connect failed", t)
            h.removeCallbacks(timeout)
            startFallback()
        })
    }

    private fun startFallback() {
        if (stopped || mp != null) return
        // Leave Spotify alone if it lost connection mid-alarm
        remote?.let { try { it.playerApi.pause() } catch (_: Exception) {} }
        spotifyPlaying = false
        setNowPlaying(if (a.spotifyUri != null) "Alarm sound (Spotify unavailable)" else "Alarm sound")
        val uri = RingtoneManager.getActualDefaultRingtoneUri(c, RingtoneManager.TYPE_ALARM)
            ?: RingtoneManager.getDefaultUri(RingtoneManager.TYPE_ALARM)
            ?: RingtoneManager.getDefaultUri(RingtoneManager.TYPE_RINGTONE)
        try {
            mp = MediaPlayer().apply {
                setAudioAttributes(
                    AudioAttributes.Builder()
                        .setUsage(AudioAttributes.USAGE_ALARM)
                        .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
                        .build()
                )
                setDataSource(c, uri)
                isLooping = true
                prepare()
                start()
            }
            ramp(AudioManager.STREAM_ALARM)
        } catch (e: Exception) {
            Log.e(tag, "Fallback sound failed", e)
        }
    }

    private fun ramp(stream: Int) {
        rampRunnable?.let { h.removeCallbacks(it) }
        val maxVol = am.getStreamMaxVolume(stream)
        val target = max(1, (maxVol * a.volume / 100f).roundToInt())
        if (stream !in originalVolumes) originalVolumes[stream] = am.getStreamVolume(stream)
        val steps = max(1, a.rampSeconds)
        var i = 0
        val r = object : Runnable {
            override fun run() {
                if (stopped) return
                i++
                val v = 1 + (target - 1) * i.coerceAtMost(steps) / steps
                try { am.setStreamVolume(stream, v, 0) } catch (_: Exception) {}
                if (i < steps) h.postDelayed(this, 1000)
            }
        }
        rampRunnable = r
        if (a.rampSeconds == 0) {
            try { am.setStreamVolume(stream, target, 0) } catch (_: Exception) {}
        } else {
            h.post(r)
        }
    }

    fun stop() {
        if (stopped) return
        stopped = true
        h.removeCallbacksAndMessages(null)
        vibrator?.cancel()
        mp?.let { try { it.stop() } catch (_: Exception) {}; it.release() }
        mp = null
        remote?.let { r ->
            try { r.playerApi.pause() } catch (_: Exception) {}
            // Give the pause command a moment to reach Spotify before disconnecting
            h.postDelayed({ SpotifyAppRemote.disconnect(r) }, 1500)
        }
        // Restore volumes after Spotify has paused
        h.postDelayed({
            originalVolumes.forEach { (s, v) -> try { am.setStreamVolume(s, v, 0) } catch (_: Exception) {} }
        }, 800)
    }
}
