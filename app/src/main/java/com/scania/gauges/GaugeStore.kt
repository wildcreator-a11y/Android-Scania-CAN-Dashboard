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

    fun all(): List<GaugeConfig> = gauges
    fun byId(id: String): GaugeConfig? = gauges.firstOrNull { it.id == id }

    fun upsert(g: GaugeConfig) {
        gauges.removeAll { it.id == g.id }
        gauges.add(g)
    }

    fun remove(id: String) {
        gauges.removeAll { it.id == id }
        save()
    }

    fun addNew(signalDef: SignalDef? = null): GaugeConfig {
        val cfg = GaugeConfig(
            id = "gauge." + System.currentTimeMillis(),
            signalId = signalDef?.id ?: "",
            xPx = 100, yPx = 60, sizePx = 340,
            minVal = 0f, maxVal = 100f,
            title = signalDef?.title ?: "Прибор",
            unit = signalDef?.unit ?: ""
        )
        gauges.add(cfg)
        save()
        return cfg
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
            for (i in 0 until arr.length()) gauges.add(GaugeConfig.fromJson(arr.getJSONObject(i)))
            true
        } catch (_: Exception) { false }
    }

    private fun createDefaults() {
        gauges.add(GaugeConfig(
            id = "gauge.rpm",
            signalId = "can.rpm",
            xPx = 100, yPx = 60, sizePx = 340,
            minVal = 0f, maxVal = 2500f,
            title = "Обороты", unit = "об/мин"
        ))
    }
}