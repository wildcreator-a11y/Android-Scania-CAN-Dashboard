package com.scania.gauges

import android.content.Context
import org.json.JSONArray
import java.io.File
import java.util.concurrent.ConcurrentHashMap

class SignalStore(ctx: Context) {
    private val appCtx = ctx.applicationContext
    private val file = File(appCtx.filesDir, "signals.json")
    private val defs = mutableListOf<SignalDef>()

    private val byIdMap = ConcurrentHashMap<String, SignalDef>()
    private val byCanIdMap = ConcurrentHashMap<Int, List<SignalDef>>()
    private val byEspKeyMap = ConcurrentHashMap<String, List<SignalDef>>()

    var version: Long = 0
        private set

    companion object { const val DEFAULTS_REV = 13 }

    init {
        if (!load()) {
            createDefaults(); save(); markDefaultsRev()
        } else {
            autoMigrate()
        }
        ensureVirtualSignals()
        rebuildIndexes()
    }

    private fun ensureVirtualSignals() {
        var added = false
        if (defs.none { it.id == "virt.fuel_l100km" }) {
            defs.add(SignalDef(id = "virt.fuel_l100km", title = "Расход топлива (л/100км)", source = "VIRT", unit = "л/100км", updateMode = "FAST"))
            added = true
        }
        if (defs.none { it.id == "virt.baro_altitude" }) {
            defs.add(SignalDef(id = "virt.baro_altitude", title = "Высота (барометр + GPS)", source = "VIRT", unit = "м", updateMode = "SLOW"))
            added = true
        }
     if (defs.none { it.id == "virt.grade_deg" }) {
         defs.add(SignalDef(id = "virt.grade_deg", title = "Уклон дороги (градусы)", source = "VIRT", unit = "°", updateMode = "FAST"))
         added = true
     }
     if (defs.none { it.id == "virt.grade_pct" }) {
         defs.add(SignalDef(id = "virt.grade_pct", title = "Уклон дороги (проценты)", source = "VIRT", unit = "%", updateMode = "FAST"))
         added = true
     }


     if (defs.none { it.id == "virt.retarder_on" }) {
         defs.add(SignalDef(id = "virt.retarder_on", title = "Ретардер активен", source = "VIRT", unit = "", updateMode = "EVENT"))
         added = true
     }
     if (defs.none { it.id == "virt.steer_straight" }) {
         defs.add(SignalDef(id = "virt.steer_straight", title = "Руль прямо (-3°..+3°)", source = "VIRT", unit = "", updateMode = "EVENT"))
         added = true
     }

        if (added) save()
    }

    private fun prefs() = appCtx.getSharedPreferences("scania_signals", Context.MODE_PRIVATE)
    private fun markDefaultsRev() { prefs().edit().putInt("defaults_rev", DEFAULTS_REV).apply() }

    private fun rebuildIndexes() {
        byIdMap.clear()
        for (d in defs) byIdMap[d.id] = d

        byCanIdMap.clear()
        defs.filter { it.source == "CAN" && it.enabled }
            .groupBy { it.canId }
            .forEach { (k, v) -> byCanIdMap[k] = v }

        byEspKeyMap.clear()
        defs.filter { it.source == "ESP" }
            .groupBy { it.espKey }
            .forEach { (k, v) -> byEspKeyMap[k] = v }
    }

    fun all(): List<SignalDef> = defs.toList()
    fun byId(id: String): SignalDef? = byIdMap[id]
    fun byEspKey(key: String): SignalDef? = byEspKeyMap[key]?.firstOrNull()
    fun byEspKeyAll(key: String): List<SignalDef> = byEspKeyMap[key] ?: emptyList()
    fun byCanId(canId: Int): List<SignalDef> = byCanIdMap[canId] ?: emptyList()



    fun upsert(d: SignalDef) {
        defs.removeAll { it.id == d.id }
        defs.add(d)
        rebuildIndexes()
    }

    fun remove(id: String) {
        defs.removeAll { it.id == id }
        rebuildIndexes()
        save()
    }

