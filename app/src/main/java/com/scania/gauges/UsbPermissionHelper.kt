package com.scania.gauges

import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.hardware.usb.UsbDevice
import android.hardware.usb.UsbManager
import android.os.Build

object UsbPermissionHelper {
    private const val ACTION = "com.scania.gauges.USB_PERMISSION"
    private const val REQ_CODE = 1

    fun request(mgr: UsbManager, dev: UsbDevice, ctx: Context, onResult: (Boolean) -> Unit) {
        val receiver = object : BroadcastReceiver() {
            override fun onReceive(c: Context, i: Intent) {
                if (i.action != ACTION) return
                val granted = i.getBooleanExtra(UsbManager.EXTRA_PERMISSION_GRANTED, false)
                try { c.unregisterReceiver(this) } catch (_: Exception) {}
                onResult(granted)
            }
        }
        val filter = IntentFilter(ACTION)
        if (Build.VERSION.SDK_INT >= 33) {
            ctx.registerReceiver(receiver, filter, Context.RECEIVER_NOT_EXPORTED)
        } else {
            ctx.registerReceiver(receiver, filter)
        }
        val flags = PendingIntent.FLAG_UPDATE_CURRENT or
                if (Build.VERSION.SDK_INT >= 31) PendingIntent.FLAG_MUTABLE else 0
        val pi = PendingIntent.getBroadcast(
            ctx, REQ_CODE,
            Intent(ACTION).setPackage(ctx.packageName),
            flags
        )
        mgr.requestPermission(dev, pi)
    }
}