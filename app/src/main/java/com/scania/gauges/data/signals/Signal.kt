package com.scania.gauges.data.signals

import org.json.JSONArray
import org.json.JSONObject

 data class Signal(val key: String, val value: Any?, val receivedAtMs: Long) {
    fun displayValue(): String = when (value) {
        null -> "null"
        is Double -> "%.2f".format(java.util.Locale.US, value)
        is Float -> "%.2f".format(java.util.Locale.US, value)
        is Map<*, *> -> JSONObject(value).toString()
        is List<*> -> JSONArray(value).toString()
        else -> value.toString()
    }
}

data class SignalSnapshot(
    val signals: Map<String, Signal>,
    val lastPacketAtMs: Long,
    val packetCount: Long,
    val malformedCount: Long
)
