package com.scania.gauges

import android.content.Context

class AppSettings(ctx: Context) {
    private val prefs = ctx.getSharedPreferences("scania_settings", Context.MODE_PRIVATE)

    var espVendorId: Int
        get() = prefs.getInt("esp_vid", -1)
        set(v) = prefs.edit().putInt("esp_vid", v).apply()

    var espProductId: Int
        get() = prefs.getInt("esp_pid", -1)
        set(v) = prefs.edit().putInt("esp_pid", v).apply()

    var canVendorId: Int
        get() = prefs.getInt("can_vid", -1)
        set(v) = prefs.edit().putInt("can_vid", v).apply()

    var canProductId: Int
        get() = prefs.getInt("can_pid", -1)
        set(v) = prefs.edit().putInt("can_pid", v).apply()

    var canBitrateKbps: Int
        get() = prefs.getInt("can_bitrate", 250)
        set(v) = prefs.edit().putInt("can_bitrate", v).apply()

    var canEnabled: Boolean
        get() = prefs.getBoolean("can_enabled", true)
        set(v) = prefs.edit().putBoolean("can_enabled", v).apply()

    var espTxIntervalMs: Int
        get() = prefs.getInt("esp_tx_interval", 200)
        set(v) = prefs.edit().putInt("esp_tx_interval", v).apply()

    var fuelSwitchSpeedKmh: Float
        get() = prefs.getFloat("fuel_switch_speed", 15.0f)
        set(v) = prefs.edit().putFloat("fuel_switch_speed", v).apply()

    var eyeWidgetEnabled: Boolean
        get() = prefs.getBoolean("eye_widget_enabled", true)
        set(v) = prefs.edit().putBoolean("eye_widget_enabled", v).apply()

    var eyeWidgetX: Int
        get() = prefs.getInt("eye_widget_x", 20)
        set(v) = prefs.edit().putInt("eye_widget_x", v).apply()

    var eyeWidgetY: Int
        get() = prefs.getInt("eye_widget_y", 180)
        set(v) = prefs.edit().putInt("eye_widget_y", v).apply()

    var autoBrightness: Boolean
        get() = prefs.getBoolean("auto_brightness", false)
        set(v) = prefs.edit().putBoolean("auto_brightness", v).apply()

    var nightModeActionEnabled: Boolean
        get() = prefs.getBoolean("night_mode_action_enabled", true)
        set(v) = prefs.edit().putBoolean("night_mode_action_enabled", v).apply()

    var nightBlackoutEnabled: Boolean
        get() = prefs.getBoolean("night_blackout_enabled", true)
        set(v) = prefs.edit().putBoolean("night_blackout_enabled", v).apply()

    var autoStartOnBoot: Boolean
        get() = prefs.getBoolean("auto_start_boot", true)
        set(v) = prefs.edit().putBoolean("auto_start_boot", v).apply()

    var autoOpenUiOnBoot: Boolean
        get() = prefs.getBoolean("auto_open_ui_boot", false)
        set(v) = prefs.edit().putBoolean("auto_open_ui_boot", v).apply()

    var backgroundStyle: String
        get() = prefs.getString("background_style", "scania") ?: "scania"
        set(v) = prefs.edit().putString("background_style", v).apply()

    var brightnessMapRaw: String
        get() = prefs.getString("brightness_map",
            "2:40,4:60,8:80,14:100,22:120,32:140,44:160,58:180,76:210,100:240") ?: ""
        set(v) = prefs.edit().putString("brightness_map", v).apply()

    fun brightnessMap(): Map<Int, Int> {
        val out = LinkedHashMap<Int, Int>()
        brightnessMapRaw.split(',').forEach { part ->
            val kv = part.trim().split(':')
            if (kv.size == 2) {
                val k = kv[0].toIntOrNull() ?: return@forEach
                val v = kv[1].toIntOrNull() ?: return@forEach
                out[k] = v.coerceIn(0, 255)
            }
        }
        return out
    }

    fun saveBrightnessMap(map: Map<Int, Int>) {
        brightnessMapRaw = map.entries.joinToString(",") { "${it.key}:${it.value}" }
    }

    fun minBrightnessRaw(): Int {
        val map = brightnessMap()
        if (map.isEmpty()) return 20
        return (map[2] ?: map.values.minOrNull() ?: 20).coerceIn(1, 255)
    }

    fun canBrp(): Int = when (canBitrateKbps) {
        125 -> 48
        250 -> 24
        500 -> 12
        1000 -> 6
        else -> 24
    }
}
