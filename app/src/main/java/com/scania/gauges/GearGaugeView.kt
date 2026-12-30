package com.scania.gauges

import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.util.AttributeSet
import android.view.View
import kotlin.math.min

class GearGaugeView @JvmOverloads constructor(
    context: Context, attrs: AttributeSet? = null
) : View(context, attrs) {

    companion object {
        private val GREEN = 0xFF7CFF00.toInt()
    }

    var config: GaugeConfig? = null
    var selectedValue: Float? = null
    var currentValue: Float? = null

    private val paint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val textPaint = Paint(Paint.ANTI_ALIAS_FLAG)

    private data class Cell(val label: String, val rawCode: Int)

    // В Scania Opticruise (PGN 18F00503, raw - 125):
    // 14..3 = 12..1 (прямые передачи), 2 = CH, 1 = CL, 0 = N, -1 = R1, -2 = R2
    private val cells = listOf(
        Cell("12", 14), Cell("11", 13), Cell("10", 12), Cell("9", 11),
        Cell("8", 10),  Cell("7", 9),   Cell("6", 8),   Cell("5", 7),
        Cell("4", 6),   Cell("3", 5),   Cell("2", 4),   Cell("1", 3),
        Cell("CH", 2),  Cell("CL", 1),  Cell("N", 0),
        Cell("R1", -1), Cell("R2", -2)
    )

    override fun onDraw(canvas: Canvas) {
        val w = width.toFloat()
        val h = height.toFloat()
        val cx = w / 2f
        val cfg = config

        drawPanel(canvas, w, h)

        val padX = w * 0.10f
        val padY = h * 0.015f
        val top = padY
        val bottom = h - padY
        val cellH = (bottom - top) / cells.size
        val cellLeft = padX
        val cellW = w - padX * 2f

        val flipV = cfg?.flipV == true
        val order = if (flipV) cells.reversed() else cells

        val sel = selectedValue?.let { kotlin.math.round(it).toInt() }
        val cur = currentValue?.let { kotlin.math.round(it).toInt() }

        order.forEachIndexed { idx, cell ->
            val rowTop = top + cellH * idx
            val rowBottom = rowTop + cellH
            val cellTop = rowTop + 1.5f
            val cellBottom = rowBottom - 1.5f

            val textColor = when {
                cell.rawCode < 0 -> 0xFFFFD600.toInt()
                cell.rawCode == 0 -> 0xFF9E9E9E.toInt()
                cell.rawCode == 1 || cell.rawCode == 2 -> 0xFF3BC9DB.toInt()
                else -> 0xFFFFFFFF.toInt()
            }

            val isCurrent = cur != null && cur == cell.rawCode
            val isSelected = sel != null && sel == cell.rawCode

            if (isCurrent) {
                paint.style = Paint.Style.STROKE
                paint.color = GREEN
                paint.strokeWidth = 4.5f
                canvas.drawRect(cellLeft, cellTop, cellLeft + cellW, cellBottom, paint)
            }
            if (isSelected && !isCurrent) {
                paint.style = Paint.Style.STROKE
                paint.color = 0xFFFFFFFF.toInt()
                paint.strokeWidth = 4.5f
                canvas.drawRect(cellLeft, cellTop, cellLeft + cellW, cellBottom, paint)
            }

            textPaint.textAlign = Paint.Align.CENTER
            textPaint.color = textColor
            textPaint.textSize = cellH * 0.62f
            textPaint.isFakeBoldText = isCurrent
            val fm = textPaint.fontMetrics
            val baseline = rowTop + cellH / 2f - (fm.ascent + fm.descent) / 2f
            canvas.drawText(cell.label, cx, baseline, textPaint)
        }
    }

    private fun drawPanel(canvas: Canvas, w: Float, h: Float) {
        val r = min(w, h) * 0.06f
        paint.style = Paint.Style.FILL
        paint.color = 0xFF141414.toInt()
        canvas.drawRoundRect(0f, 0f, w, h, r, r, paint)
        paint.style = Paint.Style.STROKE
        paint.color = 0xFF2A2A2A.toInt()
        paint.strokeWidth = 2f
        canvas.drawRoundRect(0f, 0f, w, h, r, r, paint)
    }
}
