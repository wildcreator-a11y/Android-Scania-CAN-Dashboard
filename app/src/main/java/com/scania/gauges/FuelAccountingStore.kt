	package com.scania.gauges

import android.content.Context
import org.json.JSONObject
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale
import java.util.concurrent.ConcurrentHashMap

class FuelAccountingView @JvmOverloads constructor(
    context: Context, attrs: AttributeSet? = null
) : View(context, attrs) {


    data class TripAccount(
        var tripStartMs: Long = System.currentTimeMillis(),
        var tripStartStr: String = nowStr(),
        var closedNormLiters: Double = 0.0,
        var closedActualLiters: Double = 0.0,
        var closedDistKm: Double = 0.0,
        var segmentCount: Int = 1,

        // Параметры текущего активного отрезка
        var curCargoTons: Float = 0f,
        var curWinterActive: Boolean = true,
        var curHeaterActive: Boolean = true,
        var curDistKm: Double = 0.0,
        var curActualLiters: Double = 0.0,

        // Для расчета текущего тренда (баланс ~2 мин назад)
        var trendRefBalanceL: Double = 0.0,
        var trendRefTimeMs: Long = System.currentTimeMillis(),
        var currentTrendPositive: Boolean = true
    ) {
        fun totalNormLiters(cfg: GaugeConfig): Double {
            val curNorm = calcSegmentNorm(cfg, curDistKm, curCargoTons, curWinterActive)
            val nights = calcNightsPassed(cfg)
            val heaterL = if (curHeaterActive && cfg.accHeaterEnabled) nights * cfg.accHeaterLPerNight else 0.0
            return closedNormLiters + curNorm + heaterL
        }

        fun totalActualLiters(): Double = closedActualLiters + curActualLiters

        /** Положительное значение = экономия (норма > факт), отрицательное = перерасход */
        fun balanceLiters(cfg: GaugeConfig): Double = totalNormLiters(cfg) - totalActualLiters()

        fun calcNightsPassed(cfg: GaugeConfig): Int {
            if (!cfg.accHeaterEnabled) return 0
            val calStart = Calendar.getInstance().apply {
                timeInMillis = tripStartMs
                set(Calendar.HOUR_OF_DAY, 0); set(Calendar.MINUTE, 0)
                set(Calendar.SECOND, 0); set(Calendar.MILLISECOND, 0)
            }
            val calNow = Calendar.getInstance().apply {
                set(Calendar.HOUR_OF_DAY, 0); set(Calendar.MINUTE, 0)
                set(Calendar.SECOND, 0); set(Calendar.MILLISECOND, 0)
            }
            val days = ((calNow.timeInMillis - calStart.timeInMillis) / 86_400_000L).toInt().coerceAtLeast(0)
            return days
        }

        fun toJson(): JSONObject = JSONObject().apply {
            put("startMs", tripStartMs)
            put("startStr", tripStartStr)
            put("closedNorm", closedNormLiters)
            put("closedAct", closedActualLiters)
            put("closedDist", closedDistKm)
            put("segCnt", segmentCount)
            put("cargo", curCargoTons.toDouble())
            put("win", curWinterActive)
            put("heat", curHeaterActive)
            put("curDist", curDistKm)
            put("curAct", curActualLiters)
            put("trendBal", trendRefBalanceL)
            put("trendMs", trendRefTimeMs)
            put("trendPos", currentTrendPositive)
        }

        companion object {
            fun fromJson(o: JSONObject): TripAccount = TripAccount(
                tripStartMs = o.optLong("startMs", System.currentTimeMillis()),
                tripStartStr = o.optString("startStr", nowStr()),
                closedNormLiters = o.optDouble("closedNorm", 0.0),
                closedActualLiters = o.optDouble("closedAct", 0.0),
                closedDistKm = o.optDouble("closedDist", 0.0),
                segmentCount = o.optInt("segCnt", 1),
                curCargoTons = o.optDouble("cargo", 0.0).toFloat(),
                curWinterActive = o.optBoolean("win", true),
                curHeaterActive = o.optBoolean("heat", true),
                curDistKm = o.optDouble("curDist", 0.0),
                curActualLiters = o.optDouble("curAct", 0.0),
                trendRefBalanceL = o.optDouble("trendBal", 0.0),
                trendRefTimeMs = o.optLong("trendMs", System.currentTimeMillis()),
                currentTrendPositive = o.optBoolean("trendPos", true)
            )

            fun nowStr(): String =
                SimpleDateFormat("dd.MM.yyyy HH:mm", Locale.getDefault()).format(Date())

            fun calcSegmentNorm(cfg: GaugeConfig, distKm: Double, cargoTons: Float, winterOn: Boolean): Double {
                if (distKm <= 0.0001) return 0.0
                val base = cfg.accBaseL100.toDouble()
                val rate = if (cargoTons <= 0.01f) {
                    base
                } else {
                    base + cfg.accSurchargeL100.toDouble() + (cargoTons.toDouble() * cfg.accTonCoeff.toDouble())
                }
                val withWinter = if (winterOn && cfg.accWinterCountryEnabled) {
                    rate * (1.0 + cfg.accWinterCoeff.toDouble())
                } else {
                    rate
                }
                return (distKm / 100.0) * withWinter
            }

            /** Проверка попадания текущей даты в диапазон вида "01.11-31.03" (с переходом через Новый год) */
            fun isDateInRange(rangeStr: String): Boolean {
                val parts = rangeStr.trim().split("-")
                if (parts.size != 2) return false
                val d1 = parseDayMonth(parts[0]) ?: return false
                val d2 = parseDayMonth(parts[1]) ?: return false
                val cal = Calendar.getInstance()
                val cur = (cal.get(Calendar.MONTH) + 1) * 100 + cal.get(Calendar.DAY_OF_MONTH)
                return if (d1 <= d2) cur in d1..d2 else (cur >= d1 || cur <= d2)
            }

            private fun parseDayMonth(s: String): Int? {
                val p = s.trim().split(".")
                if (p.size != 2) return null
                val day = p[0].toIntOrNull() ?: return null
                val mon = p[1].toIntOrNull() ?: return null
                if (day !in 1..31 || mon !in 1..12) return null
                return mon * 100 + day
            }
        }
    }

    private val prefs = ctx.applicationContext.getSharedPreferences("scania_fuel_acc", Context.MODE_PRIVATE)
    private val accounts = ConcurrentHashMap<String, TripAccount>()

    private var lastOdoKm: Double? = null
    private var lastTotalFuelL: Double? = null
    private var lastTickMs: Long = 0L
    private var lastSaveMs: Long = 0L

    fun getAccount(gaugeId: String): TripAccount {
        return accounts.getOrPut(gaugeId) {
            val raw = prefs.getString("acc_$gaugeId", null)
            if (raw != null) {
                try { TripAccount.fromJson(JSONObject(raw)) }
                catch (_: Exception) { TripAccount() }
            } else {
                TripAccount()
            }
        }
    }

    fun addCheckpoint(gaugeId: String, cfg: GaugeConfig, newCargoTons: Float, newWinter: Boolean, newHeater: Boolean) {
        val acc = getAccount(gaugeId)
        val segNorm = TripAccount.calcSegmentNorm(cfg, acc.curDistKm, acc.curCargoTons, acc.curWinterActive)
        acc.closedNormLiters += segNorm
        acc.closedActualLiters += acc.curActualLiters
        acc.closedDistKm += acc.curDistKm
        acc.segmentCount++

        acc.curCargoTons = newCargoTons.coerceAtLeast(0f)
        acc.curWinterActive = newWinter
        acc.curHeaterActive = newHeater
        acc.curDistKm = 0.0
        acc.curActualLiters = 0.0
        saveAccount(gaugeId, acc)
    }

    fun resetTrip(gaugeId: String, cfg: GaugeConfig) {
        val fresh = TripAccount(
            curCargoTons = 0f,
            curWinterActive = cfg.accWinterCountryEnabled && TripAccount.isDateInRange(cfg.accWinterRange),
            curHeaterActive = cfg.accHeaterEnabled && TripAccount.isDateInRange(cfg.accHeaterRange)
        )
        accounts[gaugeId] = fresh
        saveAccount(gaugeId, fresh)
    }

    fun updateAll(repo: TelemetryRepository, gaugeStore: GaugeStore, activeIds: List<String>) {
        val now = System.currentTimeMillis()
        val dtSec = if (lastTickMs > 0L) ((now - lastTickMs) / 1000.0).coerceIn(0.0, 2.0) else 0.0
        lastTickMs = now

        val curOdo = (repo.get("can.odo") ?: repo.get("esp.odo"))?.toDouble()
        val curTotFuel = repo.get("can.fuel_used_total")?.toDouble()
        val fuelRateLh = (repo.get("can.fuel_rate") ?: 0f).toDouble()
        val spd = repo.get("can.speed") ?: repo.get("esp.spd") ?: 0f

        var rawDeltaKm = 0.0
        if (curOdo != null) {
            val prev = lastOdoKm
            if (prev != null && curOdo >= prev && (curOdo - prev) < 5.0) {
                rawDeltaKm = curOdo - prev
            }
            lastOdoKm = curOdo
        } else if (spd >= 1.5f && dtSec > 0.0) {
            rawDeltaKm = (spd / 3600.0) * dtSec
        }

        var rawDeltaFuel = 0.0
        if (curTotFuel != null) {
            val prevF = lastTotalFuelL
            if (prevF != null && curTotFuel >= prevF && (curTotFuel - prevF) < 2.0) {
                rawDeltaFuel = curTotFuel - prevF
            }
            lastTotalFuelL = curTotFuel
        } else if (dtSec > 0.0 && fuelRateLh > 0.0) {
            rawDeltaFuel = fuelRateLh * (dtSec / 3600.0)
        }

        for (id in activeIds) {
            val cfg = gaugeStore.byId(id) ?: continue
            val acc = getAccount(id)
            acc.curDistKm += rawDeltaKm * cfg.accDistCorr.toDouble()
            acc.curActualLiters += rawDeltaFuel * cfg.accFuelCorr.toDouble()

            val curBal = acc.balanceLiters(cfg)
            if (now - acc.trendRefTimeMs >= 60_000L) {
                val deltaBal = curBal - acc.trendRefBalanceL
                if (kotlin.math.abs(deltaBal) > 0.02) {
                    acc.currentTrendPositive = deltaBal >= 0.0
                }
                acc.trendRefBalanceL = curBal
                acc.trendRefTimeMs = now
            }
        }

        if (now - lastSaveMs >= 5000L) {
            lastSaveMs = now
	for (id in activeIds) saveAccount(id, getAccount(id))
	}
	}
	private fun saveAccount(gaugeId: String, acc: TripAccount) {
	prefs.edit().putString("acc_$gaugeId", acc.toJson().toString()).apply()
	}
}