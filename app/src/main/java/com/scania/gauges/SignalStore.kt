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
        addEsp("esp.ign", "Р—Р°Р¶РёРіР°РЅРёРµ", "ign", "", "SLOW")
        addEsp("esp.eng", "Р”РІРёРіР°С‚РµР»СЊ СЂР°Р±РѕС‚Р°РµС‚", "eng", "", "SLOW")
        addEsp("esp.spd", "РЎРєРѕСЂРѕСЃС‚СЊ ESP", "spd", "РєРј/С‡", "FAST")
        addEsp("esp.temp", "РўРµРјРїРµСЂР°С‚СѓСЂР° ESP", "temp", "В°C", "SLOW")
        addEsp("esp.baro", "Р”Р°РІР»РµРЅРёРµ ESP", "baro", "РєРџР°", "SLOW")
        addEsp("esp.ax0", "РћСЃСЊ 1 ESP", "ax0", "РєРі", "SLOW")
        addEsp("esp.ax1", "РћСЃСЊ 2 ESP", "ax1", "РєРі", "SLOW")
        addEsp("esp.ax2", "РћСЃСЊ 3 ESP", "ax2", "РєРі", "SLOW")
        addEsp("esp.odo", "РћРґРѕРјРµС‚СЂ ESP", "odo", "РєРј", "SLOW")
        addEsp("esp.ill_pct", "РЇСЂРєРѕСЃС‚СЊ ILL", "ill_pct", "%", "SLOW")
        addEsp("esp.brk", "РЎС‚РѕСЏРЅРѕС‡РЅС‹Р№ С‚РѕСЂРјРѕР· ESP", "brk", "", "EVENT")
        addEsp("esp.lmask", "РњР°СЃРєР° СЃРІРµС‚Р°", "lmask", "", "EVENT")
        addEsp("esp.ped_b", "РџРµРґР°Р»СЊ С‚РѕСЂРјРѕР·Р°", "ped_b", "", "EVENT")
        addEsp("esp.ped_c", "РџРµРґР°Р»СЊ СЃС†РµРїР»РµРЅРёСЏ", "ped_c", "", "EVENT")

        addCan("can.speed", "РЎРєРѕСЂРѕСЃС‚СЊ CAN", 0x18FEF127, 1, 2, true, 1f / 256f, 0f, "РєРј/С‡", "FAST")
        addCan("can.cc", "РљСЂСѓРёР·-Р·Р°РґР°РЅРёРµ", 0x18FEF127, 5, 1, true, 1f, 0f, "РєРј/С‡", "SLOW")
        addCan("can.ambient", "РўРµРјРїРµСЂР°С‚СѓСЂР° РІРѕР·РґСѓС…Р°", 0x18FEF527, 3, 2, true, 0.03125f, -273f, "В°C", "SLOW")
        addCan("can.baro", "Р‘Р°СЂРѕРјРµС‚СЂ", 0x18FEF527, 0, 1, true, 0.5f, 0f, "РєРџР°", "SLOW")
        addCan("can.odo", "РћРґРѕРјРµС‚СЂ CAN", 0x18FEC1EE, 0, 4, true, 0.005f, 0f, "РєРј", "SLOW")
	addCan("can.rpm", "Обороты двигателя", 0x0CF00400, 3, 2, true, 0.125f, 0f, "об/мин", "FAST")
	addCan("can.coolant", "Температура ОЖ", 0x18FEEE00, 0, 1, true, 1f, -40f, "°C", "SLOW")
	addCan("can.accel_pedal", "Педаль акселератора", 0x0CF00300, 1, 1, true, 0.4f, 0f, "%", "FAST")
	addCan("can.engine_load", "Нагрузка двигателя", 0x0CF00300, 2, 1, true, 1f, 0f, "%", "FAST")
	addCan("can.oil_level", "Уровень масла", 0x18FEEF00, 2, 1, true, 0.4f, 0f, "%", "SLOW")
	addCan("can.oil_pressure", "Давление масла", 0x18FEEF00, 3, 1, true, 4f, 0f, "кПа", "FAST")
	addCan("can.engine_hours", "Моточасы", 0x18FEE500, 0, 2, true, 0.05f, 0f, "ч", "SLOW")
	addCan("can.fuel_level", "Уровень топлива", 0x18FEFC47, 1, 1, true, 0.4f, 0f, "%", "SLOW")
	addCan("can.def_level", "Уровень DEF", 0x18FE5625, 0, 1, true, 0.4f, 0f, "%", "SLOW")
	addCan("can.brake_pressure", "Давление в тормозном контуре", 0x14F0090B, 3, 1, true, 0.1f, 0f, "бар", "FAST")
	addCan("can.brake_pedal", "Педаль тормоза (EBC1)", 0x18F0010B, 1, 1, true, 0.4f, 0f, "%", "FAST")

        addCanSelector("can.ax0", "РћСЃСЊ 1 CAN", 0x18FEEA2F, 0, 0x0F, 1, 2, 0.5f, "РєРі", "SLOW")
        addCanSelector("can.ax1", "РћСЃСЊ 2 CAN", 0x18FEEA2F, 0, 0x1F, 1, 2, 0.5f, "РєРі", "SLOW")
        addCanSelector("can.ax2", "РћСЃСЊ 3 CAN", 0x18FEEA2F, 0, 0x2F, 1, 2, 0.5f, "РєРі", "SLOW")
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