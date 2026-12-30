package com.scania.gauges

import android.content.Context
import org.json.JSONObject
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.concurrent.ConcurrentHashMap

class TripComputerStore(ctx: Context) {

    data class TripData(
        var distanceKm: Double = 0.0,
        var fuelUsedL: Double = 0.0,
        var idleFuelUsedL: Double = 0.0,
        var driveTimeSec: Double = 0.0,
        var idleTimeSec: Double = 0.0,
        var resetTimestamp: String = ""
    ) {
        fun avgSpeedAllKmh(): Double {
            val totalHours = (driveTimeSec + idleTimeSec) / 3600.0
            return if (totalHours > 0.0005) distanceKm / totalHours else 0.0
        }

        fun avgSpeedMovingKmh(): Double {
            val driveHours = driveTimeSec / 3600.0
            return if (driveHours > 0.0005) distanceKm / driveHours else 0.0
        }

        fun avgFuelL100Km(): Double {
            return if (distanceKm >= 0.05) ((fuelUsedL * 100.0) / distanceKm).coerceIn(0.0, 250.0) else 0.0
        }

        fun toJson(): JSONObject = JSONObject().apply {
            put("dist", distanceKm)
            put("fuel", fuelUsedL)
            put("idleFuel", idleFuelUsedL)
            put("driveSec", driveTimeSec)
            put("idleSec", idleTimeSec)
            put("resetTs", resetTimestamp)
        }

        companion object {
            fun fromJson(o: JSONObject): TripData = TripData(
                distanceKm = o.optDouble("dist", 0.0),
                fuelUsedL = o.optDouble("fuel", 0.0),
                idleFuelUsedL = o.optDouble("idleFuel", 0.0),
                driveTimeSec = o.optDouble("driveSec", 0.0),
                idleTimeSec = o.optDouble("idleSec", 0.0),
                resetTimestamp = o.optString("resetTs", nowStr())
            )

            fun nowStr(): String =
                SimpleDateFormat("dd.MM.yyyy HH:mm", Locale.getDefault()).format(Date())
        }
    }

    private val prefs = ctx.applicationContext.getSharedPreferences("scania_trips", Context.MODE_PRIVATE)
    private val trips = ConcurrentHashMap<String, TripData>()

    private var lastOdoKm: Double? = null
    private var lastTotalFuelL: Double? = null
    private var lastTickMs: Long = 0L
    private var lastSaveMs: Long = 0L

    fun getTrip(gaugeId: String): TripData {
        return trips.getOrPut(gaugeId) {
            val raw = prefs.getString("trip_$gaugeId", null)
            if (raw != null) {
                try { TripData.fromJson(JSONObject(raw)) }
                catch (_: Exception) { TripData(resetTimestamp = TripData.nowStr()) }
            } else {
                TripData(resetTimestamp = TripData.nowStr())
            }
        }
    }

    fun resetTrip(gaugeId: String) {
        val fresh = TripData(resetTimestamp = TripData.nowStr())
        trips[gaugeId] = fresh
        saveTrip(gaugeId, fresh)
    }

    fun updateAll(repo: TelemetryRepository, activeIds: List<String>) {
        val now = System.currentTimeMillis()
        val dtSec = if (lastTickMs > 0L) ((now - lastTickMs) / 1000.0).coerceIn(0.0, 2.0) else 0.0
        lastTickMs = now

        val curOdo = (repo.get("can.odo") ?: repo.get("esp.odo"))?.toDouble()
        val curTotFuel = repo.get("can.fuel_used_total")?.toDouble()
        val fuelRateLh = (repo.get("can.fuel_rate") ?: 0f).toDouble()
        val spd = repo.get("can.speed") ?: repo.get("esp.spd") ?: 0f
        val rpm = repo.get("can.rpm") ?: 0f
        val engOn = rpm > 300f || (repo.get("esp.eng") ?: 0f) > 0.5f

        var deltaDistKm = 0.0
        if (curOdo != null) {
            val prevOdo = lastOdoKm
            if (prevOdo != null && curOdo >= prevOdo && (curOdo - prevOdo) < 5.0) {
                deltaDistKm = curOdo - prevOdo
            }
            lastOdoKm = curOdo
        }

        var deltaFuelL = 0.0
        if (curTotFuel != null) {
            val prevF = lastTotalFuelL
            if (prevF != null && curTotFuel >= prevF && (curTotFuel - prevF) < 2.0) {
                deltaFuelL = curTotFuel - prevF
            }
            lastTotalFuelL = curTotFuel
        } else if (dtSec > 0.0 && fuelRateLh > 0.0) {
            deltaFuelL = fuelRateLh * (dtSec / 3600.0)
        }

        val isMoving = spd >= 1.5f
        val isIdling = engOn && !isMoving

        for (id in activeIds) {
            val td = getTrip(id)
            td.distanceKm += deltaDistKm
            td.fuelUsedL += deltaFuelL
            if (isMoving) {
                td.driveTimeSec += dtSec
            } else if (isIdling) {
                td.idleTimeSec += dtSec
                td.idleFuelUsedL += deltaFuelL
            }
        }

        if (now - lastSaveMs >= 5000L) {
            lastSaveMs = now
            for (id in activeIds) saveTrip(id, getTrip(id))
        }
    }

    private fun saveTrip(gaugeId: String, td: TripData) {
        prefs.edit().putString("trip_$gaugeId", td.toJson().toString()).apply()
    }

    fun exportAllJson(): JSONObject = JSONObject().apply {
        for ((k, v) in trips) put(k, v.toJson())
    }

    fun importAllJson(o: JSONObject) {
        trips.clear()
        val editor = prefs.edit().clear()
        val keys = o.keys()
        while (keys.hasNext()) {
            val k = keys.next()
            val td = TripData.fromJson(o.getJSONObject(k))
            trips[k] = td
            editor.putString("trip_$k", td.toJson().toString())
        }
        editor.apply()
    }
}

