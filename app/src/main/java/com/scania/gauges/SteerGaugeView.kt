package com.scania.gauges

import android.content.Context
import android.graphics.*
import android.util.AttributeSet
import android.view.View
import kotlin.math.cos
import kotlin.math.min
import kotlin.math.sin

class SteerGaugeView @JvmOverloads constructor(
    context: Context, attrs: AttributeSet? = null
) : View(context, attrs) {

    var steerAngleDeg: Float? = null   // + = влево
    var yawRate: Float? = null         // в °/с (уже сконвертировано через display)
    var yawUnit: String = "°/с"
    var decimals: Int = 2

    private val paint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val textPaint = Paint(Paint.ANTI_ALIAS_FLAG)

    override fun onDraw(canvas: Canvas) {
        val w = width.toFloat(); val h = height.toFloat()
        val cx = w / 2f

        drawPanel(canvas, w, h)

        val bottomH = h * 0.30f
        val wheelAreaH = h - bottomH
        val wcy = wheelAreaH / 2f
        val r = min(w, wheelAreaH) * 0.34f

        // Фиксированный маркер на 12 часов
        paint.style = Paint.Style.STROKE
        paint.color = 0xFF00E676.toInt()
        paint.strokeWidth = 5f
        paint.strokeCap = Paint.Cap.ROUND
        canvas.drawLine(cx, wcy - r - 8f, cx, wcy - r + r * 0.16f, paint)

        // Руль: положительный угол = влево = против часовой.
        // canvas.rotate(+) вращает по часовой, поэтому используем -angle.
        val angle = steerAngleDeg ?: 0f
        val save = canvas.save()
        canvas.rotate(-angle, cx, wcy)
        drawWheel(canvas, cx, wcy, r)
        canvas.restoreToCount(save)

        // Численное значение угла под рулём
        textPaint.textAlign = Paint.Align.CENTER
        textPaint.color = Ui.GREEN
        textPaint.textSize = wheelAreaH * 0.10f
        textPaint.isFakeBoldText = true
        val angStr = steerAngleDeg?.let { String.format("%.0f°", it) } ?: "—"
        canvas.drawText(angStr, cx, wcy + r + wheelAreaH * 0.10f, textPaint)

        // Полоса yaw rate внизу
        val barTop = wheelAreaH + bottomH * 0.14f
        val barH = bottomH * 0.16f
        val barLeft = cx - r * 1.2f
        val barRight = cx + r * 1.2f

        paint.style = Paint.Style.FILL
        paint.color = 0xFF1A1A1A.toInt()
        canvas.drawRoundRect(RectF(barLeft, barTop, barRight, barTop + barH), 6f, 6f, paint)

        paint.color = 0xFF9E9E9E.toInt()
        paint.strokeWidth = 2f
        canvas.drawLine(cx, barTop - 4f, cx, barTop + barH + 4f, paint)

        val yaw = yawRate ?: 0f
        val maxYaw = 28.65f  // °/с (= 0.5 рад/с)
        val frac = (yaw / maxYaw).coerceIn(-1f, 1f)
        val barW = (barRight - barLeft) / 2f
        if (frac > 0f) {
            paint.color = 0xFFE53935.toInt()
            canvas.drawRoundRect(RectF(cx, barTop, cx + barW * frac, barTop + barH), 6f, 6f, paint)
        } else if (frac < 0f) {
            paint.color = 0xFFE53935.toInt()
            canvas.drawRoundRect(RectF(cx + barW * frac, barTop, cx, barTop + barH), 6f, 6f, paint)
        }

        textPaint.textSize = bottomH * 0.18f
        textPaint.color = Ui.GREEN
        textPaint.isFakeBoldText = true
        val yawStr = if (yawRate == null) "—"
                     else String.format("%.${decimals}f %s", yaw, yawUnit)
        canvas.drawText(yawStr, cx, barTop + barH + bottomH * 0.28f, textPaint)
        textPaint.textSize = bottomH * 0.13f
        textPaint.color = Ui.TEXT_DIM
        textPaint.isFakeBoldText = false
        canvas.drawText("Рыскание", cx, barTop + barH + bottomH * 0.48f, textPaint)
    }

    private fun drawWheel(canvas: Canvas, cx: Float, cy: Float, r: Float) {
        paint.style = Paint.Style.STROKE
        paint.color = 0xFFE0E0E0.toInt()
        paint.strokeWidth = r * 0.14f
        canvas.drawCircle(cx, cy, r, paint)

        paint.style = Paint.Style.FILL
        paint.color = 0xFF333333.toInt()
        canvas.drawCircle(cx, cy, r * 0.22f, paint)

        // Спицы под 120°: 12, 4, 8 часов (в экранных координатах -90°, 30°, 150°)
        paint.style = Paint.Style.STROKE
        paint.color = 0xFFE0E0E0.toInt()
        paint.strokeWidth = r * 0.10f
        val spokeInner = r * 0.22f
        val spokeOuter = r * 0.92f
        for (i in 0..2) {
            val angleDeg = -90.0 + i * 120.0
            val rad = Math.toRadians(angleDeg)
            val c = cos(rad).toFloat()
            val s = sin(rad).toFloat()
            canvas.drawLine(cx + spokeInner * c, cy + spokeInner * s,
                            cx + spokeOuter * c, cy + spokeOuter * s, paint)
        }

        paint.style = Paint.Style.FILL
        paint.color = 0xFFE53935.toInt()
        canvas.drawCircle(cx, cy, r * 0.07f, paint)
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