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

    fun remove(id: String) {
        defs.removeAll { it.id == id }
        save()
    }

    fun resetToDefaults() {
        defs.clear()
        createDefaults()
        save()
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
        addEspDefaults()
        addEngine()
        addFuel()
        addPneumatics()
        addVehicle()
        addTransmission()
        addAux()
    }

    // ---------- ESP JSON ----------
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
        addEsp("esp.brk", "Стояночный тормоз ESP", "brk", "", "EVENT")
        addEsp("esp.lmask", "Маска света", "lmask", "", "EVENT")
        addEsp("esp.ped_b", "Педаль тормоза ESP", "ped_b", "", "EVENT")
        addEsp("esp.ped_c", "Педаль сцепления ESP", "ped_c", "", "EVENT")
    }

    // ---------- Двигатель ----------
    private fun addEngine() {
        addCan("can.rpm", "Обороты двигателя", 0x0CF00400, 3, 2, true, 0.125f, 0f, "об/мин", "FAST")
        addCan("can.torque_demand", "Запрошенный крутящий момент", 0x0CF00400, 1, 1, true, 1f, -125f, "%", "FAST")
        addCan("can.torque_actual", "Фактический крутящий момент", 0x0CF00400, 2, 1, true, 1f, -125f, "%", "FAST")
        addCan("can.accel_pedal", "Педаль акселератора", 0x0CF00300, 1, 1, true, 0.4f, 0f, "%", "FAST")
        addCan("can.engine_load", "Нагрузка двигателя", 0x0CF00300, 2, 1, true, 1f, 0f, "%", "FAST")
        addCan("can.coolant", "Температура ОЖ", 0x18FEEE00, 0, 1, true, 1f, -40f, "°C", "SLOW")
        addCan("can.oil_level", "Уровень масла", 0x18FEEF00, 2, 1, true, 0.4f, 0f, "%", "SLOW")
        addCan("can.oil_pressure", "Давление масла", 0x18FEEF00, 3, 1, true, 4f, 0f, "кПа", "FAST")
        addCan("can.engine_hours", "Моточасы", 0x18FEE500, 0, 4, true, 0.05f, 0f, "ч", "SLOW")
    }

    // ---------- Топливо ----------
    private fun addFuel() {
        addCan("can.fuel_level", "Уровень топлива", 0x18FEFC47, 1, 1, true, 0.4f, 0f, "%", "SLOW")
        addCan("can.fuel_used_total", "Общий расход топлива", 0x18FEE900, 4, 4, true, 0.5f, 0f, "л", "SLOW")
        addCan("can.fuel_rate", "Мгновенный расход", 0x18FEF200, 0, 2, true, 0.05f, 0f, "л/ч", "FAST")
        addCan("can.def_level", "Уровень DEF", 0x18FE5625, 0, 1, true, 0.4f, 0f, "%", "SLOW", enabled = false)
    }

    // ---------- Пневматика ----------
    private fun addPneumatics() {
        // Air Pressure Supply: подтверждены контуры 1 и 2 в байтах 2 и 3
        addCan("can.air_c1", "Воздух контур 1", 0x18FEAE30, 2, 1, true, 0.08f, 0f, "бар", "FAST")
        addCan("can.air_c2", "Воздух контур 2", 0x18FEAE30, 3, 1, true, 0.08f, 0f, "бар", "FAST")
        // Байты 0 и 1 — тоже похожи на давление, но не подтверждены
        addCan("can.air_c3", "Воздух (байт 0, не подтв.)", 0x18FEAE30, 0, 1, true, 0.08f, 0f, "бар", "SLOW", enabled = false)
        addCan("can.air_c4", "Воздух (байт 1, не подтв.)", 0x18FEAE30, 1, 1, true, 0.08f, 0f, "бар", "SLOW", enabled = false)
        addCan("can.brake_pedal", "Педаль тормоза EBC1", 0x18F0010B, 1, 1, true, 0.4f, 0f, "%", "FAST")
    }

    // ---------- Автомобиль: скорость, оси, пробег, тахограф ----------
    private fun addVehicle() {
        addCan("can.speed", "Скорость CAN", 0x18FEF127, 1, 2, true, 1f / 256f, 0f, "км/ч", "FAST")
        addCan("can.cc", "Круиз-задание CAN", 0x18FEF127, 5, 1, true, 1f, 0f, "км/ч", "SLOW")
        addCan("can.ambient", "Температура воздуха", 0x18FEF527, 3, 2, true, 0.03125f, -273f, "°C", "SLOW")
        addCan("can.baro", "Барометр", 0x18FEF527, 0, 1, true, 0.5f, 0f, "кПа", "SLOW")
        addCan("can.odo", "Одометр CAN", 0x18FEC1EE, 0, 4, true, 0.005f, 0f, "км", "SLOW")
        addCan("can.tacho_speed", "Скорость тахографа", 0x0CFE6CEE, 6, 2, true, 1f / 256f, 0f, "км/ч", "SLOW")
        addCan("can.tacho_driver1", "Статус водителя 1", 0x0CFE6CEE, 0, 1, true, 1f, 0f, "", "SLOW")

        addCanSelector("can.ax0", "Ось 1 CAN", 0x18FEEA17, 0, 0x0F, 1, 2, 0.5f, "кг", "SLOW")
        addCanSelector("can.ax1", "Ось 2 CAN", 0x18FEEA17, 0, 0x1F, 1, 2, 0.5f, "кг", "SLOW")
        addCanSelector("can.ax2", "Ось 3 CAN", 0x18FEEA17, 0, 0x2F, 1, 2, 0.5f, "кг", "SLOW")
    }

    // ---------- Трансмиссия ----------
    private fun addTransmission() {
        addCan("can.gear_selected", "Выбранная передача", 0x18F00503, 0, 1, true, 1f, -125f, "", "SLOW")
        addCan("can.gear_current", "Текущая передача", 0x18F00503, 3, 1, true, 1f, -125f, "", "SLOW")
        addCan("can.retarder", "Крутящий момент ретардера", 0x18F00029, 1, 1, true, 1f, -125f, "%", "SLOW")
    }

    // ---------- Вспомогательное ----------
    private fun addAux() {
        addCan("can.cruise_switch", "Переключатель круиза", 0x18FEF127, 4, 1, true, 1f, 0f, "", "SLOW")
    }

    // ---------- Хелперы ----------
    private fun addEsp(id: String, title: String, key: String, unit: String, mode: String) {
        defs.add(SignalDef(id = id, title = title, source = "ESP", espKey = key,
            unit = unit, updateMode = mode))
    }

    private fun addCan(
        id: String, title: String, canId: Int,
        start: Int, len: Int, le: Boolean,
        scale: Float, offset: Float, unit: String, mode: String,
        enabled: Boolean = true
    ): SignalDef {
        val d = SignalDef(
            id = id, title = title, source = "CAN",
            canId = canId, startByte = start, length = len,
            littleEndian = le, scale = scale, offset = offset,
            unit = unit, updateMode = mode, enabled = enabled
        )
        defs.add(d)
        return d
    }

    private fun addCanSelector(
        id: String, title: String, canId: Int,
        selByte: Int, selVal: Int,
        start: Int, len: Int, scale: Float, unit: String, mode: String
    ): SignalDef {
        val d = SignalDef(
            id = id, title = title, source = "CAN",
            canId = canId, selectorByte = selByte, selectorValue = selVal,
            startByte = start, length = len, littleEndian = true,
            scale = scale, unit = unit, updateMode = mode
        )
        defs.add(d)
        return d
    }
}