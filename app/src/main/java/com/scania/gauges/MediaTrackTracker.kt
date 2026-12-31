package com.scania.gauges

import android.content.BroadcastReceiver
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.media.MediaMetadata
import android.media.session.MediaSessionManager
import android.os.Build
import android.provider.Settings
import java.util.Locale
import java.util.concurrent.CopyOnWriteArrayList

class MediaTrackTracker(private val ctx: Context) {

    @Volatile private var started = false
    @Volatile private var currentText: String = ""
    @Volatile private var lastSentText: String = ""
    @Volatile private var lastSendMs: Long = 0L
    @Volatile private var lastPollMs: Long = 0L

    @Volatile var lastSourceDebug: String = "нет данных"
        private set

    private val sniffHistory = CopyOnWriteArrayList<String>()

    fun addSniffLog(msg: String) {
        val safeMsg = if (msg.length > 100) msg.substring(0, 100) else msg
        if (sniffHistory.lastOrNull() == safeMsg) return
        sniffHistory.add(safeMsg)
        while (sniffHistory.size > 10) {
            try { sniffHistory.removeAt(0) } catch (_: Exception) { break }
        }
    }

    fun getSniffDump(): String =
        if (sniffHistory.isEmpty()) "— пока пусто (переключите трек/радио) —"
        else sniffHistory.joinToString("\n")

    fun clearSniffDump() {
        sniffHistory.clear()
    }

    fun onNotificationMedia(artist: String?, title: String?, pkg: String?) {
        val combined = formatArtistTitle(artist, title) ?: return
        if (combined == currentText) return
        val shortPkg = pkg?.substringAfterLast('.') ?: "?"
        addSniffLog("[Notif:$shortPkg] $combined")
        updateMedia(combined, "Notif($shortPkg)")
    }

    private fun formatArtistTitle(artist: String?, title: String?): String? {
        val t = title?.trim().orEmpty()
        if (t.isEmpty()) return null
        val a = artist?.trim().orEmpty()
        return if (a.isNotEmpty() && !t.contains(a, ignoreCase = true)) "$a - $t" else t
    }

