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

class TruckGaugeView @JvmOverloads constructor(
    context: Context, attrs: AttributeSet? = null
) : View(context, attrs) {

    companion object {
        private const val EMPTY_WEIGHT_KG = 12200f
        private val GREEN = 0xFF7CFF00.toInt()
        private val RED = 0xFFFF2A2A.toInt()
        private val AMBER = 0xFFFFA000.toInt()
        private val WHITE = 0xFFFFFFFF.toInt()
        private val TRUCK_FILL = 0xFF5A626E.toInt()
        private val TRUCK_DARK = 0xFF141414.toInt()
    }

    var config: GaugeConfig? = null
    var ax1Kg: Float? = null
    var ax2Kg: Float? = null
    var ax3Kg: Float? = null
    var fuelPercent: Float? = null

    var threshold1: Float = 8800f
    var threshold2: Float = 10000f
    var threshold3: Float = 9000f
    var threshold23Sum: Float = 15000f
    var tankCount: Int = 2

    private val paint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val textPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val cabPath = Path()
    private val winPath = Path()
    private val boxRect = RectF()

    override fun onDraw(canvas: Canvas) {
        val cfg = config
        val w = width.toFloat()
        val h = height.toFloat()
        val cx = w / 2f

        drawPanel(canvas, w, h)

        textPaint.textAlign = Paint.Align.CENTER
        textPaint.color = WHITE
        textPaint.textSize = h * 0.095f
        textPaint.isFakeBoldText = false
        canvas.drawText(cfg?.title ?: "", cx, h * 0.11f, textPaint)

        // Компактный и тёмный силуэт тягача
        val tLeft = w * 0.11f
        val tRight = w * 0.89f
        val tw = tRight - tLeft
        val top = h * 0.19f
        val bottom = h * 0.45f

        val cabW = tw * 0.27f
        val gap = tw * 0.02f
        val boxL = tLeft + cabW + gap
        val boxR = tRight

        cabPath.reset()
        cabPath.moveTo(tLeft, bottom)
        cabPath.lineTo(tLeft + cabW * 0.12f, top + (bottom - top) * 0.10f)
        cabPath.lineTo(tLeft + cabW * 0.52f, top)
        cabPath.lineTo(tLeft + cabW, top)
        cabPath.lineTo(tLeft + cabW, bottom)
        cabPath.close()
        paint.style = Paint.Style.FILL
        paint.color = TRUCK_FILL
        canvas.drawPath(cabPath, paint)

        paint.color = 0xFF2B303A.toInt()
        winPath.reset()
        winPath.moveTo(tLeft + cabW * 0.22f, top + (bottom - top) * 0.16f)
        winPath.lineTo(tLeft + cabW * 0.52f, top + (bottom - top) * 0.16f)
        winPath.lineTo(tLeft + cabW * 0.52f, top + (bottom - top) * 0.42f)
        winPath.lineTo(tLeft + cabW * 0.28f, top + (bottom - top) * 0.42f)
        winPath.close()
        canvas.drawPath(winPath, paint)

        paint.color = TRUCK_FILL
        boxRect.set(boxL, top, boxR, bottom)
        canvas.drawRoundRect(boxRect, 4f, 4f, paint)

        val totalKg = (ax1Kg ?: 0f) + (ax2Kg ?: 0f) + (ax3Kg ?: 0f)
        val fuel = fuelPercent ?: 0f
        val fuelCoeff = if (tankCount == 2) 14f else 7f
        val fuelKg = fuelCoeff * fuel * 0.6f
        val payloadKg = totalKg - (EMPTY_WEIGHT_KG + fuelKg)

        textPaint.textAlign = Paint.Align.CENTER
        textPaint.color = if (payloadKg >= 0f) GREEN else AMBER
        textPaint.textSize = (bottom - top) * 0.60f
        textPaint.isFakeBoldText = true
        val payloadY = (top + bottom) / 2f + (bottom - top) * 0.22f
        canvas.drawText(String.format(Locale.US, "%.1f", payloadKg / 1000f),
            (boxL + boxR) / 2f, payloadY, textPaint)

        val wheelR = tw * 0.052f
        val w1Cx = tLeft + cabW * 0.50f
        val w2Cx = boxR - tw * 0.28f
        val w3Cx = boxR - tw * 0.12f
        val wheelCy = bottom
        drawWheel(canvas, w1Cx, wheelCy, wheelR)
        drawWheel(canvas, w2Cx, wheelCy, wheelR)
        drawWheel(canvas, w3Cx, wheelCy, wheelR)

        val over23 = ((ax2Kg ?: 0f) + (ax3Kg ?: 0f)) > threshold23Sum
        val c1 = if (ax1Kg != null && ax1Kg!! >= threshold1) RED else GREEN
        val c2 = if (ax2Kg != null && (ax2Kg!! >= threshold2 || over23)) RED else GREEN
        val c3 = if (ax3Kg != null && (ax3Kg!! >= threshold3 || over23)) RED else GREEN

        val lineY = bottom + wheelR * 0.90f
        val numY = lineY + h * 0.105f
        val numSize = h * 0.092f
        drawAxleLabel(canvas, w1Cx, lineY, numY, wheelR * 1.6f, ax1Kg, c1, numSize)
        drawAxleLabel(canvas, w2Cx, lineY, numY, wheelR * 1.3f, ax2Kg, c2, numSize)
        drawAxleLabel(canvas, w3Cx, lineY, numY, wheelR * 1.3f, ax3Kg, c3, numSize)

        val divY = h * 0.70f
        paint.style = Paint.Style.STROKE
        paint.color = 0xFF4A505A.toInt()
        paint.strokeWidth = max(2f, h * 0.005f)
        canvas.drawLine(tLeft, divY, tRight, divY, paint)

        // Общий вес и [т] на одной нижней строке
        val totalStr = String.format(Locale.US, "%.1f", totalKg / 1000f)
        val unitStr = " [т]"
        val totalSize = h * 0.145f
        val unitSize = h * 0.095f

        textPaint.textSize = totalSize
        textPaint.isFakeBoldText = true
        val wNum = textPaint.measureText(totalStr)
        textPaint.textSize = unitSize
        textPaint.isFakeBoldText = false
        val wUnit = textPaint.measureText(unitStr)

        val startX = cx - (wNum + wUnit) / 2f
        val baseY = h * 0.89f

        textPaint.textAlign = Paint.Align.LEFT
        textPaint.color = GREEN
        textPaint.textSize = totalSize
        textPaint.isFakeBoldText = true
        canvas.drawText(totalStr, startX, baseY, textPaint)

        textPaint.color = 0xFFB0BEC5.toInt()
        textPaint.textSize = unitSize
        textPaint.isFakeBoldText = false
        canvas.drawText(unitStr, startX + wNum, baseY, textPaint)
    }

    private fun drawWheel(canvas: Canvas, cx: Float, cy: Float, r: Float) {
        paint.style = Paint.Style.FILL
        paint.color = 0xFFCFD8DC.toInt()
        canvas.drawCircle(cx, cy, r, paint)
        paint.color = TRUCK_DARK
        canvas.drawCircle(cx, cy, r * 0.55f, paint)
    }

    private fun drawAxleLabel(canvas: Canvas, cx: Float, lineY: Float, numY: Float,
                              halfW: Float, kg: Float?, color: Int, numSize: Float) {
        paint.style = Paint.Style.STROKE
        paint.color = 0xFF90A4AE.toInt()
        paint.strokeWidth = max(2f, numSize * 0.12f)
        canvas.drawLine(cx - halfW, lineY, cx + halfW, lineY, paint)

        textPaint.textAlign = Paint.Align.CENTER
        textPaint.color = color
        textPaint.textSize = numSize
        textPaint.isFakeBoldText = true
        val s = if (kg == null) "—" else String.format(Locale.US, "%.1f", kg / 1000f)
        canvas.drawText(s, cx, numY, textPaint)
    }

    private fun drawPanel(canvas: Canvas, w: Float, h: Float) {
        paint.style = Paint.Style.FILL
        paint.color = TRUCK_DARK
        canvas.drawRoundRect(0f, 0f, w, h, 14f, 14f, paint)
        paint.style = Paint.Style.STROKE
        paint.color = 0xFF2A2A2A.toInt()
        paint.strokeWidth = 2f
        canvas.drawRoundRect(0f, 0f, w, h, 14f, 14f, paint)
    }
}
