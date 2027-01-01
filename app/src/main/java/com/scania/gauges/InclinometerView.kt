package com.scania.gauges

import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.util.AttributeSet
import android.view.View
import java.util.Locale
import kotlin.math.abs
import kotlin.math.min

class InclinometerView @JvmOverloads constructor(
    context: Context, attrs: AttributeSet? = null
) : View(context, attrs) {

    var config: GaugeConfig? = null
    var gradeDeg: Float? = null
    var gradePct: Float? = null
    var altitudeM: Float? = null

    private var smoothedDeg = 0f
    private var smoothedPct = 0f

    private val paint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val textPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val truckPath = Path()
    private val wheelRect = RectF()

    override fun onDraw(canvas: Canvas) {
        val cfg = config ?: return
        val w = width.toFloat()
        val h = height.toFloat()
        val cx = w / 2f

        if (!cfg.transparentBg) {
            paint.style = Paint.Style.FILL
            paint.color = 0xFF141414.toInt()
            canvas.drawRoundRect(0f, 0f, w, h, 16f, 16f, paint)
            paint.style = Paint.Style.STROKE
            paint.color = 0xFF2A2A2A.toInt()
            paint.strokeWidth = 2f
            canvas.drawRoundRect(0f, 0f, w, h, 16f, 16f, paint)
        }

        val rawDeg = gradeDeg ?: 0f
        val rawPct = gradePct ?: 0f
        smoothedDeg += (rawDeg - smoothedDeg) * 0.35f
        smoothedPct += (rawPct - smoothedPct) * 0.35f

        val isLevel = abs(smoothedDeg) < 0.35f
        val isSteep = cfg.inclineAlarmDeg > 0f && abs(smoothedDeg) >= cfg.inclineAlarmDeg

        val circleColor = if (isSteep) cfg.inclineAlarmColor else cfg.inclineCircleColor
        val truckColor = cfg.inclineTruckColor
        val horizonColor = cfg.inclineHorizonColor
        val angleTextColor = cfg.inclineTextColor
        val altTextColor = cfg.accentColor

        // Область круга (верхние 68% высоты)
        val circleAreaH = h * 0.68f
        val cy = circleAreaH * 0.52f
        val r = min(w * 0.34f, circleAreaH * 0.44f)

        // 1. Тонкая линия горизонта за пределами круга (как в видоискателе камеры)
        val horizPad = w * 0.06f
        val gap = r * 0.14f
        paint.style = Paint.Style.STROKE
        paint.color = horizonColor
        paint.strokeWidth = maxOf(1.8f, r * 0.032f)
        paint.strokeCap = Paint.Cap.ROUND
        if (cx - r - gap > horizPad) {
            canvas.drawLine(horizPad, cy, cx - r - gap, cy, paint)
            canvas.drawLine(cx + r + gap, cy, w - horizPad, cy, paint)
        }

        // 2. Светло-серый (или красный при превышении угла) круг
        paint.style = Paint.Style.FILL
        paint.color = circleColor
        canvas.drawCircle(cx, cy, r, paint)

        // 3. Внутри круга: поворачиваем на угол уклона (подъем +° -> нос влево/вверх, спуск -° -> нос вниз)
        val save = canvas.save()
        // Грузовик смотрит влево (как на дорожном знаке 1.13/1.14):
        // при подъеме (+deg) левая часть (нос) поднимается вверх -> поворот по часовой (+smoothedDeg)
        canvas.rotate(smoothedDeg, cx, cy)

        // Линия дороги внутри круга: на горизонтали совпадает с горизонтом и становится белой, на уклоне — черная
        val roadY = cy + r * 0.26f
        paint.style = Paint.Style.STROKE
        paint.color = if (isLevel) horizonColor else truckColor
        paint.strokeWidth = maxOf(2.5f, r * 0.055f)
        canvas.drawLine(cx - r * 0.86f, roadY, cx + r * 0.86f, roadY, paint)

        // Классический силуэт грузовика сбоку на линии дороги (как на дорожном знаке)
        drawRoadSignTruck(canvas, cx, roadY, r, truckColor, circleColor)

        canvas.restoreToCount(save)

        // 4. Две строки подписи снизу: строка 1 — градусы и проценты, строка 2 — высота в метрах
        val line1Y = circleAreaH + (h - circleAreaH) * 0.36f
        val line2Y = circleAreaH + (h - circleAreaH) * 0.82f

        val degStr = String.format(Locale.US, "%+.1f°", smoothedDeg)
        val pctStr = String.format(Locale.US, "%+.1f%%", smoothedPct)
        textPaint.textAlign = Paint.Align.CENTER
        textPaint.color = angleTextColor
        textPaint.textSize = (h - circleAreaH) * 0.34f
        textPaint.isFakeBoldText = true
        canvas.drawText("$degStr   $pctStr", cx, line1Y, textPaint)

        val altStr = altitudeM?.let { String.format(Locale.US, "%.0f м", it) } ?: "— м"
        textPaint.color = altTextColor
        textPaint.textSize = (h - circleAreaH) * 0.36f
        textPaint.isFakeBoldText = true
        canvas.drawText(altStr, cx, line2Y, textPaint)
    }

    /** Классический пиктограммный грузовик сбоку (смотрит влево, стоит колесами на roadY) */
    private fun drawRoadSignTruck(canvas: Canvas, cx: Float, roadY: Float, r: Float, fillColor: Int, cutoutColor: Int) {
        val tw = r * 1.24f
        val left = cx - tw / 2f
        val right = cx + tw / 2f
        val wheelR = tw * 0.095f
        val chassisY = roadY - wheelR * 1.15f
        val topY = roadY - tw * 0.44f

        paint.style = Paint.Style.FILL
        paint.color = fillColor

        // Кузов / фургон (правая часть)
        val boxLeft = left + tw * 0.34f
        val boxRight = right
        canvas.drawRect(boxLeft, topY, boxRight, chassisY, paint)

        // Кабина (левая часть со скошенным лобовым стеклом)
        val cabLeft = left
        val cabRight = boxLeft - tw * 0.03f
        val hoodY = topY + (chassisY - topY) * 0.44f
        truckPath.reset()
        truckPath.moveTo(cabLeft, chassisY)
        truckPath.lineTo(cabLeft, hoodY)
        truckPath.lineTo(cabLeft + (cabRight - cabLeft) * 0.34f, topY + (chassisY - topY) * 0.08f)
        truckPath.lineTo(cabRight, topY + (chassisY - topY) * 0.08f)
        truckPath.lineTo(cabRight, chassisY)
        truckPath.close()
        canvas.drawPath(truckPath, paint)

        // Окошко кабины (вырез цветом круга)
        paint.color = cutoutColor
        val winPath = Path().apply {
            moveTo(cabLeft + (cabRight - cabLeft) * 0.14f, hoodY - (chassisY - topY) * 0.04f)
            lineTo(cabLeft + (cabRight - cabLeft) * 0.38f, topY + (chassisY - topY) * 0.16f)
            lineTo(cabRight - (cabRight - cabLeft) * 0.14f, topY + (chassisY - topY) * 0.16f)
            lineTo(cabRight - (cabRight - cabLeft) * 0.14f, hoodY - (chassisY - topY) * 0.04f)
            close()
        }
        canvas.drawPath(winPath, paint)

        // Два колеса на линии дороги
        val w1x = left + tw * 0.22f
        val w2x = right - tw * 0.22f
        paint.color = fillColor
        canvas.drawCircle(w1x, roadY - wheelR, wheelR, paint)
        canvas.drawCircle(w2x, roadY - wheelR, wheelR, paint)
        paint.color = cutoutColor
        canvas.drawCircle(w1x, roadY - wheelR, wheelR * 0.42f, paint)
        canvas.drawCircle(w2x, roadY - wheelR, wheelR * 0.42f, paint)
    }
}
