package com.scania.gauges

import org.json.JSONObject

data class GaugeConfig(
    var id: String = "",
    var signalId: String = "",
    var screenIndex: Int = 0,
    var isWidget: Boolean = false,
    var xPx: Int = 100,
    var yPx: Int = 60,
    var sizePx: Int = 340,
    var widthFactor: Float = 1f,
    var minVal: Float = 0f,
    var maxVal: Float = 100f,
    var alarmMin: Float = Float.NaN,
    var alarmMax: Float = Float.NaN,
    var graphAutoScale: Boolean = true,
    var showGraph: Boolean = true,
    var accentColor: Int = 0xFF7CFF00.toInt(),
    var secondaryColor: Int = 0xFFE53935.toInt(),
    var title: String = "",
    var unit: String = "",
    var gaugeType: String = "numeric",
    var signalId2: String = "",
    var lampIcon: String = "",
    var lampOnValue: Float = 1f,
    var hideLabel: Boolean = false,
    var transparentBg: Boolean = false,
    var coolantHotThr: Float = 98f,
    var coolantColdThr: Float = 55f,
    var clusterLampsRaw: String = "low_fuel,coolant_temp,tts.seatbelt,tts.park_brake,tts.brake_fault,tts.general_warning",
    var clusterIntervalSec: Float = 2.0f,

    // Параметры индикатора уклона (incline)
    var inclineWindowM: Float = 30f,
    var inclineAlarmDeg: Float = 6.0f,
    var inclineCircleColor: Int = 0xFFB0BEC5.toInt(),
    var inclineTruckColor: Int = 0xFF111111.toInt(),
    var inclineHorizonColor: Int = 0xFFFFFFFF.toInt(),
    var inclineTextColor: Int = 0xFFFFFFFF.toInt(),
    var inclineAlarmColor: Int = 0xFFFF2A2A.toInt(),

    // Параметры бухгалтерского учета топлива (fuel_acc)
    var accFuelCorr: Float = 1.0f,
    var accDistCorr: Float = 1.0f,
    var accBaseL100: Float = 25.0f,
    var accSurchargeL100: Float = 1.0f,
    var accTonCoeff: Float = 1.3f,
    var accWinterCoeff: Float = 0.05f,
    var accWinterCountryEnabled: Boolean = true,
    var accWinterRange: String = "01.11-31.03",
    var accHeaterEnabled: Boolean = true,
    var accHeaterLPerNight: Float = 2.4f,
    var accHeaterRange: String = "15.10-15.04",

    var customIconOnPath: String = "",
    var customIconOffPath: String = "",
    var decimals: Int = 1,
    var displayUnit: String = "",
    var displayScale: Float = 1f,
    var displayOffset: Float = 0f,
    var conversionType: String = "NONE",
    var conversionDep: String = "",
    var flipH: Boolean = false,
    var flipV: Boolean = false,
    var tankCount: Int = 2,
    var thr1: Float = 8800f,
    var thr2: Float = 10000f,
    var thr3: Float = 9000f,
    var thr23: Float = 15000f,
    var tripFieldsMask: Int = 0xFF,
    var tripConfirmReset: Boolean = true,
    var overlayEnabled: Boolean = false,
    var overlayX: Int = 40,
    var overlayY: Int = 40,
    var overlayWidthPx: Int = 0,
    var overlaySizePx: Int = 220,
    var overlayAlpha: Int = 210
) {
    fun convert(raw: Float?, dep: Float?, switchSpeedKmh: Float = 15.0f): Float? {
        if (raw == null) return null
        val scaled = raw * displayScale + displayOffset
        return when (conversionType) {
            "FUEL_L100KM" -> if (dep == null || dep < switchSpeedKmh || dep <= 1f) scaled else (scaled * 100f / dep).coerceIn(0f, 250f)
            else -> scaled
        }
    }

    fun effectiveUnit(baseUnit: String, dep: Float?, switchSpeedKmh: Float = 15.0f): String {
        if (conversionType == "FUEL_L100KM" || signalId == "virt.fuel_l100km") {
            return if (dep == null || dep < switchSpeedKmh) "л/ч" else "л/100км"
        }
        return displayUnit.ifEmpty { baseUnit }
    }

    fun toJson(): JSONObject = JSONObject().apply {
        put("id", id); put("signalId", signalId); put("screenIndex", screenIndex); put("isWidget", isWidget)
        put("xPx", xPx); put("yPx", yPx); put("sizePx", sizePx); put("widthFactor", widthFactor.toDouble())
        put("minVal", minVal.toDouble()); put("maxVal", maxVal.toDouble())
        if (!alarmMin.isNaN()) put("alarmMin", alarmMin.toDouble())
        if (!alarmMax.isNaN()) put("alarmMax", alarmMax.toDouble())
        put("graphAutoScale", graphAutoScale); put("showGraph", showGraph)
        put("accentColor", accentColor); put("secondaryColor", secondaryColor)
        put("title", title); put("unit", unit); put("gaugeType", gaugeType); put("signalId2", signalId2)
        put("lampIcon", lampIcon); put("lampOnValue", lampOnValue.toDouble()); put("hideLabel", hideLabel)
        put("transparentBg", transparentBg)
        put("coolantHotThr", coolantHotThr.toDouble()); put("coolantColdThr", coolantColdThr.toDouble())
        put("clusterLampsRaw", clusterLampsRaw); put("clusterIntervalSec", clusterIntervalSec.toDouble())

        put("inclineWindowM", inclineWindowM.toDouble()); put("inclineAlarmDeg", inclineAlarmDeg.toDouble())
        put("inclineCircleColor", inclineCircleColor); put("inclineTruckColor", inclineTruckColor)
        put("inclineHorizonColor", inclineHorizonColor); put("inclineTextColor", inclineTextColor)
        put("inclineAlarmColor", inclineAlarmColor)

        put("accFuelCorr", accFuelCorr.toDouble()); put("accDistCorr", accDistCorr.toDouble())
        put("accBaseL100", accBaseL100.toDouble()); put("accSurchargeL100", accSurchargeL100.toDouble())
        put("accTonCoeff", accTonCoeff.toDouble()); put("accWinterCoeff", accWinterCoeff.toDouble())
        put("accWinterCountryEnabled", accWinterCountryEnabled); put("accWinterRange", accWinterRange)
        put("accHeaterEnabled", accHeaterEnabled); put("accHeaterLPerNight", accHeaterLPerNight.toDouble())
        put("accHeaterRange", accHeaterRange)

        put("customIconOnPath", customIconOnPath); put("customIconOffPath", customIconOffPath)
        put("decimals", decimals); put("displayUnit", displayUnit)
        put("displayScale", displayScale.toDouble()); put("displayOffset", displayOffset.toDouble())
        put("conversionType", conversionType); put("conversionDep", conversionDep)
        put("flipH", flipH); put("flipV", flipV); put("tankCount", tankCount)
        put("thr1", thr1.toDouble()); put("thr2", thr2.toDouble()); put("thr3", thr3.toDouble()); put("thr23", thr23.toDouble())
        put("tripFieldsMask", tripFieldsMask); put("tripConfirmReset", tripConfirmReset)
        put("overlayEnabled", overlayEnabled); put("overlayX", overlayX); put("overlayY", overlayY)
        put("overlayWidthPx", overlayWidthPx); put("overlaySizePx", overlaySizePx); put("overlayAlpha", overlayAlpha)
    }

    companion object {
        fun fromJson(o: JSONObject): GaugeConfig = GaugeConfig(
            id = o.optString("id"), signalId = o.optString("signalId"),
            screenIndex = o.optInt("screenIndex", 0), isWidget = o.optBoolean("isWidget", false),
            xPx = o.optInt("xPx", 100), yPx = o.optInt("yPx", 60), sizePx = o.optInt("sizePx", 340),
            widthFactor = o.optDouble("widthFactor", 1.0).toFloat().let { if (it <= 0f) 1f else it },
            minVal = o.optDouble("minVal", 0.0).toFloat(), maxVal = o.optDouble("maxVal", 100.0).toFloat(),
            alarmMin = if (o.has("alarmMin")) o.optDouble("alarmMin", Double.NaN).toFloat() else Float.NaN,
            alarmMax = if (o.has("alarmMax")) o.optDouble("alarmMax", Double.NaN).toFloat() else Float.NaN,
            graphAutoScale = o.optBoolean("graphAutoScale", true), showGraph = o.optBoolean("showGraph", true),
            accentColor = o.optInt("accentColor", 0xFF7CFF00.toInt()),
            secondaryColor = o.optInt("secondaryColor", 0xFFE53935.toInt()),
            title = o.optString("title"), unit = o.optString("unit"),
            gaugeType = o.optString("gaugeType", "numeric"), signalId2 = o.optString("signalId2", ""),
            lampIcon = o.optString("lampIcon", ""), lampOnValue = o.optDouble("lampOnValue", 1.0).toFloat(),
            hideLabel = o.optBoolean("hideLabel", false),
            transparentBg = o.optBoolean("transparentBg", false),
            coolantHotThr = o.optDouble("coolantHotThr", 98.0).toFloat(),
            coolantColdThr = o.optDouble("coolantColdThr", 55.0).toFloat(),
            clusterLampsRaw = o.optString("clusterLampsRaw", "low_fuel,coolant_temp,tts.seatbelt,tts.park_brake,tts.brake_fault,tts.general_warning"),
            clusterIntervalSec = o.optDouble("clusterIntervalSec", 2.0).toFloat(),

            inclineWindowM = o.optDouble("inclineWindowM", 30.0).toFloat(),
            inclineAlarmDeg = o.optDouble("inclineAlarmDeg", 6.0).toFloat(),
            inclineCircleColor = o.optInt("inclineCircleColor", 0xFFB0BEC5.toInt()),
            inclineTruckColor = o.optInt("inclineTruckColor", 0xFF111111.toInt()),
            inclineHorizonColor = o.optInt("inclineHorizonColor", 0xFFFFFFFF.toInt()),
            inclineTextColor = o.optInt("inclineTextColor", 0xFFFFFFFF.toInt()),
            inclineAlarmColor = o.optInt("inclineAlarmColor", 0xFFFF2A2A.toInt()),

            accFuelCorr = o.optDouble("accFuelCorr", 1.0).toFloat(),
            accDistCorr = o.optDouble("accDistCorr", 1.0).toFloat(),
            accBaseL100 = o.optDouble("accBaseL100", 25.0).toFloat(),
            accSurchargeL100 = o.optDouble("accSurchargeL100", 1.0).toFloat(),
            accTonCoeff = o.optDouble("accTonCoeff", 1.3).toFloat(),
            accWinterCoeff = o.optDouble("accWinterCoeff", 0.05).toFloat(),
            accWinterCountryEnabled = o.optBoolean("accWinterCountryEnabled", true),
            accWinterRange = o.optString("accWinterRange", "01.11-31.03"),
            accHeaterEnabled = o.optBoolean("accHeaterEnabled", true),
            accHeaterLPerNight = o.optDouble("accHeaterLPerNight", 2.4).toFloat(),
            accHeaterRange = o.optString("accHeaterRange", "15.10-15.04"),

            customIconOnPath = o.optString("customIconOnPath", ""), customIconOffPath = o.optString("customIconOffPath", ""),
            decimals = o.optInt("decimals", 1), displayUnit = o.optString("displayUnit", ""),
            displayScale = o.optDouble("displayScale", 1.0).toFloat(), displayOffset = o.optDouble("displayOffset", 0.0).toFloat(),
	    conversionType = o.optString("conversionType", "NONE"), conversionDep = o.optString("conversionDep", ""),
	    flipH = o.optBoolean("flipH", false), flipV = o.optBoolean("flipV", false),
	    tankCount = o.optInt("tankCount", 2), thr1 = o.optDouble("thr1", 8800.0).toFloat(),
	    thr2 = o.optDouble("thr2", 10000.0).toFloat(), thr3 = o.optDouble("thr3", 9000.0).toFloat(),
  	    thr23 = o.optDouble("thr23", 15000.0).toFloat(),
	    tripFieldsMask = o.optInt("tripFieldsMask", 0xFF), tripConfirmReset = o.optBoolean("tripConfirmReset", true),
	    overlayEnabled = o.optBoolean("overlayEnabled", false), overlayX = o.optInt("overlayX", 40),
	    overlayY = o.optInt("overlayY", 40), overlayWidthPx = o.optInt("overlayWidthPx", 0),
	    overlaySizePx = o.optInt("overlaySizePx", 220), overlayAlpha = o.optInt("overlayAlpha", 210)
	    )
	}
}