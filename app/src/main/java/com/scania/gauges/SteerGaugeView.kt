package com.scania.gauges

import android.content.Context
import android.graphics.*
import android.util.AttributeSet
import android.view.View
import kotlin.math.min

class SteerGaugeView @JvmOverloads constructor(
    context: Context, attrs: AttributeSet? = null
) : View(context, attrs) {

    var config: GaugeConfig? = null
    var steerAngleDeg: Float? = null
    var yawRate: Float? = null  // рад/с (как в CAN)
    var yawUnit: String = "°/с"
    var yawScale: Float = 57.29578f
    var decimals: Int = 2

    private val paint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val textPaint = Paint(Paint.ANTI_ALIAS_FLAG)

    override fun onDraw(canvas: Canvas) {
        val cfg = config ?: return
        val w = width.toFloat(); val h = height.toFloat()
        val cx = w / 2f
        val bottomH = h * 0.28f
        val wheelAreaH = h - bottomH
        val wcy = wheelAreaH / 2f
        val r = min(w, wheelAreaH) * 0.38f

        // Маркер на 12 часов (фиксированный, вне вращения)
        paint.style = Paint.Style.STROKE
        paint.color = 0xFF00E676.toInt()
        paint.strokeWidth = 4f
        paint.strokeCap = Paint.Cap.ROUND
        canvas.drawLine(cx, wcy - r - 6f, cx, wcy - r + r * 0.16f, paint)

        // Руль (вращается)
        val angle = steerAngleDeg ?: 0f
        val save = canvas.save()
        canvas.rotate(angle, cx, wcy)
        drawWheel(canvas, cx, wcy, r)
        canvas.restoreToCount(save)

        // Численное значение угла
        textPaint.textAlign = Paint.Align.CENTER
        textPaint.color = Ui.GREEN
        textPaint.textSize = wheelAreaH * 0.12f
        textPaint.isFakeBoldText = true
        val angStr = steerAngleDeg?.let { String.format("%.0f°", it) } ?: "—"
        canvas.drawText(angStr, cx, wcy + r + wheelAreaH * 0.05f, textPaint)

        // Полоса yaw rate внизу
        val barTop = wheelAreaH + bottomH * 0.12f
        val barH = bottomH * 0.16f
        val barLeft = cx - r * 1.1f
        val barRight = cx + r * 1.1f
        val barY = barTop + barH / 2f

        // Фон полосы
        paint.style = Paint.Style.FILL
        paint.color = 0xFF1A1A1A.toInt()
        canvas.drawRoundRect(RectF(barLeft, barTop, barRight, barTop + barH), 6f, 6f, paint)

        // Центральная риска
        paint.color = 0xFF9E9E9E.toInt()
        paint.strokeWidth = 2f
        canvas.drawLine(cx, barTop - 4f, cx, barTop + barH + 4f, paint)

        // Заполнение
        val yaw = yawRate ?: 0f
        val maxYaw = 0.5f  // 0.5 рад/с ≈ 29°/с
        val frac = (yaw / maxYaw).coerceIn(-1f, 1f)
        val barW = (barRight - barLeft) / 2f
        if (frac > 0f) {
            paint.color = 0xFFE53935.toInt()
            canvas.drawRoundRect(RectF(cx, barTop, cx + barW * frac, barTop + barH), 6f, 6f, paint)
        } else if (frac < 0f) {
            paint.color = 0xFFE53935.toInt()
            canvas.drawRoundRect(RectF(cx + barW * frac, barTop, cx, barTop + barH), 6f, 6f, paint)
        }

        // Подписи yaw
        textPaint.textSize = bottomH * 0.20f
        textPaint.color = Ui.GREEN
        textPaint.isFakeBoldText = true
        val yawDisp = yaw * yawScale
        val yawStr = if (yawRate == null) "—"
                     else String.format("%.${decimals}f %s", yawDisp, yawUnit)
        canvas.drawText(yawStr, cx, barTop + barH + bottomH * 0.28f, textPaint)
        textPaint.textSize = bottomH * 0.14f
        textPaint.color = Ui.TEXT_DIM
        textPaint.isFakeBoldText = false
        canvas.drawText("Рыскание", cx, barTop + barH + bottomH * 0.48f, textPaint)
    }

    private fun drawWheel(canvas: Canvas, cx: Float, cy: Float, r: Float) {
        // Внешний обод
        paint.style = Paint.Style.STROKE
        paint.color = 0xFFE0E0E0.toInt()
        paint.strokeWidth = r * 0.14f
        canvas.drawCircle(cx, cy, r, paint)

        // Ступица
        paint.style = Paint.Style.FILL
        paint.color = 0xFF333333.toInt()
        canvas.drawCircle(cx, cy, r * 0.22f, paint)

        // 3 спицы (верх, низ-лево, низ-право)
        paint.style = Paint.Style.STROKE
        paint.color = 0xFFE0E0E0.toInt()
        paint.strokeWidth = r * 0.10f
        val spokeInner = r * 0.22f
        val spokeOuter = r * 0.92f
        // 12 часов
        canvas.drawLine(cx, cy - spokeInner, cx, cy - spokeOuter, paint)
        // ~7:30
        val a1 = Math.toRadians(210.0)
        canvas.drawLine(cx + (spokeInner * kotlin.math.cos(a1)).toFloat(),
            cy + (spokeInner * kotlin.math.sin(a1)).toFloat(),
            cx + (spokeOuter * kotlin.math.cos(a1)).toFloat(),
            cy + (spokeOuter * kotlin.math.sin(a1)).toFloat(), paint)
        // ~4:30
        val a2 = Math.toRadians(330.0)
        canvas.drawLine(cx + (spokeInner * kotlin.math.cos(a2)).toFloat(),
            cy + (spokeInner * kotlin.math.sin(a2)).toFloat(),
            cx + (spokeOuter * kotlin.math.cos(a2)).toFloat(),
            cy + (spokeOuter * kotlin.math.sin(a2)).toFloat(), paint)

        // Центральная метка
        paint.style = Paint.Style.FILL
        paint.color = 0xFFE53935.toInt()
        canvas.drawCircle(cx, cy, r * 0.07f, paint)
    }
}