package com.scania.gauges

import android.content.Context
import org.json.JSONArray
import java.io.File

class SignalStore(ctx: Context) {
    private val appCtx = ctx.applicationContext
    private val file = File(appCtx.filesDir, "signals.json")
    private val defs = mutableListOf<SignalDef>()

    var version: Long = 0
        private set

    companion object {
        const val DEFAULTS_REV = 4
    }

    init {
        if (!load()) {
            createDefaults(); save(); markDefaultsRev()
        } else autoMigrate()
    }

    private fun prefs() = appCtx.getSharedPreferences("scania_signals", Context.MODE_PRIVATE)
    private fun markDefaultsRev() { prefs().edit().putInt("defaults_rev", DEFAULTS_REV).apply() }

    fun all(): List<SignalDef> = defs
    fun byId(id: String): SignalDef? = defs.firstOrNull { it.id == id }
    fun byEspKey(key: String): SignalDef? =
        defs.firstOrNull { it.source == "ESP" && it.espKey == key }
    fun byCanId(canId: Int): List<SignalDef> =
        defs.filter { it.source == "CAN" && it.enabled && it.canId == canId }

    fun upsert(d: SignalDef) { defs.removeAll { it.id == d.id }; defs.add(d) }
    fun remove(id: String) { defs.removeAll { it.id == id }; save() }
    fun replaceAll(newDefs: List<SignalDef>) { defs.clear(); defs.addAll(newDefs); save() }
    fun resetToDefaults() { defs.clear(); createDefaults(); save(); markDefaultsRev() }

    fun save() {
        try {
            val arr = JSONArray()
            defs.forEach { arr.put(it.toJson()) }
            file.writeText(arr.toString(2))
        } catch (_: Exception) {}
        version++
    }

    private fun load(): Boolean {
        if (!file.exists()) return false
        return try {
            val arr = JSONArray(file.readText())
            defs.clear()
            for (i in 0 until arr.length()) defs.add(SignalDef.fromJson(arr.getJSONObject(i)))
            true
        } catch (_: Exception) { false }
    }

    private fun autoMigrate() {
        var changed = false
        val tlmDefaults = mapOf(
            "can.speed" to "spd", "can.rpm" to "rpm",
            "can.ambient" to "temp", "can.odo" to "odo", "can.fuel_level" to "fuel"
        )
        defs.forEach { d ->
            val t = tlmDefaults[d.id]
            if (t != null && d.tlmName.isEmpty()) {
                d.tlmName = t; d.sendToEsp = true; changed = true
            }
        }
        val rev = prefs().getInt("defaults_rev", 1)
        if (rev < DEFAULTS_REV) {
            val backupById = defs.associateBy { it.id }
            defs.clear()
            createDefaults()
            val defaults = defs.toList()
            val defaultIds = defaults.map { it.id }.toSet()
            defs.clear()
            for (d in defaults) defs.add(backupById[d.id] ?: d)
            for (c in backupById.values) if (c.id !in defaultIds) defs.add(c)
            prefs().edit().putInt("defaults_rev", DEFAULTS_REV).apply()
            changed = true
        }
        if (changed) save()
    }

    private fun createDefaults() {
        addEspDefaults()
        addEngine()
        addFuel()
        addPneumatics()
        addVehicle()
        addTransmission()
        addStability()
        addLamps()
    }

