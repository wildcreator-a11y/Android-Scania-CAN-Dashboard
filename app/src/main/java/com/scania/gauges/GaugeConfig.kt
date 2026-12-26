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
    var unit: String = ""
) {
    fun toJson(): JSONObject = JSONObject().apply {
        put("id", id)
        put("signalId", signalId)
        put("xPx", xPx)
        put("yPx", yPx)
        put("sizePx", sizePx)
        put("minVal", minVal.toDouble())
        put("maxVal", maxVal.toDouble())
        put("title", title)
        put("unit", unit)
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
            unit = o.optString("unit")
        )
    }
}