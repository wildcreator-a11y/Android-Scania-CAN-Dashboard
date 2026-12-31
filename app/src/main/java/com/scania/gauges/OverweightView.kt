package com.scania.gauges

import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.util.AttributeSet
import android.view.View
import kotlin.math.min

class OverweightView @JvmOverloads constructor(
    context: Context, attrs: AttributeSet? = null
) : View(context, attrs) {

    var config: GaugeConfig? = null
    var ax1Kg: Float? = null
    var ax2Kg: Float? = null
    var ax3Kg: Float? = null
    var isEditMode: Boolean = false

    private val paint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val textPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val weightPath = Path()
    private val handleRect = RectF()

    fun isOverloaded(): Boolean {
        val cfg = config ?: return false
        val a1 = ax1Kg ?: 0f
        val a2 = ax2Kg ?: 0f
        val a3 = ax3Kg ?: 0f
        val over1 = cfg.thr1 > 0f && a1 > cfg.thr1
        val over2 = cfg.thr2 > 0f && a2 > cfg.thr2
        val over3 = cfg.thr3 > 0f && a3 > cfg.thr3
        val over23 = cfg.thr23 > 0f && (a2 + a3) > cfg.thr23
        return over1 || over2 || over3 || over23
    }

    override fun onDraw(canvas: Canvas) {
        val cfg = config ?: return
        val overloaded = isOverloaded()
        if (!overloaded && !isEditMode) return

        val w = width.toFloat()
        val h = height.toFloat()
        val cx = w / 2f
        val cy = h / 2f
        val size = min(w, h) * 0.86f
        val left = cx - size / 2f
        val top = cy - size / 2f

        val activeColor = cfg.secondaryColor // По умолчанию ярко-красный 0xFFE53935
        val fillColor = if (overloaded) activeColor else 0x554A4A4A

        // Дужка-ручка сверху гири
        paint.style = Paint.Style.STROKE
        paint.color = fillColor
        paint.strokeWidth = size * 0.11f
        val hw = size * 0.36f
        val hh = size * 0.24f
        handleRect.set(cx - hw / 2f, top + size * 0.06f, cx + hw / 2f, top + size * 0.06f + hh)
        canvas.drawArc(handleRect, 180f, 180f, false, paint)

        // Трапециевидное тело гирьки со скруглённым дном
        paint.style = Paint.Style.FILL
        paint.color = fillColor
        val bodyTop = top + size * 0.24f
        val bodyBot = top + size * 0.94f
        val topHalfW = size * 0.28f
        val botHalfW = size * 0.44f
        val r = size * 0.08f

        weightPath.reset()
        weightPath.moveTo(cx - topHalfW, bodyTop)
        weightPath.lineTo(cx + topHalfW, bodyTop)
        weightPath.lineTo(cx + botHalfW, bodyBot - r)
        weightPath.quadTo(cx + botHalfW, bodyBot, cx + botHalfW - r, bodyBot)
        weightPath.lineTo(cx - botHalfW + r, bodyBot)
        weightPath.quadTo(cx - botHalfW, bodyBot, cx - botHalfW, bodyBot - r)
        weightPath.close()
        canvas.drawPath(weightPath, paint)

        // Белая надпись Kg внутри гирьки
        textPaint.textAlign = Paint.Align.CENTER
        textPaint.color = if (overloaded) 0xFFFFFFFF.toInt() else 0xAAFFFFFF.toInt()
        textPaint.textSize = size * 0.30f
        textPaint.isFakeBoldText = true
        val fm = textPaint.fontMetrics
        val textCy = (bodyTop + bodyBot) * 0.52f
        canvas.drawText("Kg", cx, textCy - (fm.ascent + fm.descent) / 2f, textPaint)
    }
}
