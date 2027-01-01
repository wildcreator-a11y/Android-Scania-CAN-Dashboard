package com.scania.gauges

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.location.Location
import android.location.LocationListener
import android.location.LocationManager
import android.os.Bundle
import android.os.Looper
import androidx.core.content.ContextCompat

class LocationClient(
    private val ctx: Context,
    private val onAlt: (Float) -> Unit
) {
    private val lm = ctx.getSystemService(Context.LOCATION_SERVICE) as LocationManager
    @Volatile private var listening = false

    private val listener = object : LocationListener {
        override fun onLocationChanged(location: Location) {
            if (location.hasAltitude()) {
                onAlt(location.altitude.toFloat())
            }
        }
        @Suppress("DEPRECATION")
        override fun onStatusChanged(provider: String?, status: Int, extras: Bundle?) {}
        override fun onProviderEnabled(provider: String) {}
        override fun onProviderDisabled(provider: String) {}
    }

    fun hasPermission(): Boolean =
        ContextCompat.checkSelfPermission(ctx, Manifest.permission.ACCESS_FINE_LOCATION) ==
                PackageManager.PERMISSION_GRANTED

    fun start() {
        if (listening || !hasPermission()) return
        val providers = listOf(LocationManager.GPS_PROVIDER, LocationManager.NETWORK_PROVIDER)
        for (p in providers) {
            try {
                if (lm.isProviderEnabled(p)) {
                    lm.requestLocationUpdates(p, 1000L, 0f, listener, Looper.getMainLooper())
                }
            } catch (_: Exception) {}
        }
        listening = true
    }

	fun ensureActive() {
	    if (!hasPermission()) return
	    try {
	        val last = lm.getLastKnownLocation(LocationManager.GPS_PROVIDER)
	        if (last != null && last.hasAltitude()) {
	            onAlt(last.altitude.toFloat())
	        }
	    } catch (_: Exception) {}
	}


    fun stop() {
        if (!listening) return
        try { lm.removeUpdates(listener) } catch (_: Exception) {}
        listening = false
    }
}