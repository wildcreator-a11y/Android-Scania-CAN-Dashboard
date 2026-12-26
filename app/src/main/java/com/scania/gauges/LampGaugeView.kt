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
    private val offColor = 0xFF4A4A4A.toInt()

    override fun onDraw(canvas: Canvas) {
        val cfg = config ?: return
        val w = width.toFloat(); val h = height.toFloat()
        val cx = w / 2f

        drawPanel(canvas, w, h)

        val isOn = (value ?: 0f) > cfg.lampOnThreshold
        val color = if (isOn) onColor else offColor

        val iconSize = min(w, h) * 0.55f
        val iconCy = h * 0.44f

        when (cfg.lampIcon.ifEmpty { guessIcon(cfg.signalId) }) {
            "parking_brake" -> drawParkingBrake(canvas, cx, iconCy, iconSize, color)
            "position_lights" -> drawPositionLights(canvas, cx, iconCy, iconSize, color)
            "headlights" -> drawLowBeam(canvas, cx, iconCy, iconSize, color)
            "main_beam" -> drawHighBeam(canvas, cx, iconCy, iconSize, color)
            "turn_left" -> drawTurnArrow(canvas, cx, iconCy, iconSize, color, left = true)
            "turn_right" -> drawTurnArrow(canvas, cx, iconCy, iconSize, color, left = false)
            "drl" -> drawDrl(canvas, cx, iconCy, iconSize, color)
            "reverse" -> drawReverse(canvas, cx, iconCy, iconSize, color)
            else -> drawGeneric(canvas, cx, iconCy, iconSize, color)
        }

        textPaint.textAlign = Paint.Align.CENTER
        textPaint.color = if (isOn) onColor else Ui.TEXT_DIM
        textPaint.textSize = h * 0.11f
        textPaint.isFakeBoldText = isOn
        canvas.drawText(cfg.title.ifEmpty { "—" }, cx, h - h * 0.06f, textPaint)
    }

    private fun guessIcon(signalId: String): String = when {
        signalId.contains("brk") -> "parking_brake"
        signalId.contains("pos") -> "position_lights"
        signalId.contains("drl") -> "drl"
        signalId.contains("dipped") -> "headlights"
        signalId.contains("main") -> "main_beam"
        signalId.contains("reverse") -> "reverse"
        else -> "generic"
    }

    private fun drawParkingBrake(c: Canvas, cx: Float, cy: Float, size: Float, color: Int) {
        val r = size * 0.32f
        paint.style = Paint.Style.STROKE
        paint.color = color
        paint.strokeWidth = size * 0.08f
        c.drawCircle(cx, cy, r, paint)

        paint.style = Paint.Style.FILL
        textPaint.textAlign = Paint.Align.CENTER
        textPaint.color = color
        textPaint.textSize = size * 0.50f
        textPaint.isFakeBoldText = true
        c.drawText("P", cx, cy + size * 0.19f, textPaint)

        paint.style = Paint.Style.STROKE
        paint.strokeWidth = size * 0.06f
        paint.strokeCap = Paint.Cap.ROUND
        val pr = r * 1.30f
        c.drawArc(RectF(cx - pr, cy - pr, cx + pr, cy + pr), 135f, 70f, false, paint)
        c.drawArc(RectF(cx - pr, cy - pr, cx + pr, cy + pr), -25f, 70f, false, paint)
    }

    private fun drawPositionLights(c: Canvas, cx: Float, cy: Float, size: Float, color: Int) {
        val r = size * 0.11f
        val gap = r * 2.6f
        paint.style = Paint.Style.FILL
        paint.color = color
        c.drawCircle(cx - gap, cy, r, paint)
        c.drawCircle(cx + gap, cy, r, paint)
        paint.style = Paint.Style.STROKE
        paint.strokeWidth = size * 0.05f
        paint.strokeCap = Paint.Cap.ROUND
        for (i in -1..1) {
            val yOff = i * r * 1.6f
            c.drawLine(cx - gap - r - size * 0.04f, cy + yOff,
                       cx - gap - r - size * 0.18f, cy + yOff, paint)
            c.drawLine(cx + gap + r + size * 0.04f, cy + yOff,
                       cx + gap + r + size * 0.18f, cy + yOff, paint)
        }
    }

    private fun drawLowBeam(c: Canvas, cx: Float, cy: Float, size: Float, color: Int) {
        val r = size * 0.24f
        paint.style = Paint.Style.FILL
        paint.color = color
        val path = Path().apply {
            moveTo(cx - r, cy - r)
            lineTo(cx - r, cy + r)
            arcTo(RectF(cx - r, cy - r, cx + r, cy + r), 90f, -180f, false)
            close()
        }
        c.drawPath(path, paint)
        paint.style = Paint.Style.STROKE
        paint.strokeWidth = size * 0.05f
        paint.strokeCap = Paint.Cap.ROUND
        for (i in 0..2) {
            val angle = Math.toRadians(15.0 + i * 20.0)
            val cosA = Math.cos(angle).toFloat()
            val sinA = Math.sin(angle).toFloat()
            c.drawLine(cx + r * 1.25f * cosA, cy + r * 1.25f * sinA,
                       cx + r * 2.10f * cosA, cy + r * 2.10f * sinA, paint)
        }
    }

    private fun drawHighBeam(c: Canvas, cx: Float, cy: Float, size: Float, color: Int) {
        val r = size * 0.22f
        paint.style = Paint.Style.FILL
        paint.color = color
        c.drawCircle(cx, cy, r, paint)
        paint.style = Paint.Style.STROKE
        paint.strokeWidth = size * 0.05f
        paint.strokeCap = Paint.Cap.ROUND
        for (i in -1..1) {
            val yOff = i * r * 1.4f
            c.drawLine(cx + r + size * 0.04f, cy + yOff,
                       cx + r + size * 0.22f, cy + yOff, paint)
        }
    }

    private fun drawDrl(c: Canvas, cx: Float, cy: Float, size: Float, color: Int) {
        val w = size * 0.18f
        val h = size * 0.06f
        paint.style = Paint.Style.FILL
        paint.color = color
        c.drawRoundRect(RectF(cx - size * 0.42f, cy - h / 2, cx - size * 0.42f + w, cy + h / 2), 3f, 3f, paint)
        c.drawRoundRect(RectF(cx + size * 0.42f - w, cy - h / 2, cx + size * 0.42f, cy + h / 2), 3f, 3f, paint)
        paint.style = Paint.Style.STROKE
        paint.strokeWidth = size * 0.04f
        paint.strokeCap = Paint.Cap.ROUND
        for (i in -1..1) {
            c.drawLine(cx - size * 0.42f + w / 2 + i * size * 0.06f, cy - h / 2 - size * 0.04f,
                       cx - size * 0.42f + w / 2 + i * size * 0.06f, cy - h / 2 - size * 0.14f, paint)
            c.drawLine(cx + size * 0.42f - w / 2 + i * size * 0.06f, cy - h / 2 - size * 0.04f,
                       cx + size * 0.42f - w / 2 + i * size * 0.06f, cy - h / 2 - size * 0.14f, paint)
        }
    }

    private fun drawReverse(c: Canvas, cx: Float, cy: Float, size: Float, color: Int) {
        val r = size * 0.14f
        paint.style = Paint.Style.FILL
        paint.color = color
        for (offY in listOf(-r * 1.2f, r * 1.2f)) {
            val path = Path().apply {
                moveTo(cx - r * 2f, cy + offY)
                lineTo(cx - r * 0.4f, cy + offY - r * 0.6f)
                lineTo(cx - r * 0.4f, cy + offY - r * 0.2f)
                lineTo(cx + r * 2f, cy + offY - r * 0.2f)
                lineTo(cx + r * 2f, cy + offY + r * 0.2f)
                lineTo(cx - r * 0.4f, cy + offY + r * 0.2f)
                lineTo(cx - r * 0.4f, cy + offY + r * 0.6f)
                close()
            }
            c.drawPath(path, paint)
        }
    }

    private fun drawTurnArrow(c: Canvas, cx: Float, cy: Float, size: Float, color: Int, left: Boolean) {
        val r = size * 0.36f
        val dir = if (left) -1f else 1f
        paint.style = Paint.Style.FILL
        paint.color = color
        val path = Path().apply {
            moveTo(cx + dir * r, cy)
            lineTo(cx - dir * r * 0.25f, cy - r * 0.70f)
            lineTo(cx - dir * r * 0.25f, cy - r * 0.25f)
            lineTo(cx - dir * r, cy - r * 0.25f)
            lineTo(cx - dir * r, cy + r * 0.25f)
            lineTo(cx - dir * r * 0.25f, cy + r * 0.25f)
            lineTo(cx - dir * r * 0.25f, cy + r * 0.70f)
            close()
        }
        c.drawPath(path, paint)
    }

    private fun drawGeneric(c: Canvas, cx: Float, cy: Float, size: Float, color: Int) {
        val r = size * 0.34f
        paint.style = Paint.Style.FILL
        paint.color = color
        c.drawCircle(cx, cy, r, paint)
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