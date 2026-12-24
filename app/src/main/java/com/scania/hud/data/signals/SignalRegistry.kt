package com.scania.hud.data.signals

import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicLong

/** Raw latest-value store, deliberately independent of CAN IDs and instrument rendering. */
class SignalRegistry {
    private val values = ConcurrentHashMap<String, Signal>()
    private val packets = AtomicLong(0)
    private val malformed = AtomicLong(0)
    @Volatile private var lastPacketAtMs = 0L

    fun update(packet: Map<String, Any>, nowMs: Long = System.currentTimeMillis()) {
        packet.forEach { (key, value) -> values[key] = Signal(key, value, nowMs) }
        lastPacketAtMs = nowMs
        packets.incrementAndGet()
    }
    fun markMalformed() { malformed.incrementAndGet() }
    fun snapshot() = SignalSnapshot(values.toMap(), lastPacketAtMs, packets.get(), malformed.get())
} 
