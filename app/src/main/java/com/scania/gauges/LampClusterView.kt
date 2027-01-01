package com.scania.gauges

import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.util.AttributeSet
import android.view.View
import kotlin.math.abs
import kotlin.math.min

class LampClusterView @JvmOverloads constructor(
    context: Context, attrs: AttributeSet? = null
) : View(context, attrs) {

    data class ItemState(val iconName: String, val color: Int, val blink: Boolean = false)

    var config: GaugeConfig? = null
    var activeItems: List<ItemState> = emptyList()

    private val paint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val textPaint = Paint(Paint.ANTI_ALIAS_FLAG)

    override fun onDraw(canvas: Canvas) {
        val cfg = config ?: return
        val w = width.toFloat()
        val h = height.toFloat()
        val cx = w / 2f
        val cy = h / 2f

        if (!cfg.transparentBg) {
            paint.style = Paint.Style.FILL
            paint.color = 0xFF141414.toInt()
            canvas.drawRoundRect(0f, 0f, w, h, 16f, 16f, paint)
            paint.style = Paint.Style.STROKE
            paint.color = 0xFF2A2A2A.toInt()
            paint.strokeWidth = 2f
            canvas.drawRoundRect(0f, 0f, w, h, 16f, 16f, paint)
        }

        val iconSize = min(w, h) * 0.78f
        val list = activeItems

        if (list.isEmpty()) {
            LampIcons.draw(canvas, cx, cy, iconSize, "ok_badge", 0xFF7CFF00.toInt(), paint, textPaint)
            return
        }

        val periodMs = (cfg.clusterIntervalSec.coerceIn(0.5f, 30f) * 1000f).toLong()
        val idx = ((System.currentTimeMillis() / periodMs) % list.size.toLong()).toInt()
        val item = list[idx]

        val blinkPhaseOn = ((System.currentTimeMillis() / 350L) % 2L) == 0L
        val drawColor = if (item.blink && !blinkPhaseOn) 0xFF4A4A4A.toInt() else item.color

        LampIcons.draw(canvas, cx, cy, iconSize, item.iconName, drawColor, paint, textPaint)
    }

    companion object {
        private val COL_RED = 0xFFFF2A2A.toInt()
        private val COL_AMBER = 0xFFFFA000.toInt()
        private val COL_GREEN = 0xFF7CFF00.toInt()
        private val COL_BLUE = 0xFF2979FF.toInt()

        val AVAILABLE_LAMPS = listOf(
            "low_fuel" to "Низкий уровень топлива (< 9%)",
            "coolant_temp" to "Температура ОЖ (перегрев / холодный)",
            "tts.seatbelt" to "Ремень безопасности не пристегнут",
            "tts.park_brake" to "Ручник установлен (TTS)",
            "esp.brk" to "Стояночный тормоз (ESP)",
            "tts.brake_fault" to "Малое давление воздуха",
            "tts.general_warning" to "Общее предупреждение",
            "tts.air_suspension" to "Подвеска вне транс. положения",
            "tts.lift_axle_truck" to "Перенос нагрузки на ось",
            "virt.retarder_on" to "Ретардер активен",
            "virt.steer_straight" to "Руль прямо (-3°..+3°)",
            "esp.ped_b" to "Педаль тормоза",
            "esp.light_main" to "Дальний свет"
        )

        fun collectActive(cfg: GaugeConfig, repo: TelemetryRepository): List<ItemState> {
            val selected = cfg.clusterLampsRaw.split(',').map { it.trim() }.filter { it.isNotEmpty() }
            if (selected.isEmpty()) return emptyList()
            val out = ArrayList<ItemState>(selected.size)

            for (key in selected) {
                when (key) {
                    "low_fuel" -> {
                        val lvl = repo.get("can.fuel_level")
                        if (lvl != null && lvl <= 9.0f) {
                            when {
                                lvl <= 3.0f -> out.add(ItemState("low_fuel", COL_RED, blink = true))
                                lvl <= 6.0f -> out.add(ItemState("low_fuel", COL_RED))
                                else -> out.add(ItemState("low_fuel", COL_AMBER))
                            }
                        }
                    }
                    "coolant_temp" -> {
                        val ttsVal = repo.get("tts.coolant_state")?.toInt() ?: 0
                        val tempVal = repo.get("can.coolant")
                        val isHot = (ttsVal == 1) || (tempVal != null && cfg.coolantHotThr > 0f && tempVal >= cfg.coolantHotThr)
                        val isCold = (ttsVal == 3) || (tempVal != null && cfg.coolantColdThr > -30f && tempVal <= cfg.coolantColdThr)
                        if (isHot) out.add(ItemState("coolant_temp", COL_RED))
                        else if (isCold) out.add(ItemState("coolant_temp", COL_BLUE))
                    }
                    "tts.seatbelt" -> if ((repo.get("tts.seatbelt") ?: 0f).toInt() == 1) out.add(ItemState("seatbelt", COL_RED))
                    "tts.park_brake" -> if ((repo.get("tts.park_brake") ?: 0f).toInt() == 1) out.add(ItemState("park_brake", COL_RED))
                    "esp.brk" -> if (abs((repo.get("esp.brk") ?: 0f) - 1f) < 0.01f) out.add(ItemState("park_brake", COL_RED))
                    "tts.brake_fault" -> if ((repo.get("tts.brake_fault") ?: 0f).toInt() == 1) out.add(ItemState("brake_fault", COL_RED))
                    "tts.general_warning" -> if ((repo.get("tts.general_warning") ?: 0f).toInt() == 1) out.add(ItemState("general_warning", COL_AMBER))
                    "tts.air_suspension" -> if ((repo.get("tts.air_suspension") ?: 0f).toInt() == 1) out.add(ItemState("lift_axle_truck", COL_AMBER))
                    "tts.lift_axle_truck" -> if ((repo.get("tts.lift_axle_truck") ?: 0f).toInt() == 1) out.add(ItemState("lift_axle_truck", COL_AMBER))
                    "virt.retarder_on" -> if ((repo.get("virt.retarder_on") ?: 0f) > 0.5f) out.add(ItemState("retarder_brake", COL_GREEN))
                    "virt.steer_straight" -> if ((repo.get("virt.steer_straight") ?: 0f) > 0.5f) out.add(ItemState("steer_straight", COL_GREEN))
                    "esp.ped_b" -> if ((repo.get("esp.ped_b") ?: 0f) > 0.5f) out.add(ItemState("brake_pedal", COL_RED))
                    "esp.light_main" -> if ((repo.get("esp.light_main") ?: 0f) > 0.5f) out.add(ItemState("high_beam", COL_BLUE))
                }
            }
            return out
        }
    }
}

