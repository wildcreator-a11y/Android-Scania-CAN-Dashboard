package com.scania.gauges

import android.content.Context
import android.graphics.*
import android.util.AttributeSet
import android.view.View
import kotlin.math.abs
import kotlin.math.min

class AccelGaugeView @JvmOverloads constructor(
    context: Context, attrs: AttributeSet? = null
) : View(context, attrs) {

    var config: GaugeConfig? = null
    var latValue: Float? = null
    var longValue: Float? = null
    var latUnit: String = "м/с²"
    var decimals: Int = 2

    private val paint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val textPaint = Paint(Paint.ANTI_ALIAS_FLAG)

    override fun onDraw(canvas: Canvas) {
        val cfg = config ?: return
        val w = width.toFloat(); val h = height.toFloat()
        val cx = w / 2f; val cy = h / 2f
        val bottomH = h * 0.16f
        val drawH = h - bottomH
        val tCy = drawH / 2f
        val minSide = min(w, drawH)
        val tW = minSide * 0.30f
        val tH = minSide * 0.62f

        drawTruck(canvas, cx, tCy, tW, tH)

        val maxLen = minSide * 0.46f
        val maxVal = 8f
        val lv = latValue ?: 0f
        val lvl = longValue ?: 0f

        // Lateral: > 0 = вправо, < 0 = влево
        if (lv > 0.05f) drawArrow(canvas, cx, tCy, "right", lv, tW, maxLen, maxVal)
        else if (lv < -0.05f) drawArrow(canvas, cx, tCy, "left", -lv, tW, maxLen, maxVal)

        // Longitudinal: > 0 = разгон (назад), < 0 = замедление (вперёд)
        if (lvl > 0.05f) drawArrow(canvas, cx, tCy, "down", lvl, tH, maxLen, maxVal)
        else if (lvl < -0.05f) drawArrow(canvas, cx, tCy, "up", -lvl, tH, maxLen, maxVal)

        // Численное значение
        textPaint.textAlign = Paint.Align.CENTER
        textPaint.color = Ui.GREEN
        textPaint.textSize = h * 0.095f
        textPaint.isFakeBoldText = true
        val latStr = latValue?.let { String.format("%.${decimals}f", it) } ?: "—"
        val lngStr = longValue?.let { String.format("%.${decimals}f", it) } ?: "—"
        val line = "Б: $latStr   П: $lngStr  $latUnit"
        canvas.drawText(line, cx, h - h * 0.025f, textPaint)
    }

    private fun drawTruck(canvas: Canvas, cx: Float, cy: Float, w: Float, h: Float) {
        val left = cx - w / 2f; val right = cx + w / 2f
        val top = cy - h / 2f; val bottom = cy + h / 2f

        // Cab
        paint.style = Paint.Style.FILL
        paint.color = 0xFF262626.toInt()
        val cabBottom = top + h * 0.40f
        canvas.drawRoundRect(RectF(left, top, right, cabBottom), 12f, 12f, paint)
        // Windshield
        paint.color = 0xFF3D3D3D.toInt()
        canvas.drawRoundRect(RectF(left + w * 0.12f, top + h * 0.06f,
            right - w * 0.12f, top + h * 0.20f), 6f, 6f, paint)
        // Body
        paint.color = 0xFF1A1A1A.toInt()
        canvas.drawRoundRect(RectF(left + w * 0.05f, cabBottom, right - w * 0.05f, bottom), 8f, 8f, paint)
        // Outline
        paint.style = Paint.Style.STROKE
        paint.color = 0xFFFFFFFF.toInt()
        paint.strokeWidth = 2.5f
        canvas.drawRoundRect(RectF(left, top, right, bottom), 12f, 12f, paint)
    }

    private fun drawArrow(canvas: Canvas, cx: Float, cy: Float, dir: String,
                          value: Float, truckSide: Float, maxLen: Float, maxVal: Float) {
        val mag = value.coerceIn(0f, maxVal)
        if (mag < 0.1f) return
        val len = (mag / maxVal) * maxLen
        val color = when {
            mag < 1.5f -> 0xFF00E676.toInt()
            mag < 4.0f -> 0xFFFFD600.toInt()
            else -> 0xFFE53935.toInt()
        }
        paint.color = color
        paint.style = Paint.Style.STROKE
        paint.strokeWidth = 7f
        paint.strokeCap = Paint.Cap.ROUND

        val startOff = truckSide / 2f + 8f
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

        // Arrowhead
        paint.style = Paint.Style.FILL
        val hs = 13f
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
}