    private fun addEspDefaults() {
        addEsp("esp.ign", "Зажигание", "ign", "", "SLOW")
        addEsp("esp.eng", "Двигатель работает", "eng", "", "SLOW")
        addEsp("esp.spd", "Скорость ESP", "spd", "км/ч", "FAST")
        addEsp("esp.cc", "Круиз-задание ESP", "cc", "км/ч", "SLOW")
        addEsp("esp.temp", "Температура ESP", "temp", "°C", "SLOW")
        addEsp("esp.baro", "Давление ESP", "baro", "кПа", "SLOW")
        addEsp("esp.ax0", "Ось 1 ESP", "ax0", "кг", "SLOW")
        addEsp("esp.ax1", "Ось 2 ESP", "ax1", "кг", "SLOW")
        addEsp("esp.ax2", "Ось 3 ESP", "ax2", "кг", "SLOW")
        addEsp("esp.odo", "Одометр ESP", "odo", "км", "SLOW")
        addEsp("esp.trip", "Суточный пробег", "trip", "км", "SLOW")
        addEsp("esp.ill_pct", "Яркость ILL", "ill_pct", "%", "SLOW")
        addEsp("esp.acc", "Выход ACC", "acc", "", "EVENT")
        addEsp("esp.ill", "Выход ILL", "ill", "", "EVENT")
        addEsp("esp.rev", "Выход REV", "rev", "", "EVENT")
        addEsp("esp.brk", "Стояночный тормоз", "brk", "", "EVENT")
        addEsp("esp.lmask", "Маска света", "lmask", "", "EVENT")
        addEsp("esp.ped_b", "Педаль тормоза ESP", "ped_b", "", "EVENT")
        addEsp("esp.ped_c", "Педаль сцепления ESP", "ped_c", "", "EVENT")
    }

    private fun addEngine() {
        addCan("can.rpm", "Обороты двигателя", 0x0CF00400, 3, 2, true, 0.125f, 0f, "об/мин", "FAST",
            decimals = 0, tlm = "rpm", send = true)
        addCan("can.torque_demand", "Запрошенный крутящий момент", 0x0CF00400, 1, 1, true, 1f, -125f, "%", "FAST", decimals = 0)
        addCan("can.torque_actual", "Фактический крутящий момент", 0x0CF00400, 2, 1, true, 1f, -125f, "%", "FAST", decimals = 0)
        addCan("can.accel_pedal", "Педаль акселератора", 0x0CF00300, 1, 1, true, 0.4f, 0f, "%", "FAST", decimals = 1, tlm = "pedal")
        addCan("can.engine_load", "Нагрузка двигателя", 0x0CF00300, 2, 1, true, 1f, 0f, "%", "FAST", decimals = 0, tlm = "load")
        addCan("can.coolant", "Температура ОЖ", 0x18FEEE00, 0, 1, true, 1f, -40f, "°C", "SLOW", decimals = 0, tlm = "coolant")
        addCan("can.oil_level", "Уровень масла", 0x18FEEF00, 2, 1, true, 0.4f, 0f, "%", "SLOW", decimals = 0, tlm = "oil_lvl")
        addCan("can.oil_pressure", "Давление масла", 0x18FEEF00, 3, 1, true, 4f, 0f, "кПа", "FAST", decimals = 0, tlm = "oil_prs")
        addCan("can.engine_hours", "Моточасы", 0x18FEE500, 0, 4, true, 0.05f, 0f, "ч", "SLOW", decimals = 1, tlm = "hours")
    }

    private fun addFuel() {
        addCan("can.fuel_level", "Уровень топлива", 0x18FEFC47, 1, 1, true, 0.4f, 0f, "%", "SLOW",
            decimals = 0, tlm = "fuel", send = true)
        addCan("can.fuel_used_total", "Общий расход топлива", 0x18FEE900, 4, 4, true, 0.5f, 0f, "л", "SLOW", decimals = 0, tlm = "fuel_used")
        addCan("can.fuel_rate", "Мгновенный расход", 0x18FEF200, 0, 2, true, 0.05f, 0f, "л/ч", "FAST",
            decimals = 1, tlm = "fuel_rate")
        addCan("can.def_level", "Уровень DEF", 0x18FE5625, 0, 1, true, 0.4f, 0f, "%", "SLOW",
            decimals = 0, tlm = "def", enabled = false)
    }

