package com.scania.gauges

import org.json.JSONObject

data class GaugeConfig(
    var id: String = "",
    var signalId: String = "",
    var xPx: Int = 100,
    var yPx: Int = 60,
    var sizePx: Int = 340,
    var minVal: Float = 0f,
    var maxVal: Float = 100f,
    var title: String = "",
    var unit: String = "",
    var gaugeType: String = "numeric",  // "numeric", "accel", "steer", "lamp"
    var signalId2: String = "",
    var lampIcon: String = "",
    var lampOnThreshold: Float = 0.5f
) {
    fun toJson(): JSONObject = JSONObject().apply {
        put("id", id); put("signalId", signalId)
        put("xPx", xPx); put("yPx", yPx); put("sizePx", sizePx)
        put("minVal", minVal.toDouble()); put("maxVal", maxVal.toDouble())
        put("title", title); put("unit", unit)
        put("gaugeType", gaugeType); put("signalId2", signalId2)
        put("lampIcon", lampIcon); put("lampOnThreshold", lampOnThreshold.toDouble())
    }

    companion object {
        fun fromJson(o: JSONObject): GaugeConfig = GaugeConfig(
            id = o.optString("id"),
            signalId = o.optString("signalId"),
            xPx = o.optInt("xPx", 100),
            yPx = o.optInt("yPx", 60),
            sizePx = o.optInt("sizePx", 340),
            minVal = o.optDouble("minVal", 0.0).toFloat(),
            maxVal = o.optDouble("maxVal", 100.0).toFloat(),
            title = o.optString("title"),
            unit = o.optString("unit"),
            gaugeType = o.optString("gaugeType", "numeric"),
            signalId2 = o.optString("signalId2", ""),
            lampIcon = o.optString("lampIcon", ""),
            lampOnThreshold = o.optDouble("lampOnThreshold", 0.5).toFloat()
        )
    }
}