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

    var steerAngleDeg: Float? = null
    var yawRate: Float? = null    // рад/с
    var yawUnit: String = "°/с"
    var decimals: Int = 2

    private var smoothedAngle: Float? = null
    private var smoothedYaw: Float? = null

    private val paint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val textPaint = Paint(Paint.ANTI_ALIAS_FLAG)

    override fun onDraw(canvas: Canvas) {
        val w = width.toFloat(); val h = height.toFloat()
        val cx = w / 2f

        drawPanel(canvas, w, h)

        smoothedAngle = smooth(smoothedAngle, steerAngleDeg, 0.5f)
        smoothedYaw = smooth(smoothedYaw, yawRate, 0.5f)

        val bottomH = h * 0.30f
        val wheelAreaH = h - bottomH
        val wcy = wheelAreaH / 2f
        val r = min(w, wheelAreaH) * 0.24f

        // Маркер на 12 часов
        paint.style = Paint.Style.STROKE
        paint.color = 0xFF00E676.toInt()
        paint.strokeWidth = 5f
        paint.strokeCap = Paint.Cap.ROUND
        canvas.drawLine(cx, wcy - r - 6f, cx, wcy - r + r * 0.16f, paint)

        // Руль (вращается против часовой при положительном угле)
        val angle = smoothedAngle ?: 0f
        val save = canvas.save()
        canvas.rotate(-angle, cx, wcy)
        drawWheel(canvas, cx, wcy, r)
        canvas.restoreToCount(save)

        // Крупные цифры угла
        textPaint.textAlign = Paint.Align.CENTER
        textPaint.color = Ui.GREEN
        textPaint.textSize = wheelAreaH * 0.16f
        textPaint.isFakeBoldText = true
        val angStr = smoothedAngle?.let { String.format("%.0f°", it) } ?: "—"
        canvas.drawText(angStr, cx, wcy + r + wheelAreaH * 0.16f, textPaint)

        // Полоса yaw rate
        val barTop = wheelAreaH + bottomH * 0.14f
        val barH = bottomH * 0.16f
        val barLeft = cx - r * 1.5f
        val barRight = cx + r * 1.5f

        paint.style = Paint.Style.FILL
        paint.color = 0xFF1A1A1A.toInt()
        canvas.drawRoundRect(RectF(barLeft, barTop, barRight, barTop + barH), 6f, 6f, paint)

        paint.color = 0xFF9E9E9E.toInt()
        paint.strokeWidth = 2f
        canvas.drawLine(cx, barTop - 4f, cx, barTop + barH + 4f, paint)

        val yaw = smoothedYaw ?: 0f
        val maxYaw = 0.5f
        val frac = (yaw / maxYaw).coerceIn(-1f, 1f)
        val barW = (barRight - barLeft) / 2f
        if (frac > 0f) {
            paint.color = 0xFFE53935.toInt()
            canvas.drawRoundRect(RectF(cx, barTop, cx + barW * frac, barTop + barH), 6f, 6f, paint)
        } else if (frac < 0f) {
            paint.color = 0xFFE53935.toInt()
            canvas.drawRoundRect(RectF(cx + barW * frac, barTop, cx, barTop + barH), 6f, 6f, paint)
        }

        textPaint.textSize = bottomH * 0.20f
        textPaint.color = Ui.GREEN
        textPaint.isFakeBoldText = true
        val yawDisp = yaw * 57.29578f
        val dec = decimals.coerceIn(0, 3)
        val yawStr = if (smoothedYaw == null) "—"
                     else String.format("%.${dec}f %s", yawDisp, yawUnit)
        canvas.drawText(yawStr, cx, barTop + barH + bottomH * 0.30f, textPaint)
        textPaint.textSize = bottomH * 0.13f
        textPaint.color = Ui.TEXT_DIM
        textPaint.isFakeBoldText = false
        canvas.drawText("Рыскание", cx, barTop + barH + bottomH * 0.50f, textPaint)
    }

    private fun smooth(prev: Float?, cur: Float?, alpha: Float): Float? = when {
        cur == null -> null
        prev == null -> cur
        else -> prev + (cur - prev) * alpha
    }

    private fun drawWheel(canvas: Canvas, cx: Float, cy: Float, r: Float) {
        val gray = 0xFF9E9E9E.toInt()
        paint.style = Paint.Style.STROKE
        paint.color = gray
        paint.strokeWidth = r * 0.14f
        canvas.drawCircle(cx, cy, r, paint)

        paint.style = Paint.Style.FILL
        paint.color = 0xFF3A3A3A.toInt()
        canvas.drawCircle(cx, cy, r * 0.22f, paint)

        paint.style = Paint.Style.STROKE
        paint.color = gray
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