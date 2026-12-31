package com.scania.gauges

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject
import java.io.File

object BackupManager {

    fun backupFile(ctx: Context): File {
        val dir = ctx.getExternalFilesDir(null) ?: ctx.filesDir
        if (!dir.exists()) dir.mkdirs()
        return File(dir, "scania_backup.json")
    }

    fun exportAll(app: App): File {
        val root = JSONObject()
        root.put("version", 4)

        val st = app.settings
        val sObj = JSONObject().apply {
            put("esp_vid", st.espVendorId); put("esp_pid", st.espProductId)
            put("can_vid", st.canVendorId); put("can_pid", st.canProductId)
            put("can_bitrate", st.canBitrateKbps); put("can_enabled", st.canEnabled)
            put("esp_tx_interval", st.espTxIntervalMs)
            put("fuel_switch_speed", st.fuelSwitchSpeedKmh.toDouble())
            put("eye_widget_enabled", st.eyeWidgetEnabled)
            put("eye_widget_x", st.eyeWidgetX); put("eye_widget_y", st.eyeWidgetY)
            put("auto_brightness", st.autoBrightness)
            put("night_mode_action_enabled", st.nightModeActionEnabled)
            put("night_blackout_enabled", st.nightBlackoutEnabled)
            put("auto_start_boot", st.autoStartOnBoot)
            put("auto_open_ui_boot", st.autoOpenUiOnBoot)
            put("background_style", st.backgroundStyle)
            put("brightness_map", st.brightnessMapRaw)
        }
        root.put("settings", sObj)

        val gArr = JSONArray()
        app.gaugeStore.all().forEach { gArr.put(it.toJson()) }
        root.put("gauges", gArr)

        val sigArr = JSONArray()
        app.store.all().forEach { sigArr.put(it.toJson()) }
        root.put("signals", sigArr)

        root.put("trips", app.tripStore.exportAllJson())

        val file = backupFile(app)
        file.writeText(root.toString(2), Charsets.UTF_8)
        return file
    }

    fun importFromString(app: App, jsonText: String): Boolean {
        return try {
            val root = JSONObject(jsonText)
            root.optJSONObject("settings")?.let { s ->
                val st = app.settings
                st.espVendorId = s.optInt("esp_vid", st.espVendorId)
                st.espProductId = s.optInt("esp_pid", st.espProductId)
                st.canVendorId = s.optInt("can_vid", st.canVendorId)
                st.canProductId = s.optInt("can_pid", st.canProductId)
                st.canBitrateKbps = s.optInt("can_bitrate", st.canBitrateKbps)
                st.canEnabled = s.optBoolean("can_enabled", st.canEnabled)
                st.espTxIntervalMs = s.optInt("esp_tx_interval", st.espTxIntervalMs)
                st.fuelSwitchSpeedKmh = s.optDouble("fuel_switch_speed", st.fuelSwitchSpeedKmh.toDouble()).toFloat()
                st.eyeWidgetEnabled = s.optBoolean("eye_widget_enabled", st.eyeWidgetEnabled)
                st.eyeWidgetX = s.optInt("eye_widget_x", st.eyeWidgetX)
                st.eyeWidgetY = s.optInt("eye_widget_y", st.eyeWidgetY)
                st.autoBrightness = s.optBoolean("auto_brightness", st.autoBrightness)
                st.nightModeActionEnabled = s.optBoolean("night_mode_action_enabled", st.nightModeActionEnabled)
                st.nightBlackoutEnabled = s.optBoolean("night_blackout_enabled", st.nightBlackoutEnabled)
                st.autoStartOnBoot = s.optBoolean("auto_start_boot", st.autoStartOnBoot)
                st.autoOpenUiOnBoot = s.optBoolean("auto_open_ui_boot", st.autoOpenUiOnBoot)
                st.backgroundStyle = s.optString("background_style", st.backgroundStyle)
                st.brightnessMapRaw = s.optString("brightness_map", st.brightnessMapRaw)
            }

            root.optJSONArray("signals")?.let { arr ->
                val list = ArrayList<SignalDef>(arr.length())
                for (i in 0 until arr.length()) list.add(SignalDef.fromJson(arr.getJSONObject(i)))
                if (list.isNotEmpty()) app.store.replaceAll(list)
            }

            root.optJSONArray("gauges")?.let { arr ->
                val existingIds = app.gaugeStore.all().map { it.id }
                for (id in existingIds) app.gaugeStore.remove(id)
                for (i in 0 until arr.length()) {
                    app.gaugeStore.upsert(GaugeConfig.fromJson(arr.getJSONObject(i)))
                }
                app.gaugeStore.save()
            }

            root.optJSONObject("trips")?.let { t ->
                app.tripStore.importAllJson(t)
            }

            app.overlayManager.syncWidgets()
            true
        } catch (_: Exception) {
            false
        }
    }
}
