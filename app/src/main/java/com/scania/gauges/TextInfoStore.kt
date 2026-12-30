package com.scania.gauges

import android.content.Context

class TextInfoStore(ctx: Context) {
    private val prefs = ctx.getSharedPreferences("scania_text_info", Context.MODE_PRIVATE)

    var vin: String
        get() = prefs.getString("vin", "") ?: ""
        set(v) = prefs.edit().putString("vin", v).apply()

    var vinRaw: String
        get() = prefs.getString("vin_raw", "") ?: ""
        set(v) = prefs.edit().putString("vin_raw", v).apply()

    var driverCard: String
        get() = prefs.getString("driver_card", "") ?: ""
        set(v) = prefs.edit().putString("driver_card", v).apply()

    var driverCardRaw: String
        get() = prefs.getString("driver_card_raw", "") ?: ""
        set(v) = prefs.edit().putString("driver_card_raw", v).apply()
}