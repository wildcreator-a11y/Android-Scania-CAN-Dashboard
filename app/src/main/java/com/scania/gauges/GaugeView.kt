package com.scania.gauges

import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.RectF
import android.util.AttributeSet
import android.view.View
import kotlin.math.cos
import kotlin.math.min
import kotlin.math.sin

class GaugeView @JvmOverloads constructor(
    context: Context, attrs: AttributeSet? = null
) : View(context, attrs) {

    var config: GaugeConfig? = null
    var value: Float? = null

    private val paint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val textPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val arcRect = RectF()
    private val startAngle = 135f
    private val sweepAngle = 270f

    override fun onDraw(canvas: Canvas) {
    val cfg = config ?: return
    val w = width.toFloat(); val h = height.toFloat()
    val cx = w / 2f; val cy = h / 2f

    // Плитка (рамка)
    paint.style = Paint.Style.FILL
    paint.color = 0xFF141414.toInt()
    canvas.drawRoundRect(0f, 0f, w, h, 16f, 16f, paint)
    paint.style = Paint.Style.STROKE
    paint.color = 0xFF2A2A2A.toInt()
    paint.strokeWidth = 2f
    canvas.drawRoundRect(0f, 0f, w, h, 16f, 16f, paint)

    val pad = w * 0.08f
    val r = min(cx, cy) - pad
    arcRect.set(cx - r, cy - r, cx + r, cy + r)

    paint.style = Paint.Style.STROKE
    paint.strokeWidth = r * 0.06f
    paint.strokeCap = Paint.Cap.ROUND
    paint.color = 0xFF2A2A2A.toInt()
    canvas.drawArc(arcRect, startAngle, sweepAngle, false, paint)

    val tickCount = 10
    val range = cfg.maxVal - cfg.minVal
    for (i in 0..tickCount) {
        val frac = i.toFloat() / tickCount
        val angleRad = Math.toRadians((startAngle + sweepAngle * frac).toDouble())
        val innerR = r - r * 0.16f
        val outerR = r - r * 0.06f
        val x1 = cx + (cos(angleRad) * innerR).toFloat()
        val y1 = cy + (sin(angleRad) * innerR).toFloat()
        val x2 = cx + (cos(angleRad) * outerR).toFloat()
        val y2 = cy + (sin(angleRad) * outerR).toFloat()
        paint.color = 0xFFFFFFFF.toInt()
        paint.strokeWidth = if (i % 2 == 0) r * 0.03f else r * 0.015f
        canvas.drawLine(x1, y1, x2, y2, paint)

        if (i % 2 == 0) {
            val labelR = r - r * 0.24f
            val lx = cx + (cos(angleRad) * labelR).toFloat()
            val ly = cy + (sin(angleRad) * labelR).toFloat()
            val labelVal = cfg.minVal + range * frac
            textPaint.color = 0xFFFFFFFF.toInt()
            textPaint.textSize = r * 0.10f
            textPaint.textAlign = Paint.Align.CENTER
            textPaint.isFakeBoldText = false
            canvas.drawText(formatTick(labelVal), lx, ly + r * 0.04f, textPaint)
        }
    }

    val v = value
    val frac: Float = if (v == null || range <= 0f) 0f
        else ((v - cfg.minVal) / range).coerceIn(0f, 1f)
    if (frac > 0f) {
        paint.strokeWidth = r * 0.06f
        paint.color = 0xFF00E676.toInt()
        paint.strokeCap = Paint.Cap.ROUND
        canvas.drawArc(arcRect, startAngle, sweepAngle * frac, false, paint)
    }

    val needleRad = Math.toRadians((startAngle + sweepAngle * frac).toDouble())
    val needleLen = r * 0.72f
    val nx = cx + (cos(needleRad) * needleLen).toFloat()
    val ny = cy + (sin(needleRad) * needleLen).toFloat()
    paint.strokeWidth = r * 0.055f
    paint.color = 0xFFE53935.toInt()
    paint.strokeCap = Paint.Cap.ROUND
    canvas.drawLine(cx, cy, nx, ny, paint)

    paint.style = Paint.Style.FILL
    paint.color = 0xFF1C1C1C.toInt()
    canvas.drawCircle(cx, cy, r * 0.10f, paint)
    paint.color = 0xFFE53935.toInt()
    canvas.drawCircle(cx, cy, r * 0.06f, paint)

    textPaint.textAlign = Paint.Align.CENTER
    textPaint.color = 0xFF00E676.toInt()
    textPaint.textSize = r * 0.30f
    textPaint.isFakeBoldText = true
    val dec = if (r < 120f) 0 else 1
    val valStr = if (v == null) "—" else String.format("%.${dec}f", v)
    canvas.drawText(valStr, cx, cy + r * 0.62f, textPaint)

    textPaint.textSize = r * 0.12f
    textPaint.color = 0xFF9E9E9E.toInt()
    textPaint.isFakeBoldText = false
    canvas.drawText(cfg.unit, cx, cy + r * 0.78f, textPaint)

    textPaint.textSize = r * 0.15f
    textPaint.color = 0xFFFFFFFF.toInt()
    canvas.drawText(cfg.title, cx, h - pad, textPaint)
}

    private fun formatTick(v: Float): String {
        return if (kotlin.math.abs(v) >= 100f) String.format("%.0f", v)
        else if (kotlin.math.abs(v) >= 10f) String.format("%.0f", v)
        else String.format("%.1f", v)
    }
}