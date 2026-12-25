package com.scania.gauges

import android.content.Context

class AppSettings(ctx: Context) {
    private val prefs = ctx.getSharedPreferences("scania_settings", Context.MODE_PRIVATE)

    var espVendorId: Int
        get() = prefs.getInt("esp_vid", 0x1A86)
        set(v) = prefs.edit().putInt("esp_vid", v).apply()

    var espProductId: Int
        get() = prefs.getInt("esp_pid", 0x7523)
        set(v) = prefs.edit().putInt("esp_pid", v).apply()

    var canVendorId: Int
        get() = prefs.getInt("can_vid", 0x1D50)
        set(v) = prefs.edit().putInt("can_vid", v).apply()

    var canProductId: Int
        get() = prefs.getInt("can_pid", 0x606F)
        set(v) = prefs.edit().putInt("can_pid", v).apply()

    var canBitrateKbps: Int
        get() = prefs.getInt("can_bitrate", 250)
        set(v) = prefs.edit().putInt("can_bitrate", v).apply()

    var canEnabled: Boolean
        get() = prefs.getBoolean("can_enabled", true)
        set(v) = prefs.edit().putBoolean("can_enabled", v).apply()

    /** brp для 48 МГц при 8 tq: brp = 6000 / kbps */
    fun canBrp(): Int = when (canBitrateKbps) {
        125 -> 48
        250 -> 24
        500 -> 12
        1000 -> 6
        else -> 24
    }
}