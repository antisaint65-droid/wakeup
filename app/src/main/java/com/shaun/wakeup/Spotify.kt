package com.shaun.wakeup

import android.content.Context
import android.os.Handler
import android.os.Looper
import com.spotify.android.appremote.api.ConnectionParams
import com.spotify.android.appremote.api.Connector
import com.spotify.android.appremote.api.SpotifyAppRemote
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder

object SpotifyLink {
    const val REDIRECT = "wakeup://callback"
    const val PACKAGE = "com.shaun.wakeup"
    const val SHA1 = "D9:B0:29:E9:60:98:D2:20:75:3A:85:4B:BA:93:77:D5:E5:30:35:0E"

    private fun prefs(c: Context) = c.getSharedPreferences("settings", Context.MODE_PRIVATE)
    fun clientId(c: Context) = (prefs(c).getString("client_id", "") ?: "").trim()
    fun setClientId(c: Context, id: String) = prefs(c).edit().putString("client_id", id.trim()).apply()
    fun isAuthorized(c: Context) = prefs(c).getBoolean("authorized", false)
    fun setAuthorized(c: Context, b: Boolean) = prefs(c).edit().putBoolean("authorized", b).apply()

    fun isInstalled(c: Context) = SpotifyAppRemote.isSpotifyInstalled(c)

    fun connect(
        c: Context,
        showAuth: Boolean,
        ok: (SpotifyAppRemote) -> Unit,
        fail: (Throwable) -> Unit
    ) {
        val id = clientId(c)
        if (id.isBlank()) {
            fail(IllegalStateException("Add your Spotify Client ID in Settings first."))
            return
        }
        if (!isInstalled(c)) {
            fail(IllegalStateException("The Spotify app isn't installed."))
            return
        }
        val params = ConnectionParams.Builder(id)
            .setRedirectUri(REDIRECT)
            .showAuthView(showAuth)
            .build()
        SpotifyAppRemote.connect(c, params, object : Connector.ConnectionListener {
            override fun onConnected(r: SpotifyAppRemote) {
                setAuthorized(c, true)
                ok(r)
            }
            override fun onFailure(t: Throwable) = fail(t)
        })
    }

    private val uriRx = Regex("spotify:(track|album|playlist|artist|show|episode):[A-Za-z0-9]+")
    private val urlRx = Regex("open\\.spotify\\.com/(?:intl-[A-Za-z-]+/)?(?:embed/)?(track|album|playlist|artist|show|episode)/([A-Za-z0-9]+)")

    fun parse(text: String): String? {
        uriRx.find(text)?.let { return it.value }
        urlRx.find(text)?.let { return "spotify:${it.groupValues[1]}:${it.groupValues[2]}" }
        return null
    }

    fun toWebUrl(uri: String): String {
        val p = uri.split(":")
        return if (p.size >= 3) "https://open.spotify.com/${p[1]}/${p[2]}" else uri
    }

    fun typeName(uri: String) = uri.split(":").getOrNull(1)?.replaceFirstChar { it.uppercase() } ?: "Spotify"

    /** Turns any pasted text (incl. spotify.link short links) into a spotify: URI and a title. */
    fun resolve(text: String, cb: (uri: String?, name: String?) -> Unit) {
        val main = Handler(Looper.getMainLooper())
        Thread {
            var uri = parse(text)
            if (uri == null) {
                val short = Regex("https?://(spotify\\.link|spotify\\.app\\.link)/\\S+").find(text)?.value
                if (short != null) uri = followShortLink(short)
            }
            val name = uri?.let { fetchTitle(it) }
            main.post { cb(uri, name) }
        }.start()
    }

    private fun followShortLink(url: String): String? {
        var current = url
        repeat(6) {
            try {
                val conn = (URL(current).openConnection() as HttpURLConnection).apply {
                    instanceFollowRedirects = false
                    connectTimeout = 8000
                    readTimeout = 8000
                    setRequestProperty("User-Agent", "Mozilla/5.0 (Linux; Android 14)")
                }
                val code = conn.responseCode
                val loc = conn.getHeaderField("Location")
                parse(loc ?: "")?.let { return it }
                if (code in 300..399 && loc != null) {
                    current = URL(URL(current), loc).toString()
                    conn.disconnect()
                } else {
                    val body = conn.inputStream.bufferedReader().use { r -> r.readText() }
                    conn.disconnect()
                    return parse(body)
                }
            } catch (e: Exception) {
                return null
            }
        }
        return null
    }

    private fun fetchTitle(uri: String): String? = try {
        val u = "https://open.spotify.com/oembed?url=" + URLEncoder.encode(toWebUrl(uri), "UTF-8")
        val conn = (URL(u).openConnection() as HttpURLConnection).apply {
            connectTimeout = 8000; readTimeout = 8000
        }
        val json = conn.inputStream.bufferedReader().use { it.readText() }
        conn.disconnect()
        JSONObject(json).optString("title").ifBlank { null }
    } catch (e: Exception) {
        null
    }
}
