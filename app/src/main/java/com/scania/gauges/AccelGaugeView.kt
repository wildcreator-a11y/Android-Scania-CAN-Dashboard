package com.scania.gauges

import android.content.Context
import android.graphics.*
import android.util.AttributeSet
import android.view.View
import kotlin.math.min

class AccelGaugeView @JvmOverloads constructor(
    context: Context, attrs: AttributeSet? = null
) : View(context, attrs) {

    var latValue: Float? = null
    var longValue: Float? = null
    var unit: String = "м/с²"
    var decimals: Int = 2

    private var smoothedLat: Float? = null
    private var smoothedLong: Float? = null

    private val paint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val textPaint = Paint(Paint.ANTI_ALIAS_FLAG)

    override fun onDraw(canvas: Canvas) {
        val w = width.toFloat(); val h = height.toFloat()
        val cx = w / 2f

        drawPanel(canvas, w, h)

        smoothedLat = smooth(smoothedLat, latValue, 0.5f)
        smoothedLong = smooth(smoothedLong, longValue, 0.5f)

        val bottomH = h * 0.14f
        val drawH = h - bottomH
        val tCy = drawH / 2f
        val minSide = min(w, drawH)
        val tW = minSide * 0.20f
        val tH = drawH * 0.32f

        drawTruck(canvas, cx, tCy, tW, tH)

        val marginPx = minSide * 0.035f
        val gapPx = minSide * 0.03f
        val maxH = w / 2f - tW / 2f - gapPx - marginPx
        val maxV = drawH / 2f - tH / 2f - gapPx - marginPx
        val maxLen = min(maxH, maxV).coerceAtLeast(8f)
        val maxVal = 6f

        val lv = smoothedLat ?: 0f
        val lvl = smoothedLong ?: 0f

        if (lv > 0.05f) drawArrow(canvas, cx, tCy, "right", lv, tW, gapPx, maxLen, maxVal)
        else if (lv < -0.05f) drawArrow(canvas, cx, tCy, "left", -lv, tW, gapPx, maxLen, maxVal)

        if (lvl > 0.05f) drawArrow(canvas, cx, tCy, "down", lvl, tH, gapPx, maxLen, maxVal)
        else if (lvl < -0.05f) drawArrow(canvas, cx, tCy, "up", -lvl, tH, gapPx, maxLen, maxVal)

        textPaint.textAlign = Paint.Align.CENTER
        textPaint.color = Ui.GREEN
        textPaint.textSize = bottomH * 0.62f
        textPaint.isFakeBoldText = true
        val dec = decimals.coerceIn(0, 3)
        val latStr = smoothedLat?.let { String.format("%.${dec}f", it) } ?: "—"
        val lngStr = smoothedLong?.let { String.format("%.${dec}f", it) } ?: "—"
        canvas.drawText("Б: $latStr   П: $lngStr  $unit", cx, h - bottomH * 0.20f, textPaint)
    }

    private fun smooth(prev: Float?, cur: Float?, alpha: Float): Float? = when {
        cur == null -> null
        prev == null -> cur
        else -> prev + (cur - prev) * alpha
    }

    private fun drawTruck(canvas: Canvas, cx: Float, cy: Float, w: Float, h: Float) {
        val left = cx - w / 2f; val right = cx + w / 2f
        val top = cy - h / 2f; val bottom = cy + h / 2f

        paint.style = Paint.Style.FILL
        paint.color = 0xFF262626.toInt()
        val cabBottom = top + h * 0.42f
        canvas.drawRoundRect(RectF(left, top, right, cabBottom), 8f, 8f, paint)
        paint.color = 0xFF3D3D3D.toInt()
        canvas.drawRoundRect(RectF(left + w * 0.12f, top + h * 0.08f,
            right - w * 0.12f, top + h * 0.22f), 4f, 4f, paint)
        paint.color = 0xFF1A1A1A.toInt()
        canvas.drawRoundRect(RectF(left + w * 0.05f, cabBottom, right - w * 0.05f, bottom), 6f, 6f, paint)

        paint.style = Paint.Style.STROKE
        paint.color = 0xFFFFFFFF.toInt()
        paint.strokeWidth = 2f
        canvas.drawRoundRect(RectF(left, top, right, bottom), 8f, 8f, paint)
    }

    private fun drawArrow(canvas: Canvas, cx: Float, cy: Float, dir: String,
                          value: Float, truckSide: Float, gapPx: Float,
                          maxLen: Float, maxVal: Float) {
        val mag = value.coerceIn(0f, maxVal)
        if (mag < 0.1f) return
        val len = (mag / maxVal) * maxLen
        val color = when {
            mag < 1.5f -> 0xFF00E676.toInt()
            mag < 3.5f -> 0xFFFFD600.toInt()
            else -> 0xFFE53935.toInt()
        }
        paint.color = color
        paint.style = Paint.Style.STROKE
        paint.strokeWidth = 6f
        paint.strokeCap = Paint.Cap.ROUND

        val startOff = truckSide / 2f + gapPx
        val (dx, dy) = when (dir) {
            "up" -> 0f to -1f
            "down" -> 0f to 1f
            "left" -> -1f to 0f
            "right" -> 1f to 0f
            else -> return
        }
        val x1 = cx + dx * startOff; val y1 = cy + dy * startOff
        val x2 = cx + dx * (startOff + len); val y2 = cy + dy * (startOff + len)
        canvas.drawLine(x1, y1, x2, y2, paint)

        paint.style = Paint.Style.FILL
        val hs = 10f
        val path = Path()
        when (dir) {
            "up" -> {
                path.moveTo(x2, y2 - 2f)
                path.lineTo(x2 - hs, y2 + hs)
                path.lineTo(x2 + hs, y2 + hs)
            }
            "down" -> {
                path.moveTo(x2, y2 + 2f)
                path.lineTo(x2 - hs, y2 - hs)
                path.lineTo(x2 + hs, y2 - hs)
            }
            "left" -> {
                path.moveTo(x2 - 2f, y2)
                path.lineTo(x2 + hs, y2 - hs)
                path.lineTo(x2 + hs, y2 + hs)
            }
            "right" -> {
                path.moveTo(x2 + 2f, y2)
                path.lineTo(x2 - hs, y2 - hs)
                path.lineTo(x2 - hs, y2 + hs)
            }
        }
        path.close()
        canvas.drawPath(path, paint)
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