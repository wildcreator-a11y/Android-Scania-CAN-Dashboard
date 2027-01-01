package com.scania.gauges

import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.util.AttributeSet
import android.view.View
import java.util.Locale
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin

class ArcGraphGaugeView @JvmOverloads constructor(
    context: Context, attrs: AttributeSet? = null
) : View(context, attrs) {

    companion object {
        const val MARKER_WINDOW_MS = 30L * 60L * 1000L
    }

    var gaugeId: String = ""
    private var config: GaugeConfig? = null
        set(v) {
            val changed = field?.signalId != v?.signalId || field?.minVal != v?.minVal || field?.maxVal != v?.maxVal
            field = v
            if (changed) {
                minSeen = Float.POSITIVE_INFINITY
                maxSeen = Float.NEGATIVE_INFINITY
                windowStartMs = System.currentTimeMillis()
                targetValue = null
                smoothedValue = null
            }
        }
    private var unit: String = ""
    private var decimals: Int = 1
    private var targetValue: Float? = null
    private var smoothedValue: Float? = null

    private var minSeen: Float = Float.POSITIVE_INFINITY
    private var maxSeen: Float = Float.NEGATIVE_INFINITY
    private var windowStartMs: Long = System.currentTimeMillis()

    private val paint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val textPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val arcRect = RectF()
    private val triPath = Path()
    private val graphPath = Path()
    private val fillPath = Path()

    fun update(cfg: GaugeConfig, value: Float?, unit: String, decimals: Int) {
        config = cfg
        this.unit = unit
        this.decimals = decimals.coerceIn(0, 4)
        targetValue = value
        if (value != null) {
            if (value < minSeen) minSeen = value
            if (value > maxSeen) maxSeen = value
            if (gaugeId.isNotEmpty()) HistoryStore.record(gaugeId, value)
        }
        val now = System.currentTimeMillis()
        if (now - windowStartMs > MARKER_WINDOW_MS) {
            windowStartMs = now
            minSeen = value ?: Float.POSITIVE_INFINITY
            maxSeen = value ?: Float.NEGATIVE_INFINITY
        }
        invalidate()
    }

    override fun onDraw(canvas: Canvas) {
        val cfg = config ?: return
        val accent = cfg.accentColor
        val needleColor = cfg.secondaryColor
        val w = width.toFloat()
        val h = height.toFloat()
        val cx = w / 2f

        paint.style = Paint.Style.FILL
        paint.color = 0xFF141414.toInt()
        canvas.drawRoundRect(0f, 0f, w, h, 14f, 14f, paint)
        paint.style = Paint.Style.STROKE
        paint.color = 0xFF2A2A2A.toInt()
        paint.strokeWidth = 2f
        canvas.drawRoundRect(0f, 0f, w, h, 14f, 14f, paint)

        val t = targetValue
        smoothedValue = when {
            t == null -> null
            smoothedValue == null -> t
            else -> smoothedValue!! + (t - smoothedValue!!) * 0.35f
        }
        val v = smoothedValue

        textPaint.textAlign = Paint.Align.CENTER
        textPaint.color = 0xFFFFFFFF.toInt()
        textPaint.textSize = h * 0.08f
        textPaint.isFakeBoldText = false
        canvas.drawText(cfg.title, cx, h * 0.095f, textPaint)

        val arcTop = h * 0.13f
        val arcAreaH = h * 0.38f
        val r = min(w * 0.40f, arcAreaH * 0.88f)
        val cy = arcTop + r + arcAreaH * 0.05f
        arcRect.set(cx - r, cy - r, cx + r, cy + r)

        val minV = cfg.minVal
        val maxV = cfg.maxVal
        val range = (maxV - minV).coerceAtLeast(0.0001f)

        paint.style = Paint.Style.STROKE
        paint.strokeWidth = r * 0.08f
        paint.strokeCap = Paint.Cap.ROUND
        paint.color = 0xFF2A2A2A.toInt()
        canvas.drawArc(arcRect, 180f, 180f, false, paint)

        for (i in 0..6) {
            val f = i / 6f
            val rad = Math.toRadians(180.0 + 180.0 * f)
            val inR = r - r * 0.18f
            val outR = r - r * 0.07f
            paint.color = 0xFFFFFFFF.toInt()
            paint.strokeWidth = if (i % 2 == 0) r * 0.03f else r * 0.015f
            canvas.drawLine(
                cx + (cos(rad) * inR).toFloat(), cy + (sin(rad) * inR).toFloat(),
                cx + (cos(rad) * outR).toFloat(), cy + (sin(rad) * outR).toFloat(), paint
            )
        }

        val frac = if (v == null) 0f else ((v - minV) / range).coerceIn(0f, 1f)
        if (frac > 0f) {
            paint.strokeWidth = r * 0.08f
            paint.color = accent
            canvas.drawArc(arcRect, 180f, 180f * frac, false, paint)
        }

        // Маркеры Min (жёлтый) и Max (вторичный цвет) за 30 минут по полудуге
        if (minSeen != Float.POSITIVE_INFINITY) drawTriMarker(canvas, cx, cy, r, minV, range, minSeen, 0xFFFFD600.toInt())
        if (maxSeen != Float.NEGATIVE_INFINITY) drawTriMarker(canvas, cx, cy, r, minV, range, maxSeen, needleColor)

        val nRad = Math.toRadians(180.0 + 180.0 * frac)
        val nLen = r * 0.78f
        paint.strokeWidth = r * 0.06f
        paint.color = needleColor
        canvas.drawLine(cx, cy, cx + (cos(nRad) * nLen).toFloat(), cy + (sin(nRad) * nLen).toFloat(), paint)
        paint.style = Paint.Style.FILL
        paint.color = needleColor
        canvas.drawCircle(cx, cy, r * 0.08f, paint)

        val valStr = if (v == null) "—" else String.format(Locale.US, "%.${decimals}f %s", v, unit).trim()
        textPaint.color = accent
        textPaint.textSize = h * 0.095f
        textPaint.isFakeBoldText = true
        canvas.drawText(valStr, cx, cy + h * 0.11f, textPaint)

        val padX = w * 0.05f
        val graphTop = cy + h * 0.14f
        val graphBottom = h - h * 0.04f
        drawGraph(canvas, cfg, padX, graphTop, w - padX, graphBottom, accent)
    }

    private fun drawTriMarker(canvas: Canvas, cx: Float, cy: Float, r: Float, minV: Float, range: Float, value: Float, color: Int) {
        val frac = ((value - minV) / range).coerceIn(0f, 1f)
        val angleRad = Math.toRadians(180.0 + 180.0 * frac)
        val cosA = cos(angleRad).toFloat()
        val sinA = sin(angleRad).toFloat()
        val tipR = r - r * 0.02f
        val baseR = r + r * 0.11f
        val halfW = r * 0.06f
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

    private fun drawGraph(canvas: Canvas, cfg: GaugeConfig, left: Float, top: Float, right: Float, bottom: Float, lineColor: Int) {
        val gw = right - left
        val gh = bottom - top
        if (gw <= 0f || gh <= 0f) return
        paint.style = Paint.Style.FILL
        paint.color = 0xFF0E0E0E.toInt()
        canvas.drawRect(left, top, right, bottom, paint)
        paint.style = Paint.Style.STROKE
        paint.color = 0xFF3A404A.toInt()
        paint.strokeWidth = 1.5f
        canvas.drawLine(left, top, left, bottom, paint)
        canvas.drawLine(left, bottom, right, bottom, paint)

        val pts = HistoryStore.snapshot(gaugeId)
        if (pts.isEmpty()) return
        val now = System.currentTimeMillis()
        val start = now - HistoryStore.WINDOW_MS
        var realMin = Float.POSITIVE_INFINITY
        var realMax = Float.NEGATIVE_INFINITY
        var count = 0
        for (p in pts) {
            if (p.first < start) continue
            if (p.second < realMin) realMin = p.second
            if (p.second > realMax) realMax = p.second
            count++
        }
        if (count < 2) return

        val minV = if (cfg.graphAutoScale) min(cfg.minVal, realMin) else cfg.minVal
        val maxV = if (cfg.graphAutoScale) max(cfg.maxVal, realMax) else cfg.maxVal
        val rng = (maxV - minV).coerceAtLeast(0.0001f)

        graphPath.reset()
        fillPath.reset()
        var first = true
        var firstX = 0f
        for (p in pts) {
            if (p.first < start) continue
            val x = left + ((p.first - start).toFloat() / HistoryStore.WINDOW_MS) * gw
            val clamped = p.second.coerceIn(minV, maxV)
            val y = bottom - ((clamped - minV) / rng) * gh
            if (first) {
                graphPath.moveTo(x, y); fillPath.moveTo(x, bottom); fillPath.lineTo(x, y)
                firstX = x; first = false
            } else {
                graphPath.lineTo(x, y); fillPath.lineTo(x, y)
            }
        }
        fillPath.lineTo(right, bottom); fillPath.lineTo(firstX, bottom); fillPath.close()

        paint.style = Paint.Style.FILL
        paint.color = (lineColor and 0x00FFFFFF) or 0x26000000
        canvas.drawPath(fillPath, paint)

        paint.style = Paint.Style.STROKE
        paint.color = lineColor
        paint.strokeWidth = 2.5f
        canvas.drawPath(graphPath, paint)

        val dec = decimals.coerceIn(0, 3)
        textPaint.color = 0xFF9E9E9E.toInt()
        textPaint.textSize = gh * 0.16f
        textPaint.isFakeBoldText = false
        textPaint.textAlign = Paint.Align.LEFT
        canvas.drawText(String.format(Locale.US, "%.${dec}f", maxV), left + 6f, top + gh * 0.18f, textPaint)
        textPaint.textAlign = Paint.Align.RIGHT
        canvas.drawText(String.format(Locale.US, "%.${dec}f", minV), right - 6f, bottom - 6f, textPaint)
        textPaint.textAlign = Paint.Align.LEFT
        canvas.drawText("-10м", left + 6f, bottom - 6f, textPaint)
    }
}
