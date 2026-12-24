package com.scania.hud.data.signals

data class Signal(val key: String, val value: Any, val receivedAtMs: Long) {
    fun displayValue(): String = when (value) {
        is Double -> "%.1f".format(value)
        is Float -> "%.1f".format(value)
        else -> value.toString()
    }
}
data class SignalSnapshot(val signals: Map<String, Signal>, val lastPacketAtMs: Long, val packetCount: Long, val malformedCount: Long) 