    fun replaceAll(newDefs: List<SignalDef>) {
        defs.clear()
        defs.addAll(newDefs)
        rebuildIndexes()
        save()
    }

    fun resetToDefaults() {
        defs.clear()
        createDefaults()
        rebuildIndexes()
        save()
        markDefaultsRev()
    }

    fun save() {
        try {
            val arr = JSONArray(); defs.forEach { arr.put(it.toJson()) }
            file.writeText(arr.toString(2))
        } catch (_: Exception) {}
        rebuildIndexes()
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
        val rev = prefs().getInt("defaults_rev", 1)
        if (rev < DEFAULTS_REV) {
            val backupById = defs.associateBy { it.id }
            defs.clear(); createDefaults()
            val defaults = defs.toList()
            val defaultIds = defaults.map { it.id }.toSet()
            defs.clear()
            for (d in defaults) {
                if (d.id.startsWith("tts.")) defs.add(d)
                else defs.add(backupById[d.id] ?: d)
            }
            for (c in backupById.values) if (c.id !in defaultIds) defs.add(c)
            prefs().edit().putInt("defaults_rev", DEFAULTS_REV).apply()
            changed = true
        }
        if (changed) save()
    }

    private fun createDefaults() {
        addEsp("esp.ign", "Зажигание", "ign", "", "EVENT")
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
        addEsp("esp.ill_pct", "Яркость ILL", "ill_pct", "%", "FAST")
        addEsp("esp.night", "Режим Ночь ESP", "night", "", "EVENT")
        addEsp("esp.acc", "Выход ACC", "acc", "", "EVENT")
        addEsp("esp.ill", "Выход ILL", "ill", "", "EVENT")
        addEsp("esp.rev", "Выход REV", "rev", "", "EVENT")
        addEsp("esp.brk", "Стояночный тормоз", "brk", "", "EVENT")
        addEsp("esp.lmask", "Маска света (ESP)", "lmask", "маска", "EVENT")
        addEsp("esp.ped_b", "Педаль тормоза ESP", "ped_b", "", "EVENT")
        addEsp("esp.ped_c", "Педаль сцепления ESP", "ped_c", "", "EVENT")

        addCan("can.rpm", "Обороты двигателя", 0x0CF00400, 3, 2, true, 0.125f, 0f, "об/мин", "FAST", "rpm", true)
        addCan("can.torque_demand", "Запрошенный момент", 0x0CF00400, 1, 1, true, 1f, -125f, "%", "FAST")
        addCan("can.torque_actual", "Фактический момент", 0x0CF00400, 2, 1, true, 1f, -125f, "%", "FAST")
        addCan("can.accel_pedal", "Педаль акселератора", 0x0CF00300, 1, 1, true, 0.4f, 0f, "%", "FAST", "pedal")
        addCan("can.engine_load", "Нагрузка двигателя", 0x0CF00300, 2, 1, true, 1f, 0f, "%", "FAST", "load")
        addCan("can.coolant", "Температура ОЖ", 0x18FEEE00, 0, 1, true, 1f, -40f, "°C", "SLOW", "coolant")
        addCan("can.oil_level", "Уровень масла", 0x18FEEF00, 2, 1, true, 0.4f, 0f, "%", "SLOW", "oil_lvl")
        addCan("can.oil_pressure", "Давление масла", 0x18FEEF00, 3, 1, true, 4f, 0f, "кПа", "FAST", "oil_prs")
        addCan("can.engine_hours", "Моточасы", 0x18FEE500, 0, 4, true, 0.05f, 0f, "ч", "SLOW", "hours")

        addCan("can.fuel_level", "Уровень топлива", 0x18FEFC47, 1, 1, true, 0.4f, 0f, "%", "SLOW", "fuel", true)
        addCan("can.fuel_used_total", "Общий расход топлива", 0x18FEE900, 4, 4, true, 0.5f, 0f, "л", "SLOW", "fuel_used")
        addCan("can.fuel_rate", "Мгновенный расход (л/ч)", 0x18FEF200, 0, 2, true, 0.05f, 0f, "л/ч", "FAST", "fuel_rate")

        addCan("can.air_c1", "Воздух контур 1", 0x18FEAE30, 2, 1, true, 0.08f, 0f, "бар", "FAST", "air1")
        addCan("can.air_c2", "Воздух контур 2", 0x18FEAE30, 3, 1, true, 0.08f, 0f, "бар", "FAST", "air2")
        addCan("can.air_c3", "Воздух контур 3 (ручник)", 0x18FEAE30, 1, 1, true, 0.08f, 0f, "бар", "FAST", "air3")
        addCan("can.brake_pedal", "Педаль тормоза EBC1", 0x18F0010B, 1, 1, true, 0.4f, 0f, "%", "FAST", "brake")

        addCan("can.speed", "Скорость CAN", 0x18FEF127, 1, 2, true, 1f / 256f, 0f, "км/ч", "FAST", "spd", true)
        addCan("can.cc", "Круиз-задание CAN", 0x18FEF127, 5, 1, true, 1f, 0f, "км/ч", "SLOW", "cc")
        addCan("can.ambient", "Температура воздуха", 0x18FEF527, 3, 2, true, 0.03125f, -273f, "°C", "SLOW", "temp", true)
        addCan("can.baro", "Барометр", 0x18FEF527, 0, 1, true, 0.5f, 0f, "кПа", "SLOW", "baro")
        addCan("can.odo", "Одометр CAN (5м)", 0x18FEC1EE, 0, 4, true, 0.005f, 0f, "км", "SLOW", "odo", true)
        addCan("can.tacho_speed", "Скорость тахографа", 0x0CFE6CEE, 6, 2, true, 1f / 256f, 0f, "км/ч", "SLOW", "tacho_spd")
        addCanSelector("can.ax0", "Ось 1 CAN", 0x18FEEA17, 0, 0x0F, 1, 2, 0.5f, "кг", "SLOW", "ax0")
        addCanSelector("can.ax1", "Ось 2 CAN", 0x18FEEA17, 0, 0x1F, 1, 2, 0.5f, "кг", "SLOW", "ax1")
        addCanSelector("can.ax2", "Ось 3 CAN", 0x18FEEA17, 0, 0x2F, 1, 2, 0.5f, "кг", "SLOW", "ax2")

        addCan("can.gear_selected", "Выбранная передача", 0x18F00503, 0, 1, true, 1f, -125f, "", "EVENT", "gear_sel")
        addCan("can.gear_current", "Текущая передача", 0x18F00503, 3, 1, true, 1f, -125f, "", "EVENT", "gear_cur")
        addCan("can.retarder", "Крутящий момент ретардера", 0x18F00029, 1, 1, true, 1f, -125f, "%", "FAST", "retarder")

        addCan("can.steer_angle", "Угол поворота руля", 0x14F0090B, 0, 2, true, 0.05595f, -1797.66f, "°", "FAST", "steer")
        addCan("can.yaw_rate", "Скорость рыскания", 0x14F0090B, 3, 2, true, 0.0001220703f, -3.92f, "рад/с", "FAST", "yaw")
        addCan("can.lat_accel", "Боковое ускорение", 0x14F0090B, 5, 2, true, 0.00048828125f, -15.687f, "м/с²", "FAST", "latacc")
        addCan("can.long_accel", "Продольное ускорение", 0x14F0090B, 7, 1, true, 0.1f, -12.5f, "м/с²", "FAST", "longacc")

        addEspBit("esp.light_drl", "ДХО (ESP)", "lmask", 0, 1)
        addEspBit("esp.light_pos", "Габариты (ESP)", "lmask", 1, 1)
        addEspBit("esp.light_dipped", "Ближний свет (ESP)", "lmask", 2, 1)
        addEspBit("esp.light_main", "Дальний свет (ESP)", "lmask", 3, 1)
        addEspBit("esp.light_reverse", "Задний ход (ESP)", "lmask", 4, 1)

             val TTS = 0x18FD7D17
     addTtsLamp("tts.general_warning", "Предупреждение (блок 0x80)", TTS, 0x80, 0x0F, 1, 0)
     addTtsLamp("tts.park_brake", "Ручник установлен (блок 0x80 B3[1:0])", TTS, 0x80, 0x0F, 3, 0)
     addTtsLamp("tts.brake_fault", "Малое давление воздуха (блок 0x80)", TTS, 0x80, 0x0F, 4, 0)
     addTtsLamp("tts.coolant_state", "Температура ОЖ TTS (0x80 B5[1:0]: 1=жар, 3=хол)", TTS, 0x80, 0x0F, 5, 0)
     addTtsLamp("tts.high_beam", "Дальний свет (TTS 0xA1)", TTS, 0x01, 0x0F, 0, 5, bitLen = 1)
     addTtsLamp("tts.air_suspension", "Подвеска вне транс. пол. (TTS 0x82)", TTS, 0x02, 0x0F, 1, 0)
     addTtsLamp("tts.lift_axle_truck", "Перенос нагрузки на ось (TTS 0x83)", TTS, 0x03, 0x0F, 2, 0)
     addTtsLamp("tts.seatbelt", "Ремень не пристегнут (блок 0x83 B2[1:0])", TTS, 0x83, 0x0F, 2, 0)

     defs.add(SignalDef(id = "gps.altitude", title = "Высота GPS", source = "GPS", unit = "м", updateMode = "SLOW"))
     defs.add(SignalDef(id = "virt.fuel_l100km", title = "Расход топлива (л/100км)", source = "VIRT", unit = "л/100км", updateMode = "FAST"))
     defs.add(SignalDef(id = "virt.baro_altitude", title = "Высота (барометр + GPS)", source = "VIRT", unit = "м", updateMode = "SLOW"))
     defs.add(SignalDef(id = "virt.retarder_on", title = "Ретардер активен", source = "VIRT", unit = "", updateMode = "EVENT"))
     defs.add(SignalDef(id = "virt.steer_straight", title = "Руль прямо (-3°..+3°)", source = "VIRT", unit = "", updateMode = "EVENT"))
     defs.add(SignalDef(id = "virt.grade_deg", title = "Уклон дороги (градусы)", source = "VIRT", unit = "°", updateMode = "FAST"))
     defs.add(SignalDef(id = "virt.grade_pct", title = "Уклон дороги (проценты)", source = "VIRT", unit = "%", updateMode = "FAST"))

}
private fun addEsp(id: String, title: String, key: String, unit: String, mode: String) {
defs.add(SignalDef(id = id, title = title, source = "ESP", espKey = key, unit = unit, updateMode = mode))
}
private fun addEspBit(id: String, title: String, key: String, bitStart: Int, bitLength: Int) {
defs.add(SignalDef(id = id, title = title, source = "ESP", espKey = key, bitStart = bitStart, bitLength = bitLength, unit = "", updateMode = "EVENT"))
}
private fun addCan(id: String, title: String, canId: Int, start: Int, len: Int, le: Boolean,
scale: Float, offset: Float, unit: String, mode: String, tlm: String = "", send: Boolean = false) {
defs.add(SignalDef(id = id, title = title, source = "CAN", canId = canId, startByte = start, length = len,
littleEndian = le, scale = scale, offset = offset, unit = unit, updateMode = mode, tlmName = tlm, sendToEsp = send))
}
private fun addCanSelector(id: String, title: String, canId: Int, selByte: Int, selVal: Int,
start: Int, len: Int, scale: Float, unit: String, mode: String, tlm: String = "") {
defs.add(SignalDef(id = id, title = title, source = "CAN", canId = canId, selectorByte = selByte, selectorValue = selVal,
startByte = start, length = len, littleEndian = true, scale = scale, unit = unit, updateMode = mode, tlmName = tlm))
}
private fun addTtsLamp(id: String, title: String, canId: Int, block: Int, mask: Int, byte: Int, bit: Int, bitLen: Int = 2) {
defs.add(SignalDef(id = id, title = title, source = "CAN", canId = canId,
selectorByte = 0, selectorValue = block, selectorMask = mask,
startByte = byte, length = 1, bitStart = bit, bitLength = bitLen, updateMode = "EVENT"))
}
}