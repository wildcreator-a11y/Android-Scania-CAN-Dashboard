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

   var autoBrightness: Boolean
        get() = prefs.getBoolean("auto_brightness", false)
        set(v) = prefs.edit().putBoolean("auto_brightness", v).apply()

   var brightnessMin: Int
        get() = prefs.getInt("brightness_min", 20)
        set(v) = prefs.edit().putInt("brightness_min", v).apply()

   var brightnessMax: Int
        get() = prefs.getInt("brightness_max", 90)
        set(v) = prefs.edit().putInt("brightness_max", v).apply()

    fun canBrp(): Int = when (canBitrateKbps) {
        125 -> 48
        250 -> 24
        500 -> 12
        1000 -> 6
        else -> 24
    }
}