    private fun addPneumatics() {
        addCan("can.air_c1", "Воздух контур 1", 0x18FEAE30, 2, 1, true, 0.08f, 0f, "бар", "FAST",
            decimals = 1, displayUnit = "бар", tlm = "air1")
        addCan("can.air_c2", "Воздух контур 2", 0x18FEAE30, 3, 1, true, 0.08f, 0f, "бар", "FAST",
            decimals = 1, displayUnit = "бар", tlm = "air2")
        addCan("can.air_c3", "Воздух контур 3 (ручник)", 0x18FEAE30, 1, 1, true, 0.08f, 0f, "бар", "FAST",
            decimals = 1, displayUnit = "бар", tlm = "air3")
        addCan("can.air_c4", "Воздух контур 4 (не подтв.)", 0x18FEAE30, 0, 1, true, 0.08f, 0f, "бар", "SLOW",
            decimals = 1, tlm = "air4", enabled = false)
        addCan("can.brake_pedal", "Педаль тормоза EBC1", 0x18F0010B, 1, 1, true, 0.4f, 0f, "%", "FAST",
            decimals = 1, tlm = "brake")
    }

    private fun addVehicle() {
        addCan("can.speed", "Скорость CAN", 0x18FEF127, 1, 2, true, 1f / 256f, 0f, "км/ч", "FAST",
            decimals = 1, tlm = "spd", send = true)
        addCan("can.cc", "Круиз-задание CAN", 0x18FEF127, 5, 1, true, 1f, 0f, "км/ч", "SLOW", decimals = 0, tlm = "cc")
        addCan("can.ambient", "Температура воздуха", 0x18FEF527, 3, 2, true, 0.03125f, -273f, "°C", "SLOW",
            decimals = 1, tlm = "temp", send = true)
        addCan("can.baro", "Барометр", 0x18FEF527, 0, 1, true, 0.5f, 0f, "кПа", "SLOW",
            decimals = 0, displayUnit = "мм рт.ст.", displayScale = 7.50062f, tlm = "baro")
        addCan("can.odo", "Одометр CAN", 0x18FEC1EE, 0, 4, true, 0.005f, 0f, "км", "SLOW",
            decimals = 0, tlm = "odo", send = true)
        addCan("can.tacho_speed", "Скорость тахографа", 0x0CFE6CEE, 6, 2, true, 1f / 256f, 0f, "км/ч", "SLOW",
            decimals = 1, tlm = "tacho_spd")

        addCanSelector("can.ax0", "Ось 1 CAN", 0x18FEEA17, 0, 0x0F, 1, 2, 0.5f, "кг", "SLOW",
            decimals = 0, tlm = "ax0")
        addCanSelector("can.ax1", "Ось 2 CAN", 0x18FEEA17, 0, 0x1F, 1, 2, 0.5f, "кг", "SLOW",
            decimals = 0, tlm = "ax1")
        addCanSelector("can.ax2", "Ось 3 CAN", 0x18FEEA17, 0, 0x2F, 1, 2, 0.5f, "кг", "SLOW",
            decimals = 0, tlm = "ax2")
    }

    private fun addTransmission() {
        addCan("can.gear_selected", "Выбранная передача", 0x18F00503, 0, 1, true, 1f, -125f, "", "SLOW",
            decimals = 0, tlm = "gear_sel")
        addCan("can.gear_current", "Текущая передача", 0x18F00503, 3, 1, true, 1f, -125f, "", "SLOW",
            decimals = 0, tlm = "gear_cur")
        addCan("can.retarder", "Крутящий момент ретардера", 0x18F00029, 1, 1, true, 1f, -125f, "%", "SLOW",
            decimals = 0, tlm = "retarder")
    }

