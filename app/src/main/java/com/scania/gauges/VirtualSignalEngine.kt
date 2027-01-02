package com.scania.gauges

import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.pow

class VirtualSignalEngine(private val repo: TelemetryRepository) {

    private var p0Kpa = 101.325f
    private var lastBaroAlt: Float? = null

    // Буфер точек (пройденный путь в метрах, высота в метрах) для расчета уклона
    private val pathAltSamples = ArrayDeque<Pair<Double, Float>>(128)
    private var integratedDistM = 0.0
    private var lastOdoKm: Double? = null
    private var lastTickMs = 0L
    private var lastGradeDeg = 0f
    private var lastGradePct = 0f

    @Volatile var slopeWindowMeters: Float = 30.0f

    fun onTick(switchSpeedKmh: Float = 15.0f) {
        val now = System.currentTimeMillis()
        val dtSec = if (lastTickMs > 0L) ((now - lastTickMs) / 1000.0).coerceIn(0.0, 2.0) else 0.0
        lastTickMs = now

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

        // 3. Расчет уклона дороги по одометру высокого разрешения (5м) + скорости и высоте
        updateSlope(spd, dtSec)

        // 4. Ретардер активен (virt.retarder_on = 1 при любом ненулевом моменте ретардера)
        val retTorque = repo.get("can.retarder")
        if (retTorque != null && repo.ageMs("can.retarder") < 3000L) {
            repo.put("virt.retarder_on", if (abs(retTorque) > 0.5f) 1f else 0f)
        } else {
            repo.put("virt.retarder_on", 0f)
        }

        // 5. Руль прямо (virt.steer_straight = 1 при -3° <= can.steer_angle <= +3°)
        val steer = repo.get("can.steer_angle")
        if (steer != null && repo.ageMs("can.steer_angle") < 3000L) {
            repo.put("virt.steer_straight", if (steer in -3.0f..3.0f) 1f else 0f)
        } else {
            repo.put("virt.steer_straight", 0f)
        }
    }

    private fun updateSlope(spdKmh: Float, dtSec: Double) {
        // На стоящей машине (скорость < 2 км/ч) дрейф высоты игнорируем и удерживаем последний уклон
        if (spdKmh < 2.0f) {
            lastOdoKm = (repo.get("can.odo") ?: repo.get("esp.odo"))?.toDouble()
            repo.put("virt.grade_deg", lastGradeDeg)
            repo.put("virt.grade_pct", lastGradePct)
            return
        }
        val odoKm = (repo.get("can.odo") ?: repo.get("esp.odo"))?.toDouble()
        if (odoKm != null) {
            val prev = lastOdoKm
            if (prev != null && odoKm > prev && (odoKm - prev) < 1.0) {
                integratedDistM += (odoKm - prev) * 1000.0
            } else if (spdKmh > 1.5f && dtSec > 0.0) {
                // Между тиками 5м-одометра плавно доинтегрируем путь по точной скорости
                integratedDistM += (spdKmh / 3.6) * dtSec
            }
            lastOdoKm = odoKm
        } else if (spdKmh > 1.5f && dtSec > 0.0) {
            integratedDistM += (spdKmh / 3.6) * dtSec
        }

        // Используем только чистую высоту GPS (барометр на Scania слишком инертен)
        val alt = if (repo.ageMs("gps.altitude") < 10_000L) repo.get("gps.altitude") else null
        if (alt == null) return            

        val lastPt = pathAltSamples.lastOrNull()
        if (lastPt == null || (integratedDistM - lastPt.first) >= 1.5) {
            pathAltSamples.addLast(integratedDistM to alt)
            while (pathAltSamples.size > 120) pathAltSamples.removeFirst()
        }

        val winM = slopeWindowMeters.coerceIn(5f, 500f).toDouble()
        // Ищем точку на расстоянии winM назад
        var refPt: Pair<Double, Float>? = null
        for (i in pathAltSamples.indices.reversed()) {
            val pt = pathAltSamples[i]
            if (integratedDistM - pt.first >= winM) {
                refPt = pt
                break
            }
        }

        if (refPt != null) {
            val ds = (integratedDistM - refPt.first).coerceAtLeast(1.0)
            val dh = (alt - refPt.second).toDouble()
            val pct = ((dh / ds) * 100.0).toFloat().coerceIn(-45f, 45f)
            val deg = (atan2(dh, ds) * (180.0 / PI)).toFloat().coerceIn(-25f, 25f)
            lastGradePct = lastGradePct + (pct - lastGradePct) * 0.4f
            lastGradeDeg = lastGradeDeg + (deg - lastGradeDeg) * 0.4f
        }

        repo.put("virt.grade_deg", lastGradeDeg)
        repo.put("virt.grade_pct", lastGradePct)
    }
}
