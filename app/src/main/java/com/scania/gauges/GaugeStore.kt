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
    val isGear = autoType == "gear"
    val isWide = autoType == "bar" || autoType == "digital"
    val isTruck = autoType == "truck"
    val cfg = GaugeConfig(
        id = "gauge." + System.currentTimeMillis(),
        signalId = sigId,
        xPx = 100, yPx = 60,
        sizePx = when {
            isGear -> 600
            isWide -> 280
            isTruck -> 420
            else -> 340
        },
        widthFactor = when {
            isGear -> 0.1f
            isWide -> 1.5f
            else -> 1f
        },
        minVal = if (isGear) -2f else 0f,
        maxVal = defaultMaxFor(sigId, autoType),
        title = signalDef?.title ?: when {
            isGear -> "Передачи"
            autoType == "bar" -> "Бар"
            autoType == "digital" -> "Табло"
            isTruck -> "Оси"
            else -> "Прибор"
        },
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
        signalId == "can.gear_selected" -> "gear"
        signalId.startsWith("esp.brk") || signalId.contains("light") ||
                signalId == "esp.acc" || signalId == "esp.ill" || signalId == "esp.rev" ||
                signalId == "esp.ign" || signalId == "esp.eng" ||
                signalId.startsWith("tts.") -> "lamp"
        else -> "numeric"
    }

    private fun defaultSecondary(signalId: String, type: String): String = when (type) {
        "accel" -> if (signalId == "can.lat_accel") "can.long_accel" else "can.lat_accel"
        "steer" -> "can.yaw_rate"
        "gear" -> "can.gear_current"
        else -> ""
    }

    private fun defaultMaxFor(signalId: String, type: String): Float = when {
        type == "accel" -> 10f
        type == "steer" -> 900f
        type == "gear" -> 14f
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