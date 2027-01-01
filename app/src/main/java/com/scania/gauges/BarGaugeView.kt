package com.scania.gauges

import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.RectF
import android.util.AttributeSet
import android.view.View
import java.util.Locale
import kotlin.math.abs

class BarGaugeView @JvmOverloads constructor(
    context: Context, attrs: AttributeSet? = null
) : View(context, attrs) {

    private var config: GaugeConfig? = null
    private var unit: String = ""
    private var decimals: Int = 1
    private var targetValue: Float? = null
    private var smoothedValue: Float? = null

    private val paint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val textPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val segRect = RectF()

    fun update(cfg: GaugeConfig, value: Float?, unit: String, decimals: Int) {
        config = cfg
        this.unit = unit
        this.decimals = decimals.coerceIn(0, 4)
        targetValue = value
        invalidate()
    }

    private fun isAlarm(cfg: GaugeConfig, v: Float?): Boolean {
        if (v == null) return false
        if (!cfg.alarmMin.isNaN() && v < cfg.alarmMin) return true
        if (!cfg.alarmMax.isNaN() && v > cfg.alarmMax) return true
        return false
    }

    override fun onDraw(canvas: Canvas) {
        val cfg = config ?: return
        val w = width.toFloat()
        val h = height.toFloat()

        val t = targetValue
        smoothedValue = when {
            t == null -> null
            smoothedValue == null -> t
            else -> smoothedValue!! + (t - smoothedValue!!) * 0.35f
        }
        val v = smoothedValue
        val accent = if (isAlarm(cfg, v)) cfg.secondaryColor else cfg.accentColor

        paint.style = Paint.Style.FILL
        paint.color = 0xFF141414.toInt()
        canvas.drawRoundRect(0f, 0f, w, h, 14f, 14f, paint)
        paint.style = Paint.Style.STROKE
        paint.color = 0xFF2A2A2A.toInt()
        paint.strokeWidth = 2f
        canvas.drawRoundRect(0f, 0f, w, h, 14f, 14f, paint)

        val pad = w * 0.05f
        val cx = w / 2f

        textPaint.textAlign = Paint.Align.CENTER
        textPaint.color = 0xFFFFFFFF.toInt()
        textPaint.textSize = h * 0.105f
        textPaint.isFakeBoldText = false
        canvas.drawText(cfg.title, cx, h * 0.17f, textPaint)

        val valStr = if (v == null) "—" else String.format(Locale.US, "%.${decimals}f", v)
        val valSize = h * 0.30f
        val unitSize = h * 0.13f
        textPaint.textSize = valSize
        textPaint.isFakeBoldText = true
        val valWidth = textPaint.measureText(valStr)
        textPaint.textSize = unitSize
        textPaint.isFakeBoldText = false
        val unitGap = valSize * 0.12f
        val unitWidth = if (unit.isEmpty()) 0f else textPaint.measureText(unit) + unitGap
        val totalW = valWidth + unitWidth
        val startX = cx - totalW / 2f
        val baseline = h * 0.50f

        textPaint.textAlign = Paint.Align.LEFT
        textPaint.color = accent
        textPaint.textSize = valSize
        textPaint.isFakeBoldText = true
        canvas.drawText(valStr, startX, baseline, textPaint)
        if (unit.isNotEmpty()) {
            textPaint.color = 0xFFFFFFFF.toInt()
            textPaint.textSize = unitSize
            textPaint.isFakeBoldText = false
            canvas.drawText(unit, startX + valWidth + unitGap, baseline, textPaint)
        }

        val barLeft = pad
        val barRight = w - pad
        val barTop = h * 0.63f
        val barH = h * 0.16f
        val segCount = 10
        val gap = (barRight - barLeft) * 0.012f
        val segW = (barRight - barLeft - gap * (segCount - 1)) / segCount
        val range = cfg.maxVal - cfg.minVal
        val frac = if (v == null || range <= 0f) 0f else ((v - cfg.minVal) / range).coerceIn(0f, 1f)
        val filled = (frac * segCount).toInt()
        val partial = frac * segCount - filled

        for (i in 0 until segCount) {
            val x1 = barLeft + i * (segW + gap)
            val x2 = x1 + segW
            segRect.set(x1, barTop, x2, barTop + barH)
            paint.style = Paint.Style.FILL
            paint.color = 0xFF2E2E2E.toInt()
            canvas.drawRoundRect(segRect, 4f, 4f, paint)
            val isFilled = i < filled
            val isPartial = i == filled && partial > 0.05f
            if (isFilled || isPartial) {
                val partW = if (isFilled) segW else segW * partial
                paint.color = accent
                segRect.set(x1, barTop, x1 + partW, barTop + barH)
                canvas.drawRoundRect(segRect, 4f, 4f, paint)
            }
        }

        textPaint.color = 0xFF9E9E9E.toInt()
        textPaint.textSize = h * 0.10f
        textPaint.isFakeBoldText = false
        textPaint.textAlign = Paint.Align.LEFT
        canvas.drawText(formatTick(cfg.minVal), barLeft, barTop + barH + h * 0.11f, textPaint)
        textPaint.textAlign = Paint.Align.RIGHT
        canvas.drawText(formatTick(cfg.maxVal), barRight, barTop + barH + h * 0.11f, textPaint)
    }

    private fun formatTick(v: Float): String {
        val a = abs(v)
        return if (a >= 10f) String.format(Locale.US, "%.0f", v) else String.format(Locale.US, "%.1f", v)
    }
}