    private fun addStability() {
        addCan("can.steer_angle", "Угол поворота руля", 0x14F0090B, 0, 2, true,
            0.05595f, -1797.66f, "°", "FAST", decimals = 0, tlm = "steer")
        addCanBit("can.steer_mode", "Режим руля", 0x14F0090B, 2, 0, 2, "EVENT", decimals = 0, tlm = "steer_mode")
        addCan("can.yaw_rate", "Скорость рыскания", 0x14F0090B, 3, 2, true,
            0.0001220703f, -3.92f, "рад/с", "FAST", decimals = 2,
            displayUnit = "°/с", displayScale = 57.29578f, tlm = "yaw")
        addCan("can.lat_accel", "Боковое ускорение", 0x14F0090B, 5, 2, true,
            0.00048828125f, -15.687f, "м/с²", "FAST", decimals = 2, tlm = "latacc")
        addCan("can.long_accel", "Продольное ускорение", 0x14F0090B, 7, 1, true,
            0.1f, -12.5f, "м/с²", "FAST", decimals = 2, tlm = "longacc")
    }

    private fun addLamps() {
        // 18FFB11E — Scania lamps (подтверждённые биты)
        addCanBit("can.light_pos", "Габариты", 0x18FFB11E, 6, 4, 1, "EVENT", decimals = 0)
        addCanBit("can.light_drl", "ДХО", 0x18FFB11E, 4, 0, 1, "EVENT", decimals = 0)
        addCanBit("can.light_dipped", "Ближний свет", 0x18FFB11E, 0, 2, 2, "EVENT", decimals = 0)
        addCanBit("can.light_main", "Дальний свет", 0x18FFB11E, 0, 0, 2, "EVENT", decimals = 0)
        addCanBit("can.light_reverse", "Задний ход", 0x18FFB11E, 1, 4, 2, "EVENT", decimals = 0)
    }

    private fun addEsp(id: String, title: String, key: String, unit: String, mode: String) {
        defs.add(SignalDef(id = id, title = title, source = "ESP", espKey = key, unit = unit, updateMode = mode))
    }

    private fun addCan(
        id: String, title: String, canId: Int,
        start: Int, len: Int, le: Boolean,
        scale: Float, offset: Float, unit: String, mode: String,
        decimals: Int = 1, displayUnit: String = "", displayScale: Float = 1f,
        displayOffset: Float = 0f, conversionType: String = "NONE", conversionDep: String = "",
        tlm: String = "", send: Boolean = false, enabled: Boolean = true
    ): SignalDef {
        val d = SignalDef(
            id = id, title = title, source = "CAN",
            canId = canId, startByte = start, length = len,
            littleEndian = le, scale = scale, offset = offset,
            unit = unit, updateMode = mode, enabled = enabled,
            tlmName = tlm, sendToEsp = send,
            decimals = decimals, displayUnit = displayUnit,
            displayScale = displayScale, displayOffset = displayOffset,
            conversionType = conversionType, conversionDep = conversionDep
        )
        defs.add(d); return d
    }

    private fun addCanSelector(
        id: String, title: String, canId: Int, selByte: Int, selVal: Int,
        start: Int, len: Int, scale: Float, unit: String, mode: String,
        decimals: Int = 1, tlm: String = "", send: Boolean = false
    ): SignalDef {
        val d = SignalDef(
            id = id, title = title, source = "CAN",
            canId = canId, selectorByte = selByte, selectorValue = selVal,
            startByte = start, length = len, littleEndian = true,
            scale = scale, unit = unit, updateMode = mode,
            tlmName = tlm, sendToEsp = send, decimals = decimals
        )
        defs.add(d); return d
    }

    private fun addCanBit(
        id: String, title: String, canId: Int,
        startByte: Int, bitStart: Int, bitLength: Int,
        mode: String, decimals: Int = 0, tlm: String = "", send: Boolean = false
    ): SignalDef {
        val d = SignalDef(
            id = id, title = title, source = "CAN",
            canId = canId, startByte = startByte, length = 1,
            littleEndian = true, scale = 1f, offset = 0f,
            unit = "", updateMode = mode,
            bitStart = bitStart, bitLength = bitLength,
            tlmName = tlm, sendToEsp = send, decimals = decimals
        )
        defs.add(d); return d
    }
}