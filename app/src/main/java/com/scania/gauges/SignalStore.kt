package com.scania.gauges

import android.content.Context
import org.json.JSONArray
import java.io.File

class SignalStore(ctx: Context) {
    private val file = File(ctx.filesDir, "signals.json")
    private val defs = mutableListOf<SignalDef>()

    init {
        if (!load()) {
            createDefaults()
            save()
        }
    }

    fun all(): List<SignalDef> = defs
    fun byId(id: String): SignalDef? = defs.firstOrNull { it.id == id }
    fun byEspKey(key: String): SignalDef? =
        defs.firstOrNull { it.source == "ESP" && it.espKey == key }
    fun byCanId(canId: Int): List<SignalDef> =
        defs.filter { it.source == "CAN" && it.enabled && it.canId == canId }

    fun upsert(d: SignalDef) {
        defs.removeAll { it.id == d.id }
        defs.add(d)
    }

    fun save() {
        try {
            val arr = JSONArray()
            defs.forEach { arr.put(it.toJson()) }
            file.writeText(arr.toString(2))
        } catch (_: Exception) {}
    }

    private fun load(): Boolean {
        if (!file.exists()) return false
        return try {
            val arr = JSONArray(file.readText())
            defs.clear()
            for (i in 0 until arr.length()) {
                defs.add(SignalDef.fromJson(arr.getJSONObject(i)))
            }
            true
        } catch (_: Exception) {
            false
        }
    }

    private fun createDefaults() {
        addEsp("esp.ign", "Зажигание", "ign", "", "SLOW")
        addEsp("esp.eng", "Двигатель работает", "eng", "", "SLOW")
        addEsp("esp.spd", "Скорость ESP", "spd", "км/ч", "FAST")
        addEsp("esp.temp", "Температура ESP", "temp", "°C", "SLOW")
        addEsp("esp.baro", "Давление ESP", "baro", "кПа", "SLOW")
        addEsp("esp.ax0", "Ось 1 ESP", "ax0", "кг", "SLOW")
        addEsp("esp.ax1", "Ось 2 ESP", "ax1", "кг", "SLOW")
        addEsp("esp.ax2", "Ось 3 ESP", "ax2", "кг", "SLOW")
        addEsp("esp.odo", "Одометр ESP", "odo", "км", "SLOW")
        addEsp("esp.ill_pct", "Яркость ILL", "ill_pct", "%", "SLOW")
        addEsp("esp.brk", "Стояночный тормоз ESP", "brk", "", "EVENT")
        addEsp("esp.lmask", "Маска света", "lmask", "", "EVENT")
        addEsp("esp.ped_b", "Педаль тормоза", "ped_b", "", "EVENT")
        addEsp("esp.ped_c", "Педаль сцепления", "ped_c", "", "EVENT")

        addCan("can.speed", "Скорость CAN", 0x18FEF127, 1, 2, true, 1f / 256f, 0f, "км/ч", "FAST")
        addCan("can.cc", "Круиз-задание", 0x18FEF127, 5, 1, true, 1f, 0f, "км/ч", "SLOW")
        addCan("can.ambient", "Температура воздуха", 0x18FEF527, 3, 2, true, 0.03125f, -273f, "°C", "SLOW")
        addCan("can.baro", "Барометр", 0x18FEF527, 0, 1, true, 0.5f, 0f, "кПа", "SLOW")
        addCan("can.odo", "Одометр CAN", 0x18FEC1EE, 0, 4, true, 0.005f, 0f, "км", "SLOW")

        addCanSelector("can.ax0", "Ось 1 CAN", 0x18FEEA2F, 0, 0x0F, 1, 2, 0.5f, "кг", "SLOW")
        addCanSelector("can.ax1", "Ось 2 CAN", 0x18FEEA2F, 0, 0x1F, 1, 2, 0.5f, "кг", "SLOW")
        addCanSelector("can.ax2", "Ось 3 CAN", 0x18FEEA2F, 0, 0x2F, 1, 2, 0.5f, "кг", "SLOW")
    }

    private fun addEsp(id: String, title: String, key: String, unit: String, mode: String) {
        defs.add(SignalDef(id = id, title = title, source = "ESP", espKey = key,
            unit = unit, updateMode = mode))
    }

    private fun addCan(
        id: String, title: String, canId: Int,
        start: Int, len: Int, le: Boolean,
        scale: Float, offset: Float, unit: String, mode: String
    ) {
        defs.add(SignalDef(
            id = id, title = title, source = "CAN",
            canId = canId, startByte = start, length = len,
            littleEndian = le, scale = scale, offset = offset,
            unit = unit, updateMode = mode
        ))
    }

    private fun addCanSelector(
        id: String, title: String, canId: Int,
        selByte: Int, selVal: Int,
        start: Int, len: Int, scale: Float, unit: String, mode: String
    ) {
        defs.add(SignalDef(
            id = id, title = title, source = "CAN",
            canId = canId, selectorByte = selByte, selectorValue = selVal,
            startByte = start, length = len, littleEndian = true,
            scale = scale, unit = unit, updateMode = mode
        ))
    }
}