package com.scania.gauges

import android.app.AlertDialog
import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.os.Build
import android.util.AttributeSet
import android.view.MotionEvent
import android.view.View
import android.view.WindowManager
import android.widget.CheckBox
import android.widget.LinearLayout
import java.util.Locale
import kotlin.math.abs

class FuelAccountingView @JvmOverloads constructor(
    context: Context, attrs: AttributeSet? = null
) : View(context, attrs) {

    var config: GaugeConfig? = null
    var account: FuelAccountingStore.TripAccount? = null
    var onDataChanged: (() -> Unit)? = null

    private val paint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val textPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val canPath = Path()
    private val btnPointRect = RectF()
    private val btnResetRect = RectF()

    override fun onDraw(canvas: Canvas) {
        val cfg = config ?: return
        val acc = account ?: FuelAccountingStore.TripAccount()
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
        val topH = h * 0.18f

        // Верхняя строка: заголовок и номер отрезка / вес
        textPaint.textAlign = Paint.Align.LEFT
        textPaint.color = 0xFFFFFFFF.toInt()
        textPaint.textSize = topH * 0.62f
        textPaint.isFakeBoldText = true
        canvas.drawText(cfg.title.ifEmpty { "Топливо (учет)" }, padX, topH * 0.80f, textPaint)

        textPaint.textAlign = Paint.Align.RIGHT
        textPaint.color = 0xFF9E9E9E.toInt()
        textPaint.textSize = topH * 0.52f
        textPaint.isFakeBoldText = false
        val segInfo = String.format(Locale.US, "Отр.%d (%.1fт)", acc.segmentCount, acc.curCargoTons)
        canvas.drawText(segInfo, w - padX, topH * 0.80f, textPaint)

        // Центральная область: крупная разница (норма - факт) + канистра тренда справа
        val midTop = topH + h * 0.04f
        val midH = h * 0.44f
        val midCy = midTop + midH * 0.52f

        val bal = acc.balanceLiters(cfg)
        val balColor = when {
            bal >= 0.0 -> 0xFF7CFF00.toInt()     // Зеленый: экономия (+)
            bal > -100.0 -> 0xFFFFA000.toInt()   // Янтарный: перерасход до 100 л
            else -> 0xFFFF2A2A.toInt()           // Красный: перерасход > 100 л
        }

        val canSize = minOf(midH * 0.85f, w * 0.22f)
        val canLeft = w - padX - canSize
        val canTop = midCy - canSize / 2f
        drawKraftstoffCan(canvas, canLeft, canTop, canSize, acc.currentTrendPositive)

        val balStr = String.format(Locale.US, "%+.1f л", bal)
        val maxTextW = (canLeft - padX - w * 0.03f).coerceAtLeast(40f)
        var balTextSize = midH * 0.64f
        textPaint.textSize = balTextSize
        textPaint.isFakeBoldText = true
        val measured = textPaint.measureText(balStr)
        if (measured > maxTextW && measured > 0f) {
            balTextSize *= (maxTextW / measured)
        }
        textPaint.textAlign = Paint.Align.LEFT
        textPaint.color = balColor
        textPaint.textSize = balTextSize
        val fm = textPaint.fontMetrics
        canvas.drawText(balStr, padX, midCy - (fm.ascent + fm.descent) / 2f, textPaint)

        // Нижняя строка: две кнопки "+ Точка" и "Сброс"
        val btnTop = h * 0.68f
        val btnBot = h - h * 0.06f
        val btnGap = w * 0.04f
        val btnW = (w - padX * 2f - btnGap) / 2f

        btnPointRect.set(padX, btnTop, padX + btnW, btnBot)
        btnResetRect.set(padX + btnW + btnGap, btnTop, w - padX, btnBot)

        drawActionButton(canvas, btnPointRect, "+ ТОЧКА", 0xFF102818.toInt(), 0xFF7CFF00.toInt())
        drawActionButton(canvas, btnResetRect, "СБРОС", 0xFF2B1818.toInt(), 0xFFE53935.toInt())
    }

    private fun drawActionButton(canvas: Canvas, rect: RectF, label: String, bg: Int, fg: Int) {
        paint.style = Paint.Style.FILL
        paint.color = bg
        canvas.drawRoundRect(rect, 8f, 8f, paint)
        paint.style = Paint.Style.STROKE
        paint.color = fg
        paint.strokeWidth = 1.6f
        canvas.drawRoundRect(rect, 8f, 8f, paint)

        textPaint.textAlign = Paint.Align.CENTER
        textPaint.color = fg
        textPaint.textSize = rect.height() * 0.44f
        textPaint.isFakeBoldText = true
        val fm = textPaint.fontMetrics
        canvas.drawText(label, rect.centerX(), rect.centerY() - (fm.ascent + fm.descent) / 2f, textPaint)
    }

    /** Стилизованная канистра Kraftstoff с зеленым '+' или красным '-' внутри */
    private fun drawKraftstoffCan(canvas: Canvas, left: Float, top: Float, size: Float, positiveTrend: Boolean) {
        val trendColor = if (positiveTrend) 0xFF7CFF00.toInt() else 0xFFFF2A2A.toInt()
        val bodyL = left + size * 0.14f
        val bodyR = left + size * 0.86f
        val bodyT = top + size * 0.22f
        val bodyB = top + size * 0.94f

        // Корпус канистры со скошенным правым верхним углом под горловину
        canPath.reset()
        canPath.moveTo(bodyL, bodyT)
        canPath.lineTo(bodyR - size * 0.22f, bodyT)
        canPath.lineTo(bodyR, bodyT + size * 0.18f)
        canPath.lineTo(bodyR, bodyB)
        canPath.lineTo(bodyL, bodyB)
        canPath.close()

        paint.style = Paint.Style.FILL
        paint.color = 0xFF252A32.toInt()
        canvas.drawPath(canPath, paint)

        paint.style = Paint.Style.STROKE
        paint.color = trendColor
        paint.strokeWidth = maxOf(2f, size * 0.045f)
        canvas.drawPath(canPath, paint)

        // Ручка сверху слева и пробка справа
        canvas.drawLine(bodyL + size * 0.08f, bodyT - size * 0.10f, bodyR - size * 0.30f, bodyT - size * 0.10f, paint)
        canvas.drawLine(bodyL + size * 0.08f, bodyT - size * 0.10f, bodyL + size * 0.08f, bodyT, paint)
        canvas.drawLine(bodyR - size * 0.14f, bodyT + size * 0.05f, bodyR - size * 0.05f, bodyT - size * 0.05f, paint)

        // Знак '+' (зеленый) или '-' (красный) в центре канистры
        val cx = (bodyL + bodyR) / 2f
        val cy = (bodyT + bodyB) * 0.54f
        val arm = size * 0.16f
        paint.strokeWidth = maxOf(2.8f, size * 0.07f)
        paint.strokeCap = Paint.Cap.ROUND
        canvas.drawLine(cx - arm, cy, cx + arm, cy, paint)
        if (positiveTrend) {
            canvas.drawLine(cx, cy - arm, cx, cy + arm, paint)
        }
    }

    override fun onTouchEvent(event: MotionEvent): Boolean {
        if (event.actionMasked == MotionEvent.ACTION_DOWN) {
            if (btnPointRect.contains(event.x, event.y) || btnResetRect.contains(event.x, event.y)) return true
        } else if (event.actionMasked == MotionEvent.ACTION_UP) {
            if (btnPointRect.contains(event.x, event.y)) {
                openCheckpointDialog(context, config ?: return true) { onDataChanged?.invoke() }
                return true
            }
            if (btnResetRect.contains(event.x, event.y)) {
                openResetDialog(context, config ?: return true) { onDataChanged?.invoke() }
                return true
            }
        }
        return false
    }

    companion object {
        fun openCheckpointDialog(ctx: Context, cfg: GaugeConfig, onDone: () -> Unit) {
            val app = ctx.applicationContext as App
            val acc = app.fuelAccStore.getAccount(cfg.id)

            val box = LinearLayout(ctx).apply {
                orientation = LinearLayout.VERTICAL
                setPadding(36, 20, 36, 20)
                setBackgroundColor(0xFF1A1D24.toInt())
            }
            box.addView(Ui.text(ctx, "Вес груза на новом отрезке (тонн, 0 = пустой):", 13f, Ui.TEXT_DIM))
            val etCargo = Ui.editNumber(ctx, String.format(Locale.US, "%.1f", acc.curCargoTons))
            box.addView(etCargo)

            val autoWinter = cfg.accWinterCountryEnabled && FuelAccountingStore.TripAccount.isDateInRange(cfg.accWinterRange)
            val cbWinter = CheckBox(ctx).apply {
                text = "Применять зимний коэффициент (+${String.format(Locale.US, "%.0f", cfg.accWinterCoeff * 100)}%)"
                isChecked = autoWinter
                isEnabled = cfg.accWinterCountryEnabled
                setTextColor(Ui.TEXT)
            }
            box.addView(cbWinter)

            val autoHeater = cfg.accHeaterEnabled && FuelAccountingStore.TripAccount.isDateInRange(cfg.accHeaterRange)
            val cbHeater = CheckBox(ctx).apply {
                text = "Учитывать отопитель кабины (${cfg.accHeaterLPerNight} л/сутки)"
                isChecked = autoHeater
                isEnabled = cfg.accHeaterEnabled
                setTextColor(Ui.TEXT)
            }
            box.addView(cbHeater)

            val dlg = AlertDialog.Builder(ctx, android.R.style.Theme_Material_Dialog_Alert)
                .setTitle("Новый отрезок рейса (+ Точка)")
                .setView(box)
                .setPositiveButton("Начать отрезок") { _, _ ->
                    val wTons = etCargo.text.toString().replace(",", ".").toFloatOrNull() ?: 0f
                    app.fuelAccStore.addCheckpoint(cfg.id, cfg, wTons, cbWinter.isChecked, cbHeater.isChecked)
                    onDone()
                }
                .setNegativeButton("Отмена", null)
                .create()
            attachOverlayTypeIfNeeded(ctx, dlg)
            dlg.show()
        }

        fun openResetDialog(ctx: Context, cfg: GaugeConfig, onDone: () -> Unit) {
            val app = ctx.applicationContext as App
	val dlg = AlertDialog.Builder(ctx, android.R.style.Theme_Material_Dialog_Alert)
	   .setTitle("Сбросить рейс?")
	   .setMessage("Обнулить все отрезки и начать новый учет топлива?")
           .setPositiveButton("Сбросить") { _, _ ->
	app.fuelAccStore.resetTrip(cfg.id, cfg)
            onDone()
	}
	.setNegativeButton("Отмена", null)
	.create()
	attachOverlayTypeIfNeeded(ctx, dlg)
	dlg.show()
	}
	private fun attachOverlayTypeIfNeeded(ctx: Context, dlg: AlertDialog) {
	if (ctx !is android.app.Activity) {
	dlg.window?.setType(
	if (Build.VERSION.SDK_INT >= 26) WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY
	else @Suppress("DEPRECATION") WindowManager.LayoutParams.TYPE_PHONE
	)
	}
     }
   }
}