package com.scania.gauges

import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.util.AttributeSet
import android.view.View
import java.util.Locale
import kotlin.math.max
import kotlin.math.min

class DigitalGaugeView @JvmOverloads constructor(
    context: Context, attrs: AttributeSet? = null
) : View(context, attrs) {

    var gaugeId: String = ""

    private var config: GaugeConfig? = null
    private var unit: String = ""
    private var decimals: Int = 1
    private var targetValue: Float? = null

    private val paint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val textPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val segPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL }
    private val segRect = RectF()
    private val graphPath = Path()
    private val fillPath = Path()

    private val segMap = mapOf(
        '0' to intArrayOf(1,1,1,1,1,1,0), '1' to intArrayOf(0,1,1,0,0,0,0),
        '2' to intArrayOf(1,1,0,1,1,0,1), '3' to intArrayOf(1,1,1,1,0,0,1),
        '4' to intArrayOf(0,1,1,0,0,1,1), '5' to intArrayOf(1,0,1,1,0,1,1),
        '6' to intArrayOf(1,0,1,1,1,1,1), '7' to intArrayOf(1,1,1,0,0,0,0),
        '8' to intArrayOf(1,1,1,1,1,1,1), '9' to intArrayOf(1,1,1,1,0,1,1),
        '-' to intArrayOf(0,0,0,0,0,0,1)
    )

    fun update(cfg: GaugeConfig, value: Float?, unit: String, decimals: Int) {
        config = cfg
        this.unit = unit
        this.decimals = decimals.coerceIn(0, 4)
        targetValue = value
        if (value != null && gaugeId.isNotEmpty() && cfg.showGraph) {
            HistoryStore.record(gaugeId, value)
        }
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
        val v = targetValue
        val activeDigitColor = if (isAlarm(cfg, v)) cfg.secondaryColor else cfg.accentColor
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

        val valStr = if (v == null) "----" else String.format(Locale.US, "%.${decimals}f", v)

        if (!cfg.showGraph) {
            textPaint.textAlign = Paint.Align.CENTER
            textPaint.color = 0xFFFFFFFF.toInt()
            textPaint.textSize = h * 0.13f
            textPaint.isFakeBoldText = false
            canvas.drawText(cfg.title, cx, h * 0.16f, textPaint)

            val digitTop = h * 0.23f
            val digitH = h * 0.50f
            drawSegmented(canvas, valStr, cx, digitTop, digitH, w * 0.88f, activeDigitColor)

            if (unit.isNotEmpty()) {
                textPaint.color = 0xFFB0BEC5.toInt()
                textPaint.textSize = h * 0.13f
                canvas.drawText(unit, cx, h * 0.90f, textPaint)
            }
            return
        }

        textPaint.textAlign = Paint.Align.CENTER
        textPaint.color = 0xFFFFFFFF.toInt()
        textPaint.textSize = h * 0.085f
        textPaint.isFakeBoldText = false
        canvas.drawText(cfg.title, cx, h * 0.10f, textPaint)

        val digitTop = h * 0.135f
        val digitH = h * 0.28f
        drawSegmented(canvas, valStr, cx, digitTop, digitH, w * 0.88f, activeDigitColor)

        if (unit.isNotEmpty()) {
            textPaint.color = 0xFFFFFFFF.toInt()
            textPaint.textSize = h * 0.075f
            textPaint.textAlign = Paint.Align.CENTER
            textPaint.isFakeBoldText = false
            canvas.drawText(unit, cx, digitTop + digitH + h * 0.085f, textPaint)
        }

        val padX = w * 0.045f
        val graphTop = digitTop + digitH + h * 0.12f
        val graphBottom = h - h * 0.04f
        drawGraph(canvas, cfg, padX, graphTop, w - padX, graphBottom, cfg.accentColor, cfg.secondaryColor)
    }

    private fun drawSegmented(canvas: Canvas, text: String, cx: Float, top: Float, areaH: Float, maxW: Float, color: Int) {
        var digitH = areaH
        var digitW = digitH * 0.55f
        var gap = digitW * 0.22f

        var charCount = 0
        for (ch in text) if (ch != '.' && ch != ',') charCount++
        if (charCount == 0) charCount = 1

        var totalW = charCount * digitW + (charCount - 1) * gap
        if (totalW > maxW && totalW > 0f) {
            val scale = maxW / totalW
            digitH *= scale; digitW *= scale; gap *= scale; totalW = maxW
        }

        val dotR = digitW * 0.105f
        val yTop = top + (areaH - digitH) / 2f
        var x = cx - totalW / 2f
        val t = digitH * 0.11f
        val names = charArrayOf('a','b','c','d','e','f','g')

        for (ch in text) {
            if (ch == '.' || ch == ',') {
                segPaint.color = color
                canvas.drawCircle(x - gap * 0.5f, yTop + digitH - dotR * 1.5f, dotR, segPaint)
            } else {
                val segs = segMap[ch] ?: intArrayOf(0,0,0,0,0,0,0)
                for (i in 0..6) if (segs[i] == 1) drawSeg(canvas, names[i], x, yTop, digitW, digitH, t, color)
                x += digitW + gap
            }
        }
    }

    private fun drawSeg(canvas: Canvas, seg: Char, x: Float, y: Float, w: Float, h: Float, t: Float, color: Int) {
        segPaint.color = color
        val half = h / 2f
        val r = t * 0.35f
        when (seg) {
            'a' -> segRect.set(x + t * 0.5f, y, x + w - t * 0.5f, y + t)
            'd' -> segRect.set(x + t * 0.5f, y + h - t, x + w - t * 0.5f, y + h)
            'g' -> segRect.set(x + t * 0.5f, y + half - t / 2f, x + w - t * 0.5f, y + half + t / 2f)
            'f' -> segRect.set(x, y + t * 0.5f, x + t, y + half - t * 0.25f)
            'b' -> segRect.set(x + w - t, y + t * 0.5f, x + w, y + half - t * 0.25f)
            'e' -> segRect.set(x, y + half + t * 0.25f, x + t, y + h - t * 0.5f)
            'c' -> segRect.set(x + w - t, y + half + t * 0.25f, x + w, y + h - t * 0.5f)
        }
        canvas.drawRoundRect(segRect, r, r, segPaint)
    }

    private fun drawGraph(canvas: Canvas, cfg: GaugeConfig, left: Float, top: Float, right: Float, bottom: Float, lineColor: Int, alarmColor: Int) {
        val gw = right - left
        val gh = bottom - top
        if (gw <= 0f || gh <= 0f) return

        paint.style = Paint.Style.FILL
        paint.color = 0xFF0E0E0E.toInt()
        canvas.drawRect(left, top, right, bottom, paint)

        val pts = HistoryStore.snapshot(gaugeId)
        if (pts.isEmpty()) {
            textPaint.textAlign = Paint.Align.CENTER
            textPaint.color = 0xFF4A4A4A.toInt()
            textPaint.textSize = gh * 0.20f
            canvas.drawText("—", (left + right) / 2f, (top + bottom) / 2f, textPaint)
            return
        }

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

        // Отрисовка тревожных участков (где значение вышло за alarmMin / alarmMax) поверх основной линии
        if (!cfg.alarmMin.isNaN() || !cfg.alarmMax.isNaN()) {
            paint.color = alarmColor
            paint.strokeWidth = 3.0f
            var prevX = 0f
            var prevY = 0f
            var prevVal = 0f
            var hasPrev = false
            for (p in pts) {
                if (p.first < start) continue
                val x = left + ((p.first - start).toFloat() / HistoryStore.WINDOW_MS) * gw
                val clamped = p.second.coerceIn(minV, maxV)
                val y = bottom - ((clamped - minV) / rng) * gh
                if (hasPrev && (isAlarm(cfg, prevVal) || isAlarm(cfg, p.second))) {
                    canvas.drawLine(prevX, prevY, x, y, paint)
                }
                prevX = x; prevY = y; prevVal = p.second; hasPrev = true
            }
        }

        val dec = decimals.coerceIn(0, 3)
        textPaint.color = 0xFF9E9E9E.toInt()
        textPaint.textSize = gh * 0.16f
        textPaint.isFakeBoldText = false
	textPaint.textAlign = Paint.Align.LEFT
	canvas.drawText(String.format(Locale.US, "%.${dec}f", minV), left + gw * 0.02f, bottom - gh * 0.06f, textPaint)
	textPaint.textAlign = Paint.Align.RIGHT
	canvas.drawText(String.format(Locale.US, "%.${dec}f", maxV), right - gw * 0.02f, bottom - gh * 0.06f, textPaint)
	}
}