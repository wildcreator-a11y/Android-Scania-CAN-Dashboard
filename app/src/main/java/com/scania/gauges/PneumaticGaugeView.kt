package com.scania.gauges

import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.RectF
import android.util.AttributeSet
import android.view.View
import java.util.Locale
import kotlin.math.min

class PneumaticGaugeView @JvmOverloads constructor(
    context: Context, attrs: AttributeSet? = null
) : View(context, attrs) {

    companion object {
        private val WHITE = 0xFFFFFFFF.toInt()
    }

    var config: GaugeConfig? = null
    var c1Bar: Float? = null
    var c2Bar: Float? = null
    var c3Bar: Float? = null

    private val paint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val textPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val rect = RectF()

    override fun onDraw(canvas: Canvas) {
        val cfg = config ?: return
        val normalColor = cfg.accentColor
        val warnColor = cfg.secondaryColor
        val w = width.toFloat()
        val h = height.toFloat()

        paint.style = Paint.Style.FILL
        paint.color = 0xFF141414.toInt()
        canvas.drawRoundRect(0f, 0f, w, h, 14f, 14f, paint)
        paint.style = Paint.Style.STROKE
        paint.color = 0xFF2A2A2A.toInt()
        paint.strokeWidth = 2f
        canvas.drawRoundRect(0f, 0f, w, h, 14f, 14f, paint)

        val padX = w * 0.05f
        val padY = h * 0.07f
        val rowH = (h - padY * 2f) / 3f

        val values = arrayOf(c1Bar, c2Bar, c3Bar)
        val badges = arrayOf("1", "2", "P")

        for (i in 0..2) {
            val cy = padY + rowH * (i + 0.5f)
            val valBar = values[i]
            val lowWarn = valBar != null && valBar < 5.5f
            val accent = if (lowWarn) warnColor else normalColor

            val iconR = min(rowH * 0.34f, w * 0.075f)
            val iconCx = padX + iconR * 1.25f
            drawBrakeSymbol(canvas, iconCx, cy, iconR, badges[i], if (lowWarn) warnColor else WHITE)

            val numStr = if (valBar == null) "—" else String.format(Locale.US, "%.1f", valBar)
            val numSize = rowH * 0.50f
            textPaint.textAlign = Paint.Align.RIGHT
            textPaint.color = accent
            textPaint.textSize = numSize
            textPaint.isFakeBoldText = true
            val fm = textPaint.fontMetrics
            val baseline = cy - (fm.ascent + fm.descent) / 2f
            canvas.drawText(numStr, w - padX, baseline, textPaint)

            val numAreaW = w * 0.23f
            val barLeft = iconCx + iconR * 1.55f
            val barRight = w - padX - numAreaW
            val barH = rowH * 0.42f
            val barTop = cy - barH / 2f
            if (barRight > barLeft + 20f) {
                drawSegmentBar(canvas, barLeft, barTop, barRight, barTop + barH, valBar, 12.0f, accent)
            }
        }
    }

    private fun drawBrakeSymbol(canvas: Canvas, cx: Float, cy: Float, r: Float, label: String, color: Int) {
        paint.style = Paint.Style.STROKE
        paint.color = color
        paint.strokeWidth = maxOf(2f, r * 0.16f)
        canvas.drawCircle(cx, cy, r * 0.78f, paint)

        val outerR = r * 1.05f
        rect.set(cx - outerR, cy - outerR, cx + outerR, cy + outerR)
        canvas.drawArc(rect, 145f, 70f, false, paint)
        canvas.drawArc(rect, 325f, 70f, false, paint)

        textPaint.textAlign = Paint.Align.CENTER
        textPaint.color = color
        textPaint.textSize = r * 0.95f
        textPaint.isFakeBoldText = true
        val fm = textPaint.fontMetrics
        canvas.drawText(label, cx, cy - (fm.ascent + fm.descent) / 2f, textPaint)
    }

    private fun drawSegmentBar(canvas: Canvas, left: Float, top: Float, right: Float, bottom: Float,
                               valBar: Float?, maxBar: Float, activeColor: Int) {
        val segCount = 10
        val gap = (right - left) * 0.018f
        val segW = (right - left - gap * (segCount - 1)) / segCount
        val frac = if (valBar == null || maxBar <= 0f) 0f else (valBar / maxBar).coerceIn(0f, 1f)
        val filled = (frac * segCount).toInt()
        val partial = frac * segCount - filled

        paint.style = Paint.Style.FILL
        for (s in 0 until segCount) {
            val x1 = left + s * (segW + gap)
            val x2 = x1 + segW
            rect.set(x1, top, x2, bottom)
            paint.color = 0xFF2B3038.toInt()
            canvas.drawRoundRect(rect, 3f, 3f, paint)

            if (s < filled || (s == filled && partial > 0.08f)) {
                val fillW = if (s < filled) segW else segW * partial
                rect.set(x1, top, x1 + fillW, bottom)
                paint.color = activeColor
                canvas.drawRoundRect(rect, 3f, 3f, paint)
            }
        }
    }
}

