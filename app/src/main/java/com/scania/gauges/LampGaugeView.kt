package com.scania.gauges

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.RectF
import android.util.AttributeSet
import android.view.View
import kotlin.math.abs
import kotlin.math.min

class LampGaugeView @JvmOverloads constructor(
    context: Context, attrs: AttributeSet? = null
) : View(context, attrs) {

    var config: GaugeConfig? = null
    var value: Float? = null
    var coolantTempC: Float? = null
    var coolantTtsState: Float? = null

    private val paint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
    private val textPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val bmpRect = RectF()

    private var cachedOnPath: String = ""
    private var cachedOnBmp: Bitmap? = null
    private var cachedOffPath: String = ""
    private var cachedOffBmp: Bitmap? = null

    private val offColor = 0xFF4A4A4A.toInt()
    private val COL_RED = 0xFFFF2A2A.toInt()
    private val COL_AMBER = 0xFFFFA000.toInt()
    private val COL_GREEN = 0xFF7CFF00.toInt()
    private val COL_BLUE = 0xFF2979FF.toInt()

    override fun onDraw(canvas: Canvas) {
        val cfg = config ?: return
        val w = width.toFloat()
        val h = height.toFloat()
        val cx = w / 2f

        if (!cfg.transparentBg) {
            drawPanel(canvas, w, h)
        }

        val iconName = resolveIcon(cfg)
        val state = evaluateLampState(cfg, iconName)

        val customPath = if (state.isOn) cfg.customIconOnPath else cfg.customIconOffPath
        val bmp = loadBitmap(customPath, state.isOn)

        val showLabel = !cfg.hideLabel && cfg.title.isNotEmpty()
        val iconSize = if (showLabel) min(w, h) * 0.58f else min(w, h) * 0.78f
        val iconCy = if (showLabel) h * 0.43f else h * 0.50f

        if (bmp != null) {
            val half = iconSize / 2f
            bmpRect.set(cx - half, iconCy - half, cx + half, iconCy + half)
            paint.alpha = if (!state.isOn && cfg.customIconOffPath.isEmpty()) 90 else 255
            canvas.drawBitmap(bmp, null, bmpRect, paint)
            paint.alpha = 255
        } else {
            LampIcons.draw(canvas, cx, iconCy, iconSize, iconName, state.color, paint, textPaint)
        }

        if (showLabel) {
            textPaint.textAlign = Paint.Align.CENTER
            textPaint.color = if (state.isOn) state.labelColor else Ui.TEXT_DIM
            textPaint.textSize = h * 0.115f
            textPaint.isFakeBoldText = state.isOn
            canvas.drawText(cfg.title, cx, h - h * 0.06f, textPaint)
        }
    }

    private data class LampVisualState(val isOn: Boolean, val color: Int, val labelColor: Int)

    private fun evaluateLampState(cfg: GaugeConfig, iconName: String): LampVisualState {
        val blinkPhaseOn = ((System.currentTimeMillis() / 350L) % 2L) == 0L

        // 1. Особая логика для низкого уровня топлива (0..3% красная мигающая, 3..6% красная, 6..9% оранжевая)
        if (iconName == "low_fuel" || cfg.signalId == "can.fuel_level") {
            val lvl = value ?: return LampVisualState(false, offColor, offColor)
            return when {
                lvl in 0.0f..3.0f -> LampVisualState(
                    isOn = true,
                    color = if (blinkPhaseOn) COL_RED else offColor,
                    labelColor = COL_RED
                )
                lvl > 3.0f && lvl <= 6.0f -> LampVisualState(true, COL_RED, COL_RED)
                lvl > 6.0f && lvl <= 9.0f -> LampVisualState(true, COL_AMBER, COL_AMBER)
                else -> LampVisualState(false, offColor, offColor)
            }
        }

        // 2. Комбинированный индикатор температуры ОЖ (учитывает и TTS 0x80 B5, и пороги can.coolant)
        if (iconName == "coolant_temp" || iconName == "coolant_hot" || iconName == "coolant_cold" ||
            cfg.signalId == "tts.coolant_state" || cfg.signalId == "can.coolant") {
            val ttsVal = (if (cfg.signalId == "tts.coolant_state") value else coolantTtsState)?.toInt() ?: 0
            val tempVal = if (cfg.signalId == "can.coolant") value else coolantTempC

            val isHot = (ttsVal == 1) || (tempVal != null && cfg.coolantHotThr > 0f && tempVal >= cfg.coolantHotThr)
            val isCold = (ttsVal == 3) || (tempVal != null && cfg.coolantColdThr > -30f && tempVal <= cfg.coolantColdThr)

            return when {
                isHot -> LampVisualState(true, COL_RED, COL_RED)
                isCold -> LampVisualState(true, COL_BLUE, COL_BLUE)
                else -> LampVisualState(false, offColor, offColor)
            }
        }

        // 3. Обычная дискретная лампа
        val isOn = value?.let { abs(it - cfg.lampOnValue) < 0.01f } ?: false
        val onCol = colorFor(iconName)
        return LampVisualState(isOn, if (isOn) onCol else offColor, if (isOn) onCol else offColor)
    }

    private fun loadBitmap(path: String, isOn: Boolean): Bitmap? {
        if (path.isEmpty()) return null
        if (isOn) {
            if (path != cachedOnPath) {
                cachedOnPath = path
                cachedOnBmp = try { BitmapFactory.decodeFile(path) } catch (_: Exception) { null }
            }
            return cachedOnBmp
        } else {
            if (path != cachedOffPath) {
                cachedOffPath = path
                cachedOffBmp = try { BitmapFactory.decodeFile(path) } catch (_: Exception) { null }
            }
            return cachedOffBmp
        }
    }

    private fun resolveIcon(cfg: GaugeConfig): String {
        if (cfg.lampIcon.isNotEmpty()) return cfg.lampIcon
        if (cfg.signalId == "virt.retarder_on") return "retarder_brake"
        if (cfg.signalId == "virt.steer_straight") return "steer_straight"
        if (cfg.signalId == "can.fuel_level") return "low_fuel"
        if (cfg.signalId == "tts.coolant_state" || cfg.signalId == "can.coolant") return "coolant_temp"
        if (cfg.signalId.startsWith("tts.")) return cfg.signalId.substringAfter("tts.")
        return when {
            cfg.signalId.contains("ped_b") || cfg.signalId.contains("brake_pedal") -> "brake_pedal"
            cfg.signalId.contains("brk") -> "park_brake"
            cfg.signalId.contains("pos") -> "position_lights"
            cfg.signalId.contains("drl") -> "drl"
            cfg.signalId.contains("dipped") -> "headlights"
            cfg.signalId.contains("main") -> "high_beam"
            cfg.signalId.contains("reverse") -> "reverse"
            else -> "generic"
        }
    }

    private fun colorFor(icon: String): Int = when (icon) {
        "cab_tilt", "brake_fault", "brake_fluid_plain", "brake_pedal", "stop_warning",
        "park_brake", "parking_brake", "seatbelt",
        "coolant_hot", "coolant_temp", "oil_pressure" -> COL_RED
        "high_beam", "main_beam", "coolant_cold" -> COL_BLUE
        "turn_left_truck", "turn_right_truck", "turn_left_trailer", "turn_right_trailer",
        "eco_roll_auto", "turn_left", "turn_right", "drl", "retarder", "retarder_brake",
        "steer_straight", "position_lights", "headlights" -> COL_GREEN
        else -> COL_AMBER
    }

    private fun drawPanel(canvas: Canvas, w: Float, h: Float) {
        paint.style = Paint.Style.FILL
        paint.color = 0xFF141414.toInt()
        canvas.drawRoundRect(0f, 0f, w, h, 16f, 16f, paint)
        paint.style = Paint.Style.STROKE
        paint.color = 0xFF2A2A2A.toInt()
        paint.strokeWidth = 2f
        canvas.drawRoundRect(0f, 0f, w, h, 16f, 16f, paint)
    }
}