    private val receiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context?, intent: Intent?) {
            val act = intent?.action ?: return
            val extras = intent.extras ?: return

            val dump = try {
                extras.keySet().take(6).joinToString(", ") { k -> "$k=${extras.get(k)}" }
            } catch (_: Exception) { "extras" }
            addSniffLog("[Intent] ${act.substringAfterLast('.')}: $dump")

            val freqStr = extractRadioFreq(extras)
            val rdsStr = extras.getString("ps") ?: extras.getString("rds")
                ?: extras.getString("station") ?: extras.getString("radio_name")

            if (!freqStr.isNullOrEmpty()) {
                val label = if (!rdsStr.isNullOrBlank()) "$freqStr - ${rdsStr.trim()}" else freqStr
                updateMedia(label, "RadioIntent")
                return
            }

            val track = extras.getString("track") ?: extras.getString("title")
                ?: extras.getString("song") ?: extras.getString("music_title")
            val artist = extras.getString("artist") ?: extras.getString("singer")
                ?: extras.getString("music_artist")

            val combined = formatArtistTitle(artist, track)
            if (combined != null) updateMedia(combined, "MusicIntent")
        }
    }

    private fun extractRadioFreq(extras: android.os.Bundle): String? {
        val keys = listOf("freq", "frequency", "radio_freq", "cur_freq", "band_freq")
        for (k in keys) {
            if (!extras.containsKey(k)) continue
            val raw = extras.get(k) ?: continue
            val f = when (raw) {
                is Number -> raw.toFloat()
                is String -> raw.trim().replace(",", ".").toFloatOrNull()
                else -> null
            }
            if (f != null && f > 50f) return formatFreqNum(f)
        }
        return null
    }

    private fun formatFreqNum(v: Float): String = when {
        v in 60f..110f -> String.format(Locale.US, "FM %.1f", v)
        v in 8700f..10800f -> String.format(Locale.US, "FM %.1f", v / 100f)
        v in 87000f..108000f -> String.format(Locale.US, "FM %.1f", v / 1000f)
        v in 500f..1700f -> String.format(Locale.US, "AM %.0f", v)
        else -> ""
    }

    private fun updateMedia(raw: String, sourceTag: String) {
        var clean = raw.replace("|", "-").replace("\r", " ").replace("\n", " ").trim()
        if (clean.length > 42) clean = clean.substring(0, 42).trim()
        if (clean.isEmpty()) return
        currentText = clean
        lastSourceDebug = "$sourceTag -> $clean"
    }

    fun start() {
        if (started) return
        val filter = IntentFilter().apply {
            addAction("com.android.music.metachanged")
            addAction("com.android.music.playstatechanged")
            addAction("com.android.bluetooth.avrcp.metachanged")
            addAction("com.xyauto.broadcast.music")
            addAction("com.xyauto.broadcast.radio")
            addAction("com.allwinner.radio.ACTION_FREQ_CHANGE")
            addAction("com.syu.ms.radio")
            addAction("com.syu.ms.music")
            addAction("com.ts.main.radio")
            addAction("com.ts.main.music")
            addAction("action.music.info")
            addAction("action.radio.info")
        }
        try {
            if (Build.VERSION.SDK_INT >= 33) ctx.registerReceiver(receiver, filter, Context.RECEIVER_EXPORTED)
            else ctx.registerReceiver(receiver, filter)
            started = true
        } catch (_: Exception) {}
    }

    fun stop() {
        if (!started) return
        try { ctx.unregisterReceiver(receiver) } catch (_: Exception) {}
        started = false
    }

    fun tick(esp: EspSerialClient?) {
        val now = System.currentTimeMillis()
        if (now - lastPollMs >= 1000L) {
            lastPollMs = now
            pollMediaSessions()
            pollSystemSettings()
        }

        val client = esp ?: return
        val txt = currentText
        if (txt.isEmpty()) return

        if (txt != lastSentText || (now - lastSendMs >= 4000L)) {
            lastSentText = txt
            lastSendMs = now
            client.sendLine("TXT:0|0|$txt")
        }
    }

    private fun pollSystemSettings() {
        val cr = ctx.contentResolver
        val sysKeys = listOf(
            "xy_radio_freq", "radio_freq", "cur_radio_freq",
            "xy_music_title", "music_title", "bt_music_title", "cur_music_info"
        )
        for (key in sysKeys) {
            val v = try { Settings.System.getString(cr, key) } catch (_: Exception) { null }
            if (!v.isNullOrBlank()) {
                val trimmed = v.trim()
                val f = trimmed.replace(",", ".").toFloatOrNull()
                val formatted = if (f != null && f > 50f) formatFreqNum(f) else trimmed
                if (formatted.isNotEmpty() && formatted != currentText) {
                    addSniffLog("[SysSet:$key] $formatted")
                    updateMedia(formatted, "SysSet($key)")
                }
                break
            }
        }
    }

    private fun pollMediaSessions() {
        if (Build.VERSION.SDK_INT < 21) return
        try {
            val msm = ctx.getSystemService(Context.MEDIA_SESSION_SERVICE) as? MediaSessionManager ?: return
            val comp = ComponentName(ctx, MediaNotificationListener::class.java)
            val controllers = msm.getActiveSessions(comp)
            for (c in controllers) {
                val meta = c.metadata ?: continue
                val title = meta.getString(MediaMetadata.METADATA_KEY_TITLE)
                val artist = meta.getString(MediaMetadata.METADATA_KEY_ARTIST)
                val combined = formatArtistTitle(artist, title)
                if (combined != null) {
                    if (combined != currentText) {
                        val pkg = c.packageName.substringAfterLast('.')
                        addSniffLog("[Session:$pkg] $combined")
                        updateMedia(combined, "Session($pkg)")
                    }
                    break
                }
            }
        } catch (_: SecurityException) {
        } catch (_: Exception) {}
    }
}

