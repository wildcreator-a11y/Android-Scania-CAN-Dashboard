package com.scania.gauges.data.signals

import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicLong

/** Stores latest values and receive timestamps without a fixed JSON schema. */
class SignalRegistry {
    private val values = ConcurrentHashMap<String, Signal>()
    private val packets = AtomicLong(0)
    private val malformed = AtomicLong(0)
    @Volatile private var lastPacketAtMs = 0L

    fun update(packet: Map<String, Any?>, nowMs: Long = System.currentTimeMillis()) {
        packet.forEach { (key, value) -> values[key] = Signal(key, value, nowMs) }
        lastPacketAtMs = nowMs
        packets.incrementAndGet()
    }

    fun markMalformed() { malformed.incrementAndGet() }

    fun snapshot() = SignalSnapshot(values.toMap(), lastPacketAtMs, packets.get(), malformed.get())
}
