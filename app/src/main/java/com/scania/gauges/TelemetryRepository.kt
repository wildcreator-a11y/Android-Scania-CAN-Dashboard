package com.scania.gauges

import org.json.JSONObject
import java.util.Locale
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.CopyOnWriteArrayList

class TelemetryRepository(private val store: SignalStore) {
    private val values = ConcurrentHashMap<String, Float>()
    private val updated = ConcurrentHashMap<String, Long>()
    private val listeners = CopyOnWriteArrayList<() -> Unit>()
    private val decoder = CanDecoder(store)

    private var esp: EspSerialClient? = null
    private var can: GsUsbCanClient? = null

    fun attachEsp(client: EspSerialClient) {
        esp = client
        client.listener = ::onEspLine
    }

    fun attachCan(client: GsUsbCanClient) {
        can = client
        client.frameListener = { frame -> decoder.decode(frame, ::put) }
        client.errorListener = {}
    }

    fun addListener(l: () -> Unit) { listeners.add(l) }
    fun removeListener(l: () -> Unit) { listeners.remove(l) }

    fun get(id: String): Float? = values[id]
    fun ageMs(id: String): Long =
        updated[id]?.let { System.currentTimeMillis() - it } ?: Long.MAX_VALUE

    private fun put(id: String, value: Float) {
        values[id] = value
        updated[id] = System.currentTimeMillis()
        listeners.forEach { it() }
    }

    private fun onEspLine(line: String) {
        try {
            val o = JSONObject(line)
            val keys = o.keys()
            while (keys.hasNext()) {
                val key = keys.next()
                val v = o.get(key)
                if (v !is Number) continue
                val f = v.toFloat()
                val def = store.byEspKey(key)
                put(def?.id ?: "esp.$key", f)
            }
        } catch (_: Exception) {}
    }

    private fun first(vararg ids: String): Float? {
        for (id in ids) {
            val v = values[id]
            if (v != null && ageMs(id) < 5000) return v
        }
        return null
    }

    /** Отправляет реальные параметры в ESP строкой TLM:... (прошивку правим вручную). */
    fun sendOverridesToEsp() {
        val client = esp ?: return

        val spd = first("can.speed", "esp.spd")
        val rpm = first("can.rpm") ?: run {
            val eng = first("esp.eng")
            if (eng != null && eng > 0.5f) 650f else 0f
        }
        val temp = first("can.ambient", "esp.temp")
        val odo = first("can.odo", "esp.odo")

        val line = String.format(
            Locale.US,
            "TLM:spd=%.2f;rpm=%.0f;temp=%.1f;odo=%.1f",
            spd ?: 0f, rpm, temp ?: 0f, odo ?: 0f
        )
        client.sendLine(line)
    }
}