package com.scania.gauges

import android.content.Context
import org.json.JSONArray
import java.io.File

class GaugeStore(ctx: Context) {
    private val appCtx = ctx.applicationContext
    private val file = File(appCtx.filesDir, "gauges.json")
    private val gauges = mutableListOf<GaugeConfig>()
    var version: Long = 0
        private set

    init {
        if (!load()) {
            createDefaults()
            save()
        }
    }

    fun all(): List<GaugeConfig> = gauges.toList()

    fun byId(id: String): GaugeConfig? = gauges.firstOrNull { it.id == id }

    fun upsert(g: GaugeConfig) {
        gauges.removeAll { it.id == g.id }
        gauges.add(g)
    }

    fun remove(id: String) {
        gauges.removeAll { it.id == id }
        save()
    }

    fun addNew(signalDef: SignalDef? = null, type: String = "auto"): GaugeConfig {
        val sigId = signalDef?.id ?: ""
        val autoType = if (type == "auto") detectType(sigId) else type
        val cfg = GaugeConfig(
            id = "gauge." + System.currentTimeMillis(),
            signalId = sigId,
            xPx = 100, yPx = 60, sizePx = 340,
            minVal = 0f, maxVal = defaultMaxFor(sigId, autoType),
            title = signalDef?.title ?: "Прибор",
            unit = signalDef?.unit ?: "",
            gaugeType = autoType,
            signalId2 = defaultSecondary(sigId, autoType),
            decimals = if (autoType == "lamp") 0 else 1
        )
        gauges.add(cfg)
        save()
        return cfg
    }

    private fun detectType(signalId: String): String = when {
        signalId == "can.steer_angle" -> "steer"
        signalId == "can.lat_accel" || signalId == "can.long_accel" -> "accel"
        signalId.startsWith("esp.brk") || signalId.contains("light") ||
                signalId == "esp.acc" || signalId == "esp.ill" || signalId == "esp.rev" ||
                signalId == "esp.ign" || signalId == "esp.eng" -> "lamp"
        else -> "numeric"
    }

    private fun defaultSecondary(signalId: String, type: String): String = when (type) {
        "accel" -> if (signalId == "can.lat_accel") "can.long_accel" else "can.lat_accel"
        "steer" -> "can.yaw_rate"
        else -> ""
    }

    private fun defaultMaxFor(signalId: String, type: String): Float = when {
        type == "accel" -> 10f
        type == "steer" -> 900f
        type == "lamp" -> 1f
        signalId == "can.rpm" -> 2500f
        signalId == "can.speed" -> 120f
        signalId.contains("air") -> 10f
        signalId.contains("temp") || signalId.contains("ambient") -> 60f
        else -> 100f
    }

    fun save() {
        try {
            val arr = JSONArray()
            gauges.forEach { arr.put(it.toJson()) }
            file.writeText(arr.toString(2))
        } catch (_: Exception) {}
        version++
    }

    private fun load(): Boolean {
        if (!file.exists()) return false
        return try {
            val arr = JSONArray(file.readText())
            gauges.clear()
            for (i in 0 until arr.length()) {
                gauges.add(GaugeConfig.fromJson(arr.getJSONObject(i)))
            }
            true
        } catch (_: Exception) {
            false
        }
    }

    private fun createDefaults() {
        gauges.add(GaugeConfig(
            id = "gauge.rpm", signalId = "can.rpm",
            xPx = 100, yPx = 60, sizePx = 340,
            minVal = 0f, maxVal = 2500f,
            title = "Обороты", unit = "об/мин",
            gaugeType = "numeric"
        ))
    }
}