package com.scania.gauges

import org.json.JSONObject
import java.util.Locale
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.CopyOnWriteArrayList

class TelemetryRepository(private val store: SignalStore) {
    private val values = ConcurrentHashMap<String, Float>()
    private val rawValues = ConcurrentHashMap<String, Long>()
    private val updated = ConcurrentHashMap<String, Long>()
    private val lastUiUpdate = ConcurrentHashMap<String, Long>()
    private val listeners = CopyOnWriteArrayList<() -> Unit>()
    private val decoder = CanDecoder(store)

    private var esp: EspSerialClient? = null
    private var can: GsUsbCanClient? = null
    private var textParser: TextInfoParser? = null
    @Volatile private var lastEspTx = 0L
    @Volatile private var canFrames = 0L
    @Volatile private var canErrors = 0L

    fun attachEsp(client: EspSerialClient) {
        esp = client
        client.listener = ::onEspLine
    }

    fun attachCan(client: GsUsbCanClient) {
        can = client
        client.frameListener = { frame ->
            canFrames++
            textParser?.onFrame(frame)
            decoder.decode(frame, ::put)
        }
        client.errorListener = { canErrors++ }
    }

    fun attachTextParser(p: TextInfoParser) {
        textParser = p
    }

    fun getCanFrames(): Long = canFrames
    fun getCanErrors(): Long = canErrors

    fun addListener(l: () -> Unit) { listeners.add(l) }
    fun removeListener(l: () -> Unit) { listeners.remove(l) }

    fun get(id: String): Float? = values[id]
    fun ageMs(id: String): Long =
        updated[id]?.let { System.currentTimeMillis() - it } ?: Long.MAX_VALUE

    private fun put(id: String, value: Float) {
        val now = System.currentTimeMillis()
        val def = store.byId(id) ?: return
        if (!def.enabled) return

        val prevRaw = rawValues[id]
        val newRaw = value.toRawBits().toLong()
        val changed = prevRaw == null || prevRaw != newRaw

        val mode = def.updateMode
        val minInterval = when (mode) {
            "FAST" -> 100L
            "SLOW" -> 1000L
            else -> Long.MAX_VALUE
        }
        val last = lastUiUpdate[id] ?: 0L

        val shouldUpdate = when (mode) {
            "EVENT" -> changed
            else -> (now - last) >= minInterval
        }

        if (!shouldUpdate) return

        rawValues[id] = newRaw
        lastUiUpdate[id] = now
        values[id] = value
        updated[id] = now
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

    fun getDisplayValue(signalId: String): Float? {
    val raw = values[signalId] ?: return null
    val def = store.byId(signalId) ?: return raw
    val deps = HashMap<String, Float>()
    if (def.conversionDep.isNotEmpty()) {
        values[def.conversionDep]?.let { deps[def.conversionDep] = it }
    }
    return def.convert(raw, deps)
    }

fun getDisplayUnit(signalId: String): String =
    store.byId(signalId)?.displayUnitEffective() ?: ""

fun getDisplayDecimals(signalId: String): Int =
    store.byId(signalId)?.decimals ?: 1

    fun sendOverridesToEsp(intervalMs: Int = 200) {
        val client = esp ?: return
        val now = System.currentTimeMillis()
        if (now - lastEspTx < intervalMs) return
           lastEspTx = now

        val parts = mutableListOf<String>()
        for (def in store.all()) {
        if (!def.sendToEsp || def.tlmName.isEmpty()) continue
           val v = values[def.id] ?: continue
        if (ageMs(def.id) > 5000) continue
           parts.add("${def.tlmName}=${String.format(Locale.US, "%.2f", v)}")
    }

    if (parts.isEmpty()) return
    val line = "TLM:" + parts.joinToString(";")
    client.sendLine(line)
}
}