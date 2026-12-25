package com.scania.gauges

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.provider.Settings

class BrightnessController(private val ctx: Context) {

    fun canWrite(): Boolean =
        if (Build.VERSION.SDK_INT >= 23) Settings.System.canWrite(ctx) else true

    fun requestWritePermission() {
        if (Build.VERSION.SDK_INT >= 23 && !Settings.System.canWrite(ctx)) {
            val intent = Intent(Settings.ACTION_MANAGE_WRITE_SETTINGS).apply {
                data = Uri.parse("package:${ctx.packageName}")
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            ctx.startActivity(intent)
        }
    }

    fun setBrightnessPercent(percent: Int) {
        if (!canWrite()) return
        val p = percent.coerceIn(0, 100)
        val value = (p * 255 / 100).coerceIn(1, 255)
        try {
            Settings.System.putInt(
                ctx.contentResolver,
                Settings.System.SCREEN_BRIGHTNESS_MODE,
                Settings.System.SCREEN_BRIGHTNESS_MODE_MANUAL
            )
            Settings.System.putInt(
                ctx.contentResolver,
                Settings.System.SCREEN_BRIGHTNESS,
                value
            )
        } catch (_: Exception) {}
    }

    fun getBrightnessPercent(): Int {
        return try {
            val value = Settings.System.getInt(
                ctx.contentResolver,
                Settings.System.SCREEN_BRIGHTNESS, 128
            )
            (value * 100 / 255).coerceIn(0, 100)
        } catch (_: Exception) { 50 }
    }
}