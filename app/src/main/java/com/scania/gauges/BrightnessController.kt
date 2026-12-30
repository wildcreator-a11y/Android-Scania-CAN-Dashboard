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

    /** Устанавливает режим «ручная яркость» один раз, чтобы не мигало. */
    fun ensureManualMode() {
        if (!canWrite()) return
        try {
            val cur = Settings.System.getInt(
                ctx.contentResolver,
                Settings.System.SCREEN_BRIGHTNESS_MODE,
                Settings.System.SCREEN_BRIGHTNESS_MODE_AUTOMATIC
            )
            if (cur != Settings.System.SCREEN_BRIGHTNESS_MODE_MANUAL) {
                Settings.System.putInt(
                    ctx.contentResolver,
                    Settings.System.SCREEN_BRIGHTNESS_MODE,
                    Settings.System.SCREEN_BRIGHTNESS_MODE_MANUAL
                )
            }
        } catch (_: Exception) {}
    }

    fun setBrightnessRaw(value: Int) {
        if (!canWrite()) return
        val v = value.coerceIn(0, 255)
        try {
            ensureManualMode()
            Settings.System.putInt(
                ctx.contentResolver,
                Settings.System.SCREEN_BRIGHTNESS,
                v
            )
        } catch (_: Exception) {}
    }

    fun getBrightnessRaw(): Int =
        try {
            Settings.System.getInt(ctx.contentResolver,
                Settings.System.SCREEN_BRIGHTNESS, 128)
        } catch (_: Exception) { 128 }
}