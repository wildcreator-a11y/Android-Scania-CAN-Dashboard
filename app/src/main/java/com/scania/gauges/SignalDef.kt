package com.scania.gauges

import org.json.JSONObject

data class SignalDef(
    var id: String = "",
    var title: String = "",
    var source: String = "CAN",
    var espKey: String = "",

    var canId: Int = 0,
    var startByte: Int = 0,
    var length: Int = 1,
    var littleEndian: Boolean = true,
    var scale: Float = 1f,
    var offset: Float = 0f,
    var unit: String = "",

    var selectorByte: Int = -1,
    var selectorValue: Int = 0,
    var selectorMask: Int = 0xFF,

    var bitStart: Int = -1,
    var bitLength: Int = 0,

    var updateMode: String = "EVENT",
    var enabled: Boolean = true,

    var tlmName: String = "",
    var sendToEsp: Boolean = false
) {
    fun toJson(): JSONObject = JSONObject().apply {
        put("id", id); put("title", title); put("source", source)
        put("espKey", espKey); put("canId", canId)
        put("startByte", startByte); put("length", length)
        put("littleEndian", littleEndian)
        put("scale", scale.toDouble()); put("offset", offset.toDouble())
        put("unit", unit)
        put("selectorByte", selectorByte); put("selectorValue", selectorValue)
        put("selectorMask", selectorMask)
        put("bitStart", bitStart); put("bitLength", bitLength)
        put("updateMode", updateMode); put("enabled", enabled)
        put("tlmName", tlmName); put("sendToEsp", sendToEsp)
    }

    companion object {
        fun fromJson(o: JSONObject): SignalDef = SignalDef(
            id = o.optString("id"),
            title = o.optString("title", o.optString("id")),
            source = o.optString("source", "CAN"),
            espKey = o.optString("espKey", ""),
            canId = o.optInt("canId", 0),
            startByte = o.optInt("startByte", 0),
            length = o.optInt("length", 1),
            littleEndian = o.optBoolean("littleEndian", true),
            scale = o.optDouble("scale", 1.0).toFloat(),
            offset = o.optDouble("offset", 0.0).toFloat(),
            unit = o.optString("unit", ""),
            selectorByte = o.optInt("selectorByte", -1),
            selectorValue = o.optInt("selectorValue", 0),
            selectorMask = o.optInt("selectorMask", 0xFF),
            bitStart = o.optInt("bitStart", -1),
            bitLength = o.optInt("bitLength", 0),
            updateMode = o.optString("updateMode", "EVENT"),
            enabled = o.optBoolean("enabled", true),
            tlmName = o.optString("tlmName", ""),
            sendToEsp = o.optBoolean("sendToEsp", false)
        )
    }
}

