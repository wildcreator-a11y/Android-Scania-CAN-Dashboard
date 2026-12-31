package com.scania.gauges

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.os.Build

class BootReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent?) {
        val act = intent?.action ?: return
        if (act == Intent.ACTION_BOOT_COMPLETED ||
            act == "android.intent.action.QUICKBOOT_POWERON" ||
            act == "com.htc.intent.action.QUICKBOOT_POWERON") {

            val settings = AppSettings(context)
            if (!settings.autoStartOnBoot) return

            val svcIntent = Intent(context, CanForegroundService::class.java)
            if (Build.VERSION.SDK_INT >= 26) context.startForegroundService(svcIntent)
            else context.startService(svcIntent)

            if (settings.autoOpenUiOnBoot) {
                val uiIntent = Intent(context, MainActivity::class.java).apply {
                    addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP)
                }
                try { context.startActivity(uiIntent) } catch (_: Exception) {}
            }
        }
    }
}
