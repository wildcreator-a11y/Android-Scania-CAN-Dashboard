package com.scania.gauges

import android.content.Context
import android.graphics.*
import android.util.AttributeSet
import android.view.View
import kotlin.math.min

class LampGaugeView @JvmOverloads constructor(
    context: Context, attrs: AttributeSet? = null
) : View(context, attrs) {

    var config: GaugeConfig? = null
    var value: Float? = null

    private val paint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val textPaint = Paint(Paint.ANTI_ALIAS_FLAG)

    private val onColor = 0xFF00E676.toInt()
    private val offColor = 0xFF404040.toInt()

    override fun onDraw(canvas: Canvas) {
        val cfg = config ?: return
        val w = width.toFloat(); val h = height.toFloat()
        val cx = w / 2f; val cy = h / 2f

        val isOn = (value ?: 0f) > cfg.lampOnThreshold
        val color = if (isOn) onColor else offColor

        val iconSize = min(w, h) * 0.55f
        val iconCy = cy - h * 0.06f

        when (cfg.lampIcon.ifEmpty { guessIcon(cfg.signalId) }) {
            "parking_brake" -> drawParkingBrake(canvas, cx, iconCy, iconSize, color)
            "position_lights" -> drawPositionLights(canvas, cx, iconCy, iconSize, color)
            "headlights" -> drawHeadlights(canvas, cx, iconCy, iconSize, color, dipped = true)
            "main_beam" -> drawHeadlights(canvas, cx, iconCy, iconSize, color, dipped = false)
            "turn_left" -> drawArrow(canvas, cx, iconCy, iconSize, color, left = true)
            "turn_right" -> drawArrow(canvas, cx, iconCy, iconSize, color, left = false)
            else -> drawGeneric(canvas, cx, iconCy, iconSize, color)
        }

        // Подпись
        textPaint.textAlign = Paint.Align.CENTER
        textPaint.color = if (isOn) onColor else Ui.TEXT_DIM
        textPaint.textSize = h * 0.13f
        textPaint.isFakeBoldText = isOn
        canvas.drawText(cfg.title.ifEmpty { "—" }, cx, h - h * 0.04f, textPaint)
    }

    private fun guessIcon(signalId: String): String = when {
        signalId.contains("brk") -> "parking_brake"
        signalId.contains("pos") -> "position_lights"
        signalId.contains("dipped") -> "headlights"
        signalId.contains("main") -> "main_beam"
        else -> "generic"
    }

    private fun drawParkingBrake(c: Canvas, cx: Float, cy: Float, size: Float, color: Int) {
        val r = size / 2f
        paint.style = Paint.Style.STROKE
        paint.color = color
        paint.strokeWidth = size * 0.10f
        c.drawCircle(cx, cy, r, paint)
        // "P"
        paint.style = Paint.Style.FILL
        textPaint.textAlign = Paint.Align.CENTER
        textPaint.color = color
        textPaint.textSize = size * 0.55f
        textPaint.isFakeBoldText = true
        c.drawText("P", cx, cy + size * 0.20f, textPaint)
        // Скобки по бокам
        paint.style = Paint.Style.STROKE
        paint.color = color
        paint.strokeWidth = size * 0.06f
        c.drawLine(cx - r - size * 0.06f, cy - r * 0.55f,
                    cx - r - size * 0.06f, cy + r * 0.55f, paint)
        c.drawLine(cx + r + size * 0.06f, cy - r * 0.55f,
                    cx + r + size * 0.06f, cy + r * 0.55f, paint)
    }

    private fun drawPositionLights(c: Canvas, cx: Float, cy: Float, size: Float, color: Int) {
        val r = size * 0.22f
        paint.style = Paint.Style.FILL
        paint.color = color
        c.drawCircle(cx - r * 1.6f, cy, r * 0.6f, paint)
        c.drawCircle(cx + r * 1.6f, cy, r * 0.6f, paint)
        // Лучи в стороны
        paint.style = Paint.Style.STROKE
        paint.strokeWidth = size * 0.05f
        for (dx in listOf(-1f, 1f)) {
            for (i in 0..2) {
                val angle = Math.toRadians((if (dx < 0) 180.0 else 0.0) + (i - 1) * 25.0)
                val x1 = cx + dx * r * 2.4f
                val y1 = cy + Math.sin(angle).toFloat() * r * 0.3f
                val x2 = cx + dx * r * 3.4f
                val y2 = cy + Math.sin(angle).toFloat() * r * 0.9f
                c.drawLine(x1, y1, x2, y2, paint)
            }
        }
    }

    private fun drawHeadlights(c: Canvas, cx: Float, cy: Float, size: Float, color: Int, dipped: Boolean) {
        val r = size * 0.25f
        paint.style = Paint.Style.FILL
        paint.color = color
        if (dipped) {
            // Полукруг
            c.drawArc(RectF(cx - r, cy - r, cx + r, cy + r), 180f, 180f, true, paint)
        } else {
            c.drawCircle(cx, cy, r, paint)
        }
        // Лучи
        paint.style = Paint.Style.STROKE
        paint.strokeWidth = size * 0.05f
        for (i in 0..2) {
            val angle = Math.toRadians(20.0 + i * 25.0)
            val x1 = cx + (r * 1.2f * kotlin.math.cos(angle)).toFloat()
            val y1 = cy + (r * 1.2f * kotlin.math.sin(angle)).toFloat()
            val x2 = cx + (r * 2.0f * kotlin.math.cos(angle)).toFloat()
            val y2 = cy + (r * 2.0f * kotlin.math.sin(angle)).toFloat()
            c.drawLine(x1, y1, x2, y2, paint)
        }
    }

    private fun drawArrow(c: Canvas, cx: Float, cy: Float, size: Float, color: Int, left: Boolean) {
        val r = size * 0.4f
        paint.style = Paint.Style.FILL
        paint.color = color
        val path = Path()
        val dir = if (left) -1f else 1f
        path.moveTo(cx + dir * r, cy)
        path.lineTo(cx - dir * r * 0.2f, cy - r * 0.6f)
        path.lineTo(cx - dir * r * 0.2f, cy - r * 0.2f)
        path.lineTo(cx - dir * r, cy - r * 0.2f)
        path.lineTo(cx - dir * r, cy + r * 0.2f)
        path.lineTo(cx - dir * r * 0.2f, cy + r * 0.2f)
        path.lineTo(cx - dir * r * 0.2f, cy + r * 0.6f)
        path.close()
        c.drawPath(path, paint)
    }

    private fun drawGeneric(c: Canvas, cx: Float, cy: Float, size: Float, color: Int) {
        val r = size * 0.4f
        paint.style = Paint.Style.FILL
        paint.color = color
        c.drawCircle(cx, cy, r, paint)
    }
}