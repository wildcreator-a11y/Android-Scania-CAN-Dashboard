package com.scania.gauges

import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.util.AttributeSet
import android.view.View
import kotlin.math.cos
import kotlin.math.min
import kotlin.math.sin

class GaugeView @JvmOverloads constructor(
    context: Context, attrs: AttributeSet? = null
) : View(context, attrs) {

    companion object {
        const val MARKER_WINDOW_MS = 30L * 60L * 1000L
        const val SMOOTH_ALPHA = 0.35f
    }

    var config: GaugeConfig? = null
        set(v) {
            val changedSignal = field?.signalId != v?.signalId || field?.minVal != v?.minVal || field?.maxVal != v?.maxVal
            field = v
            if (changedSignal) {
                effMin = v?.minVal ?: 0f
                effMax = v?.maxVal ?: 100f
                minSeen = Float.POSITIVE_INFINITY
                maxSeen = Float.NEGATIVE_INFINITY
                windowStartMs = System.currentTimeMillis()
                targetValue = null
                smoothedValue = null
            }
            invalidate()
        }

    var unit: String = ""
    var decimals: Int = 1

    private var targetValue: Float? = null
    private var smoothedValue: Float? = null

    private var effMin: Float = 0f
    private var effMax: Float = 100f
    private var minSeen: Float = Float.POSITIVE_INFINITY
    private var maxSeen: Float = Float.NEGATIVE_INFINITY
    private var windowStartMs: Long = System.currentTimeMillis()

    private val paint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val textPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val arcRect = RectF()
    private val triPath = Path()
    private val startAngle = 135f
    private val sweepAngle = 270f

    fun update(raw: Float?, unit: String, decimals: Int) {
        this.unit = unit
        this.decimals = decimals
        targetValue = raw
        if (raw != null) {
            if (raw > effMax) effMax = raw * 1.1f
            if (raw < effMin) effMin = raw * 1.1f
            if (raw < minSeen) minSeen = raw
            if (raw > maxSeen) maxSeen = raw
        }
        val now = System.currentTimeMillis()
        if (now - windowStartMs > MARKER_WINDOW_MS) {
            windowStartMs = now
            minSeen = raw ?: Float.POSITIVE_INFINITY
            maxSeen = raw ?: Float.NEGATIVE_INFINITY
        }
        invalidate()
    }

    override fun onDraw(canvas: Canvas) {
        val cfg = config ?: return
        val accent = cfg.accentColor
        val needleColor = cfg.secondaryColor
        val w = width.toFloat(); val h = height.toFloat()
        val cx = w / 2f; val cy = h / 2f

        paint.style = Paint.Style.FILL
        paint.color = 0xFF141414.toInt()
        canvas.drawRoundRect(0f, 0f, w, h, 16f, 16f, paint)
        paint.style = Paint.Style.STROKE
        paint.color = 0xFF2A2A2A.toInt()
        paint.strokeWidth = 2f
        canvas.drawRoundRect(0f, 0f, w, h, 16f, 16f, paint)

        val t = targetValue
        smoothedValue = when {
            t == null -> null
            smoothedValue == null -> t
            else -> smoothedValue!! + (t - smoothedValue!!) * SMOOTH_ALPHA
        }
        val v = smoothedValue

        val pad = w * 0.08f
        val r = min(cx, cy) - pad
        arcRect.set(cx - r, cy - r, cx + r, cy + r)

        val range = effMax - effMin
        paint.style = Paint.Style.STROKE
        paint.strokeWidth = r * 0.06f
        paint.strokeCap = Paint.Cap.ROUND
        paint.color = 0xFF2A2A2A.toInt()
        canvas.drawArc(arcRect, startAngle, sweepAngle, false, paint)

        val tickCount = 10
        val tickTextSize = r * 0.125f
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
                val labelR = r - r * 0.26f
                val lx = cx + (cos(angleRad) * labelR).toFloat()
                val ly = cy + (sin(angleRad) * labelR).toFloat()
                val labelVal = effMin + range * frac
                textPaint.color = 0xFFFFFFFF.toInt()
                textPaint.textSize = tickTextSize
                textPaint.textAlign = Paint.Align.CENTER
                textPaint.isFakeBoldText = false
                val fm = textPaint.fontMetrics
                val baseline = ly - (fm.ascent + fm.descent) / 2f
                canvas.drawText(formatTick(labelVal), lx, baseline, textPaint)
            }
        }

        val frac: Float = if (v == null || range <= 0f) 0f else ((v - effMin) / range).coerceIn(0f, 1f)
        if (frac > 0f) {
            paint.strokeWidth = r * 0.06f
            paint.color = accent
            paint.strokeCap = Paint.Cap.ROUND
            canvas.drawArc(arcRect, startAngle, sweepAngle * frac, false, paint)
        }

        if (minSeen != Float.POSITIVE_INFINITY) drawTriMarker(canvas, cx, cy, r, minSeen, 0xFFFFD600.toInt())
        if (maxSeen != Float.NEGATIVE_INFINITY) drawTriMarker(canvas, cx, cy, r, maxSeen, needleColor)

        val needleRad = Math.toRadians((startAngle + sweepAngle * frac).toDouble())
        val needleLen = r * 0.72f
        val nx = cx + (cos(needleRad) * needleLen).toFloat()
        val ny = cy + (sin(needleRad) * needleLen).toFloat()
        paint.strokeWidth = r * 0.055f
        paint.color = needleColor
        paint.strokeCap = Paint.Cap.ROUND
        canvas.drawLine(cx, cy, nx, ny, paint)

        paint.style = Paint.Style.FILL
        paint.color = 0xFF1C1C1C.toInt()
        canvas.drawCircle(cx, cy, r * 0.10f, paint)
        paint.color = needleColor
        canvas.drawCircle(cx, cy, r * 0.06f, paint)

        textPaint.textAlign = Paint.Align.CENTER
        textPaint.color = accent
        textPaint.textSize = r * 0.30f
        textPaint.isFakeBoldText = true
        val dec = decimals.coerceIn(0, 3)
        val valStr = if (v == null) "—" else String.format("%.${dec}f", v)
        canvas.drawText(valStr, cx, cy + r * 0.62f, textPaint)

        textPaint.textSize = r * 0.12f
        textPaint.color = 0xFF9E9E9E.toInt()
        textPaint.isFakeBoldText = false
        canvas.drawText(unit, cx, cy + r * 0.78f, textPaint)

        textPaint.textSize = r * 0.15f
        textPaint.color = 0xFFFFFFFF.toInt()
        canvas.drawText(cfg.title, cx, h - pad, textPaint)
    }

    private fun drawTriMarker(canvas: Canvas, cx: Float, cy: Float, r: Float, value: Float, color: Int) {
        val range = effMax - effMin
        if (range <= 0f) return
        val frac = ((value - effMin) / range).coerceIn(0f, 1f)
        val angleRad = Math.toRadians((startAngle + sweepAngle * frac).toDouble())
        val cosA = cos(angleRad).toFloat()
        val sinA = sin(angleRad).toFloat()
        val tipR = r - r * 0.02f
        val baseR = r + r * 0.09f
        val halfW = r * 0.05f
        val tipX = cx + cosA * tipR; val tipY = cy + sinA * tipR
        val baseCx = cx + cosA * baseR; val baseCy = cy + sinA * baseR
        val perpX = -sinA; val perpY = cosA
        paint.style = Paint.Style.FILL
        paint.color = color
        triPath.reset()
        triPath.moveTo(tipX, tipY)
        triPath.lineTo(baseCx + perpX * halfW, baseCy + perpY * halfW)
        triPath.lineTo(baseCx - perpX * halfW, baseCy - perpY * halfW)
        triPath.close()
        canvas.drawPath(triPath, paint)
    }

    private fun formatTick(v: Float): String {
        val a = kotlin.math.abs(v)
        return if (a >= 10f) String.format("%.0f", v) else String.format("%.1f", v)
    }
}

