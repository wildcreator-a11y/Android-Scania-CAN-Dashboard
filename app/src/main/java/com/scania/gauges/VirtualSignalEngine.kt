package com.scania.gauges

import kotlin.math.abs
import kotlin.math.pow

class VirtualSignalEngine(private val repo: TelemetryRepository) {

    private var p0Kpa = 101.325f
    private var lastBaroAlt: Float? = null

    fun onTick(switchSpeedKmh: Float = 15.0f) {
        val spd = repo.get("can.speed") ?: repo.get("esp.spd") ?: 0f

        // 1. Расход топлива: ниже порога скорости -> л/ч, выше порога -> л/100км
        val fuelRateLh = repo.get("can.fuel_rate")
        if (fuelRateLh != null) {
            val valOut = if (spd >= switchSpeedKmh && spd > 1.0f) {
                (fuelRateLh * 100.0f / spd).coerceIn(0f, 250f)
            } else {
                fuelRateLh.coerceAtLeast(0f)
            }
            repo.put("virt.fuel_l100km", valOut)
        }

        // 2. Расчётная высота (virt.baro_altitude)
        val baro = repo.get("can.baro") ?: repo.get("esp.baro")
        val gpsAlt = repo.get("gps.altitude")

        if (baro != null && baro in 70.0f..115.0f) {
            if (spd < 4.0f) {
                if (gpsAlt != null && repo.ageMs("gps.altitude") < 15_000L) {
                    val factor = (1.0f - (gpsAlt / 44330.0f)).coerceIn(0.1f, 2.0f)
                    val targetP0 = baro / factor.pow(5.255f)
                    if (targetP0 in 85.0f..115.0f) {
                        p0Kpa += (targetP0 - p0Kpa) * 0.05f
                    }
                    lastBaroAlt = gpsAlt
                } else if (lastBaroAlt == null) {
                    lastBaroAlt = 44330.0f * (1.0f - (baro / p0Kpa).pow(0.1903f))
                }
                lastBaroAlt?.let { repo.put("virt.baro_altitude", it) }
            } else {
                val rawAlt = 44330.0f * (1.0f - (baro / p0Kpa).pow(0.1903f))
                val prev = lastBaroAlt
                val smoothed = if (prev == null) rawAlt else prev + (rawAlt - prev) * 0.35f
                lastBaroAlt = smoothed
                repo.put("virt.baro_altitude", smoothed)
            }
        }

        // 3. Ретардер активен (virt.retarder_on = 1 при любом ненулевом моменте ретардера)
        val retTorque = repo.get("can.retarder")
        if (retTorque != null && repo.ageMs("can.retarder") < 3000L) {
            repo.put("virt.retarder_on", if (abs(retTorque) > 0.5f) 1f else 0f)
        } else {
            repo.put("virt.retarder_on", 0f)
        }

        // 4. Руль прямо (virt.steer_straight = 1 при -3° <= can.steer_angle <= +3°)
        val steer = repo.get("can.steer_angle")
        if (steer != null && repo.ageMs("can.steer_angle") < 3000L) {
            repo.put("virt.steer_straight", if (steer in -3.0f..3.0f) 1f else 0f)
        } else {
            repo.put("virt.steer_straight", 0f)
        }
    }
}
