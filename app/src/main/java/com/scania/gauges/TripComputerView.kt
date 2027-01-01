package com.scania.gauges

import android.app.AlertDialog
import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.RectF
import android.util.AttributeSet
import android.view.MotionEvent
import android.view.View
import java.util.Locale

class TripComputerView @JvmOverloads constructor(
    context: Context, attrs: AttributeSet? = null
) : View(context, attrs) {

    companion object {
        private val WHITE = 0xFFFFFFFF.toInt()
        private val DIM = 0xFF9E9E9E.toInt()
    }

    var config: GaugeConfig? = null
    var tripData: TripComputerStore.TripData? = null
    var onResetRequested: ((String) -> Unit)? = null

    private val paint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val textPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val resetBtnRect = RectF()

    override fun onDraw(canvas: Canvas) {
        val cfg = config ?: return
        val accent = cfg.accentColor
        val resetColor = cfg.secondaryColor
        val td = tripData ?: TripComputerStore.TripData()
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
        val headerH = (h * 0.16f).coerceIn(28f, 56f)

        textPaint.textAlign = Paint.Align.LEFT
        textPaint.color = WHITE
        textPaint.textSize = headerH * 0.56f
        textPaint.isFakeBoldText = true
        canvas.drawText(cfg.title.ifEmpty { "Трип" }, padX, headerH * 0.72f, textPaint)

        val btnW = (w * 0.24f).coerceIn(72f, 150f)
        val btnH = headerH * 0.72f
        resetBtnRect.set(w - padX - btnW, headerH * 0.15f, w - padX, headerH * 0.15f + btnH)
        paint.style = Paint.Style.FILL
        paint.color = 0xFF2B1818.toInt()
        canvas.drawRoundRect(resetBtnRect, 8f, 8f, paint)
        paint.style = Paint.Style.STROKE
        paint.color = resetColor
        paint.strokeWidth = 1.5f
        canvas.drawRoundRect(resetBtnRect, 8f, 8f, paint)

        textPaint.textAlign = Paint.Align.CENTER
        textPaint.color = resetColor
        textPaint.textSize = btnH * 0.48f
        val fmBtn = textPaint.fontMetrics
        canvas.drawText("СБРОС", resetBtnRect.centerX(),
            resetBtnRect.centerY() - (fmBtn.ascent + fmBtn.descent) / 2f, textPaint)

        val mask = cfg.tripFieldsMask
        val rows = ArrayList<Pair<String, String>>(8)
        if ((mask and (1 shl 0)) != 0) rows.add("Путь:" to String.format(Locale.US, "%.2f км", td.distanceKm))
        if ((mask and (1 shl 1)) != 0) rows.add("Топливо:" to String.format(Locale.US, "%.1f л", td.fuelUsedL))
        if ((mask and (1 shl 7)) != 0) rows.add("Ср. расход:" to String.format(Locale.US, "%.1f л/100", td.avgFuelL100Km()))
        if ((mask and (1 shl 2)) != 0) rows.add("Ср. скор. (общ):" to String.format(Locale.US, "%.1f км/ч", td.avgSpeedAllKmh()))
        if ((mask and (1 shl 3)) != 0) rows.add("Ср. скор. (движ):" to String.format(Locale.US, "%.1f км/ч", td.avgSpeedMovingKmh()))
        if ((mask and (1 shl 4)) != 0) rows.add("Топливо ХХ:" to String.format(Locale.US, "%.1f л", td.idleFuelUsedL))
        if ((mask and (1 shl 5)) != 0) rows.add("Движ / ХХ:" to "${fmtHm(td.driveTimeSec)} / ${fmtHm(td.idleTimeSec)}")
        if ((mask and (1 shl 6)) != 0) rows.add("Сброс:" to td.resetTimestamp.ifEmpty { "—" })

        if (rows.isEmpty()) return
        val bodyTop = headerH + h * 0.02f
        val availH = (h - bodyTop - h * 0.03f).coerceAtLeast(20f)
        val rowH = availH / rows.size
        val availW = w - padX * 2f

        for (i in rows.indices) {
            val cy = bodyTop + rowH * (i + 0.5f)
            var fontSize = rowH * 0.66f
            textPaint.textSize = fontSize
            textPaint.isFakeBoldText = true
            val combinedW = textPaint.measureText(rows[i].first + "  " + rows[i].second)
            if (combinedW > availW && combinedW > 0f) {
                fontSize *= (availW / combinedW)
            }

            textPaint.textSize = fontSize
            val fm = textPaint.fontMetrics
val baseY = cy - (fm.ascent + fm.descent) / 2f
textPaint.textAlign = Paint.Align.LEFT
textPaint.color = DIM
textPaint.isFakeBoldText = false
canvas.drawText(rows[i].first, padX, baseY, textPaint)
textPaint.textAlign = Paint.Align.RIGHT
textPaint.color = if (rows[i].first.startsWith("Сброс")) WHITE else accent
textPaint.isFakeBoldText = true
canvas.drawText(rows[i].second, w - padX, baseY, textPaint)
}
}
private fun fmtHm(sec: Double): String {
val totalMin = (sec / 60.0).toInt()
val h = totalMin / 60
val m = totalMin % 60
return String.format(Locale.US, "%02d:%02d", h, m)
}
override fun onTouchEvent(event: MotionEvent): Boolean {
val cfg = config ?: return false
if (event.actionMasked == MotionEvent.ACTION_DOWN) {
if (resetBtnRect.contains(event.x, event.y)) return true
} else if (event.actionMasked == MotionEvent.ACTION_UP) {
if (resetBtnRect.contains(event.x, event.y)) {
                    if (cfg.tripConfirmReset) {
                        val dlg = AlertDialog.Builder(context, android.R.style.Theme_Material_Dialog_Alert)
                            .setTitle("Сбросить счётчик?")
                            .setMessage("Обнулить показания «${cfg.title.ifEmpty { "Трип" }}»?")
                            .setPositiveButton("Сбросить") { _, _ -> onResetRequested?.invoke(cfg.id) }
                            .setNegativeButton("Отмена", null)
                            .create()
                        if (context !is android.app.Activity) {
                            dlg.window?.setType(
                                if (android.os.Build.VERSION.SDK_INT >= 26)
                                    android.view.WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY
                                else @Suppress("DEPRECATION") android.view.WindowManager.LayoutParams.TYPE_PHONE
                            )
                        }
                        dlg.show()
                    } else {
                        onResetRequested?.invoke(cfg.id)
                    }

return true
}
}
return false
}
}