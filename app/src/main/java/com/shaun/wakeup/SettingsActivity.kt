package com.shaun.wakeup

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.text.InputType
import android.widget.EditText
import android.widget.ScrollView
import android.widget.Toast
import androidx.appcompat.app.AppCompatActivity
import com.spotify.android.appremote.api.SpotifyAppRemote

class SettingsActivity : AppCompatActivity() {

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val status = label(statusText(), 15f, if (SpotifyLink.isAuthorized(this)) Pal.GREEN else Pal.MUTED)
        val idField = EditText(this).apply {
            setText(SpotifyLink.clientId(this@SettingsActivity))
            hint = "Paste your Client ID"
            setTextColor(Pal.TEXT)
            setHintTextColor(Pal.MUTED)
            inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS
            background = rounded(Pal.CARD2, dp(12).toFloat())
            setPadding(dp(14), dp(12), dp(14), dp(12))
        }

        val content = vbox(20) {
            add(label("Settings", 30f, bold = true))
            add(card {
                add(label("Spotify setup (one time)", 20f, bold = true))
                add(label(
                    "1. Open the Spotify Developer Dashboard and log in.\n" +
                        "2. Tap Create app. Any name works (e.g. WakeUp).\n" +
                        "3. Add the Redirect URI below, tick \"Android\", and save.\n" +
                        "4. In the app's settings, add the Android package name and SHA-1 below.\n" +
                        "5. Copy the app's Client ID and paste it here.\n" +
                        "6. Tap Connect Spotify and approve.",
                    15f, Pal.MUTED
                ), top = 8)
                add(btn("Open Developer Dashboard", Pal.GREEN) {
                    startActivity(Intent(Intent.ACTION_VIEW, Uri.parse("https://developer.spotify.com/dashboard")))
                }, top = 12)
                copyRow("Redirect URI", SpotifyLink.REDIRECT)
                copyRow("Package name", SpotifyLink.PACKAGE)
                copyRow("SHA-1", SpotifyLink.SHA1)
                add(label("Client ID", 14f, Pal.MUTED), top = 16)
                add(idField, top = 4)
                add(btn("Save & connect Spotify") {
                    SpotifyLink.setClientId(this@SettingsActivity, idField.text.toString())
                    SpotifyLink.setAuthorized(this@SettingsActivity, false)
                    status.text = "Connecting…"
                    status.setTextColor(Pal.MUTED)
                    SpotifyLink.connect(this@SettingsActivity, true, ok = { r ->
                        status.text = statusText()
                        status.setTextColor(Pal.GREEN)
                        SpotifyAppRemote.disconnect(r)
                    }, fail = { t ->
                        status.text = "Couldn't connect: ${t.message ?: t.javaClass.simpleName}\n\n" +
                            "Check the Client ID, the SHA-1 and package name in the dashboard, and that you're logged in to the Spotify app."
                        status.setTextColor(Pal.DANGER)
                    })
                }, top = 12)
                add(status, top = 12)
            })
            add(card {
                add(label("How it works", 20f, bold = true))
                add(label(
                    "When an alarm goes off, WakeUp tells the Spotify app to play your song or playlist and slowly turns the volume up. " +
                        "If Spotify can't start (no internet, logged out), it plays your phone's alarm sound instead, so you always wake up.\n\n" +
                        "Spotify plays at media volume. If you use Do Not Disturb, allow media or alarms through it.",
                    15f, Pal.MUTED
                ), top = 8)
            }, top = 16)
        }
        setContentView(ScrollView(this).apply {
            setBackgroundColor(Pal.BG)
            addView(content)
        })
    }

    private fun statusText() =
        if (SpotifyLink.isAuthorized(this)) "Spotify connected ✓" else "Not connected yet"

    private fun android.widget.LinearLayout.copyRow(name: String, value: String) {
        add(hbox {
            add(vbox {
                add(label(name, 13f, Pal.MUTED))
                add(label(value, 14f).apply { setTextIsSelectable(true) })
            }, w = 0, weight = 1f)
            add(btn("Copy", Pal.CARD2, Pal.TEXT) {
                getSystemService(ClipboardManager::class.java)
                    .setPrimaryClip(ClipData.newPlainText(name, value))
                Toast.makeText(this@SettingsActivity, "$name copied", Toast.LENGTH_SHORT).show()
            }, w = WRAP)
        }, top = 12)
    }
}
