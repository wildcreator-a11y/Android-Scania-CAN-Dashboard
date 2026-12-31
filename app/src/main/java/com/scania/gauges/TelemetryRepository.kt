package com.scania.gauges

import org.json.JSONObject
import java.util.Locale
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.CopyOnWriteArrayList

class TelemetryRepository(private val store: SignalStore) {
    private val values = ConcurrentHashMap<String, Float>()
    private val updated = ConcurrentHashMap<String, Long>()
    private val listeners = CopyOnWriteArrayList<() -> Unit>()
    private val rawListeners = CopyOnWriteArrayList<(CanFrame) -> Unit>()
    private val decoder = CanDecoder(store)

    private var esp: EspSerialClient? = null
    private var can: GsUsbCanClient? = null
    private var textParser: TextInfoParser? = null
    private var j1939: J1939Client? = null
    private var ttsMonitor: TtsMonitorStore? = null
    @Volatile private var lastEspTx = 0L
    @Volatile private var lastNotifyMs = 0L
    @Volatile private var canFrames = 0L
    @Volatile private var canErrors = 0L

    private var cachedStoreVersion = -1L
    private var cachedEspTxDefs: List<SignalDef> = emptyList()
    private val lastSlowTxMs = ConcurrentHashMap<String, Long>()

    fun attachEsp(client: EspSerialClient) {
        esp = client
        client.listener = ::onEspLine
    }

    fun attachCan(client: GsUsbCanClient) {
        can = client
        client.frameListener = { frame ->
            canFrames++
            rawListeners.forEach { it(frame) }
            textParser?.onFrame(frame)
            j1939?.onFrame(frame)
            ttsMonitor?.onFrame(frame)
            decoder.decode(frame, ::put)
        }
        client.errorListener = { canErrors++ }
    }

    fun attachTextParser(p: TextInfoParser) { textParser = p }
    fun attachJ1939(client: J1939Client) { j1939 = client }
    fun attachTtsMonitor(m: TtsMonitorStore) { ttsMonitor = m }
    fun addRawListener(l: (CanFrame) -> Unit) { rawListeners.add(l) }
    fun removeRawListener(l: (CanFrame) -> Unit) { rawListeners.remove(l) }
    fun getCanFrames(): Long = canFrames
    fun getCanErrors(): Long = canErrors
    fun addListener(l: () -> Unit) { listeners.add(l) }
    fun removeListener(l: () -> Unit) { listeners.remove(l) }

    fun get(id: String): Float? = values[id]
    fun ageMs(id: String): Long = updated[id]?.let { System.currentTimeMillis() - it } ?: Long.MAX_VALUE

    fun put(id: String, value: Float) {
        val def = store.byId(id) ?: return
        if (!def.enabled) return
        val now = System.currentTimeMillis()
        values[id] = value
        updated[id] = now
        if (now - lastNotifyMs >= 50) {
            lastNotifyMs = now
            listeners.forEach { it() }
        }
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
                val defs = store.byEspKeyAll(key)
                if (defs.isEmpty()) {
                    put("esp.$key", f)
                    continue
                }
                for (d in defs) {
                    if (d.bitLength > 0) {
                        val rawInt = f.toInt()
                        val mask = (1 shl d.bitLength) - 1
                        val extracted = (rawInt shr d.bitStart) and mask
                        put(d.id, extracted.toFloat())
                    } else {
                        put(d.id, f)
                    }
                }
            }
        } catch (_: Exception) {}
    }

    fun sendOverridesToEsp(intervalMs: Int = 200) {
        val client = esp ?: return
        val now = System.currentTimeMillis()
        if (now - lastEspTx < intervalMs) return
        lastEspTx = now

        if (store.version != cachedStoreVersion) {
            cachedEspTxDefs = store.all().filter { it.sendToEsp && it.tlmName.isNotEmpty() }
            cachedStoreVersion = store.version
        }

        val sb = StringBuilder("TLM:")
        var count = 0
        for (i in cachedEspTxDefs.indices) {
            val def = cachedEspTxDefs[i]
            val v = values[def.id] ?: continue
            if (ageMs(def.id) > 5000) continue

            if (def.updateMode == "SLOW") {
                val lastTx = lastSlowTxMs[def.id] ?: 0L
                if (now - lastTx < 1000L) continue
                lastSlowTxMs[def.id] = now
            }

            if (count > 0) sb.append(';')
            sb.append(def.tlmName).append('=').append(String.format(Locale.US, "%.2f", v))
            count++
        }
        if (count > 0) client.sendLine(sb.toString())
    }
}
