package com.scania.gauges

import android.content.Context
import android.content.Intent
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Path
import android.graphics.PixelFormat
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.provider.Settings
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.WindowManager
import java.util.concurrent.ConcurrentHashMap
import kotlin.math.abs

class OverlayWidgetManager(private val ctx: Context) {

    private val app: App get() = ctx.applicationContext as App
    private val wm = ctx.getSystemService(Context.WINDOW_SERVICE) as WindowManager
    private val handler = Handler(Looper.getMainLooper())
    private val windows = ConcurrentHashMap<String, Triple<View, WindowManager.LayoutParams, String>>()

    private var eyeView: View? = null
    private var eyeParams: WindowManager.LayoutParams? = null
    private var nightCurtainView: View? = null
    @Volatile private var nightWakeUntilMs: Long = 0L

    @Volatile private var mainScreenVisible = false
    // 0 = рабочий режим (перегруз только при срабатывании)
    // 1 = показать все виджеты (включая неактивный перегруз для редактирования/удаления)
    // 2 = скрыть все виджеты
    @Volatile private var eyeMode = 0
    @Volatile private var keyboardVisible = false

    fun setAppScreenVisible(visible: Boolean) {
        mainScreenVisible = visible
        updateVisibility()
    }

    fun checkKeyboardState() {
        val kbNow = try {
            val imm = ctx.getSystemService(Context.INPUT_METHOD_SERVICE) as android.view.inputmethod.InputMethodManager
            val m = imm.javaClass.getMethod("getInputMethodWindowVisibleHeight")
            val h = (m.invoke(imm) as? Int) ?: 0
            h > 100
        } catch (_: Exception) {
            false
        }
        if (kbNow != keyboardVisible) {
            keyboardVisible = kbNow
            updateVisibility()
        }
    }

    private fun updateVisibility() {
        handler.post {
            val showEye = !mainScreenVisible && app.settings.eyeWidgetEnabled
            eyeView?.visibility = if (showEye) View.VISIBLE else View.GONE

            val hideAll = mainScreenVisible || (eyeMode == 2) || keyboardVisible
            for ((_, pair) in windows) {
                if (hideAll) {
                    pair.first.visibility = View.GONE
                } else if (pair.first is OverweightView) {
                    val ow = pair.first as OverweightView
                    ow.isEditMode = (eyeMode == 1)
                    pair.first.visibility = if (eyeMode == 1 || ow.isOverloaded()) View.VISIBLE else View.GONE
                    ow.invalidate()
                } else {
                    pair.first.visibility = View.VISIBLE
                }
            }
        }
    }

    fun setNightBlackoutActive(active: Boolean) {
        handler.post {
            val now = System.currentTimeMillis()
            val shouldShow = active && (now >= nightWakeUntilMs) && canDrawOverlays()

            if (shouldShow && nightCurtainView == null) {
                val curtain = View(ctx).apply {
                    setBackgroundColor(0xFF000000.toInt())
                    isClickable = true
                    setOnTouchListener { v, event ->
                        if (event.action == MotionEvent.ACTION_DOWN) {
                            nightWakeUntilMs = System.currentTimeMillis() + 15_000L
                            try { wm.removeView(v) } catch (_: Exception) {}
                            nightCurtainView = null
                            app.brightness.setBrightnessRaw(app.settings.minBrightnessRaw())
                        }
                        true
                    }
                }
                val lp = WindowManager.LayoutParams(
                    WindowManager.LayoutParams.MATCH_PARENT,
                    WindowManager.LayoutParams.MATCH_PARENT,
                    if (Build.VERSION.SDK_INT >= 26) WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY
                    else @Suppress("DEPRECATION") WindowManager.LayoutParams.TYPE_PHONE,
                    WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                            WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL or
                            WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN or
                            WindowManager.LayoutParams.FLAG_FULLSCREEN,
                    PixelFormat.OPAQUE
                )
                try {
                    wm.addView(curtain, lp)
                    nightCurtainView = curtain
                } catch (_: Exception) {}
            } else if (!shouldShow && nightCurtainView != null) {
                try { wm.removeView(nightCurtainView) } catch (_: Exception) {}
                nightCurtainView = null
            }
        }
    }

    fun isNightWokenTemporarily(): Boolean = System.currentTimeMillis() < nightWakeUntilMs

    fun canDrawOverlays(): Boolean =
        if (Build.VERSION.SDK_INT >= 23) Settings.canDrawOverlays(ctx) else true
    fun syncWidgets() {
        handler.post {
            if (!canDrawOverlays()) {
                removeAll()
                return@post
            }

            syncEyeWidget()

            val enabledList = app.gaugeStore.all().filter { it.isWidget || it.overlayEnabled }
            val enabledIds = enabledList.map { it.id }.toSet()

            val toRemove = windows.keys.filter { it !in enabledIds }
            for (id in toRemove) {
                windows.remove(id)?.let { (v, _) ->
                    try { wm.removeView(v) } catch (_: Exception) {}
                }
            }

            val hideAll = mainScreenVisible || (eyeMode == 2) || keyboardVisible

            for (cfg in enabledList) {
                val existing = windows[cfg.id]
                val wf = if (cfg.widthFactor <= 0f) 1f else cfg.widthFactor
                val hPx = cfg.overlaySizePx.coerceIn(60, 1000)
                val wPx = if (cfg.overlayWidthPx > 0) cfg.overlayWidthPx.coerceIn(60, 1600)
                          else (hPx * wf).toInt().coerceAtLeast(60)

                if (existing != null && existing.third != cfg.gaugeType) {
                    try { wm.removeView(existing.first) } catch (_: Exception) {}
                    windows.remove(cfg.id)
                }

                val current = windows[cfg.id]
                if (current == null) {
                    val v = createGaugeView(cfg)
                    v.alpha = (cfg.overlayAlpha.coerceIn(20, 255) / 255f)
                    v.visibility = if (hideAll) View.GONE else View.VISIBLE
                    val params = WindowManager.LayoutParams(
                        wPx, hPx,
                        if (Build.VERSION.SDK_INT >= 26) WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY
                        else @Suppress("DEPRECATION") WindowManager.LayoutParams.TYPE_PHONE,
                        WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE,
                        PixelFormat.TRANSLUCENT
                    ).apply {
                        gravity = Gravity.TOP or Gravity.START
                        x = cfg.overlayX
                        y = cfg.overlayY
                    }
                    attachWidgetTouchHandler(v, params, cfg.id)
                    try {
                        wm.addView(v, params)
                        windows[cfg.id] = Triple(v, params, cfg.gaugeType)
                    } catch (_: Exception) {}
                } else {
                    val (v, params, _) = current
                    v.alpha = (cfg.overlayAlpha.coerceIn(20, 255) / 255f)
                    if (params.width != wPx || params.height != hPx) {
                        params.width = wPx
                        params.height = hPx
                        try { wm.updateViewLayout(v, params) } catch (_: Exception) {}
                    }
                }
            }
            updateVisibility()
        }
    }

    private fun syncEyeWidget() {
        val enabled = app.settings.eyeWidgetEnabled
        if (!enabled) {
            eyeView?.let { try { wm.removeView(it) } catch (_: Exception) {} }
            eyeView = null
            eyeParams = null
            return
        }
        val showEye = !mainScreenVisible
        if (eyeView == null) {
            val sizePx = (52 * ctx.resources.displayMetrics.density).toInt()
            val v = EyeButtonView(ctx).apply {
                closed = (eyeMode == 2)
                showAllMode = (eyeMode == 1)
                visibility = if (showEye) View.VISIBLE else View.GONE
            }
            val p = WindowManager.LayoutParams(
                sizePx, sizePx,
                if (Build.VERSION.SDK_INT >= 26) WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY
                else @Suppress("DEPRECATION") WindowManager.LayoutParams.TYPE_PHONE,
                WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE,
                PixelFormat.TRANSLUCENT
            ).apply {
                gravity = Gravity.TOP or Gravity.START
                x = app.settings.eyeWidgetX
                y = app.settings.eyeWidgetY
            }
            attachEyeTouchHandler(v, p)
            try {
                wm.addView(v, p)
                eyeView = v
                eyeParams = p
            } catch (_: Exception) {}
        } else {
            eyeView?.visibility = if (showEye) View.VISIBLE else View.GONE
            (eyeView as? EyeButtonView)?.apply {
                closed = (eyeMode == 2)
                showAllMode = (eyeMode == 1)
                invalidate()
            }
        }
    }

    fun refreshValues() {
        checkKeyboardState()
        if (windows.isEmpty() || mainScreenVisible || eyeMode == 2 || keyboardVisible) return
        handler.post {
            for ((id, pair) in windows) {
                val cfg = app.gaugeStore.byId(id) ?: continue
                DashboardView.bindGaugeData(pair.first, cfg, app)
                if (pair.first is OverweightView) {
                    val ow = pair.first as OverweightView
                    ow.isEditMode = (eyeMode == 1)
                    pair.first.visibility = if (eyeMode == 1 || ow.isOverloaded()) View.VISIBLE else View.GONE
                    ow.invalidate()
                }

            }
        }
    }

    fun removeAll() {
        handler.post {
            nightCurtainView?.let { try { wm.removeView(it) } catch (_: Exception) {} }
            nightCurtainView = null
            eyeView?.let { try { wm.removeView(it) } catch (_: Exception) {} }
            eyeView = null
            eyeParams = null
            for ((_, pair) in windows) {
                try { wm.removeView(pair.first) } catch (_: Exception) {}
            }
            windows.clear()
        }
    }

    private fun createGaugeView(cfg: GaugeConfig): View = when (cfg.gaugeType) {
        "accel" -> AccelGaugeView(ctx)
        "steer" -> SteerGaugeView(ctx)
        "gear" -> GearGaugeView(ctx).apply { config = cfg }
        "lamp" -> LampGaugeView(ctx).apply { config = cfg }
        "bar" -> BarGaugeView(ctx)
        "digital" -> DigitalGaugeView(ctx).apply { gaugeId = cfg.id }
        "arc_graph" -> ArcGraphGaugeView(ctx).apply { gaugeId = cfg.id }
        "truck" -> TruckGaugeView(ctx).apply { config = cfg }
        "pneumatic" -> PneumaticGaugeView(ctx).apply { config = cfg }
	"lamp_cluster" -> LampClusterView(ctx).apply { config = cfg }
        "overweight" -> OverweightView(ctx).apply { config = cfg }
	"incline" -> InclinometerView(ctx).apply { config = cfg }
	"fuel_acc" -> FuelAccountingView(ctx).apply {
	    config = cfg
	    onDataChanged = { refreshValues() }
	}

        "trip" -> TripComputerView(ctx).apply {
            config = cfg
            onResetRequested = { id -> app.tripStore.resetTrip(id); refreshValues() }
        }
        else -> GaugeView(ctx).apply { config = cfg }
    }

    private fun attachWidgetTouchHandler(view: View, params: WindowManager.LayoutParams, gaugeId: String) {
        view.setOnTouchListener(object : View.OnTouchListener {
            private var initX = 0; private var initY = 0
            private var downX = 0f; private var downY = 0f
            private var dragging = false
            private var lastTapMs = 0L
            private val longPress = Runnable { dragging = true }
            
            private val singleTapAction = Runnable {
                if (view is TripComputerView) {
                    val cfg = app.gaugeStore.byId(gaugeId)
                    if (cfg != null && cfg.tripConfirmReset) {
                        val dlg = android.app.AlertDialog.Builder(ctx, android.R.style.Theme_Material_Dialog_Alert)
                            .setTitle("Сбросить счётчик?")
                            .setMessage("Обнулить показания «${cfg.title.ifEmpty { "Трип" }}»?")
                            .setPositiveButton("Сбросить") { _, _ ->
                                app.tripStore.resetTrip(gaugeId)
                                refreshValues()
                            }
                            .setNegativeButton("Отмена", null)
                            .create()
                        dlg.window?.setType(
                            if (Build.VERSION.SDK_INT >= 26)
                                WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY
                            else @Suppress("DEPRECATION") WindowManager.LayoutParams.TYPE_PHONE
                        )
                        dlg.show()
                    } else {
                        app.tripStore.resetTrip(gaugeId)
                        refreshValues()
                    }
		} else if (view is FuelAccountingView) {
		    val cfg = app.gaugeStore.byId(gaugeId)
		    if (cfg != null) {
		        val relX = downX - initX
		        if (relX < view.width * 0.55f) {
		            FuelAccountingView.openCheckpointDialog(ctx, cfg) { refreshValues() }
	        } else {
	            FuelAccountingView.openResetDialog(ctx, cfg) { refreshValues() }
	        }
		}

                } else {
                    val intent = Intent(ctx, MainActivity::class.java).apply {
                        addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP)
                    }
                    ctx.startActivity(intent)
                }
            }


            override fun onTouch(v: View, e: MotionEvent): Boolean {
                when (e.actionMasked) {
                    MotionEvent.ACTION_DOWN -> {
                        initX = params.x; initY = params.y
                        downX = e.rawX; downY = e.rawY
                        dragging = false
                        handler.postDelayed(longPress, 450)
                        return true
                    }
                    MotionEvent.ACTION_MOVE -> {
                        val dx = e.rawX - downX
                        val dy = e.rawY - downY
                        if (dragging) {
                            params.x = initX + dx.toInt()
                            params.y = initY + dy.toInt()
                            try { wm.updateViewLayout(v, params) } catch (_: Exception) {}
                        } else if (abs(dx) > 18 || abs(dy) > 18) {
                            handler.removeCallbacks(longPress)
                        }
                        return true
                    }
                    MotionEvent.ACTION_UP -> {
                        handler.removeCallbacks(longPress)
                        if (dragging) {
                            app.gaugeStore.byId(gaugeId)?.let { cfg ->
                                cfg.overlayX = params.x
                                cfg.overlayY = params.y
                                app.gaugeStore.upsert(cfg)
                                app.gaugeStore.save()
                            }
                        } else {
                            val now = System.currentTimeMillis()
                            if (now - lastTapMs < 320L) {
                                handler.removeCallbacks(singleTapAction)
                                lastTapMs = 0L
                                app.gaugeStore.byId(gaugeId)?.let { cfg ->
                                    GaugeEditorDialog.show(ctx, cfg, fromOverlay = true) { syncWidgets() }
                                }
                            } else {
                                lastTapMs = now
handler.postDelayed(singleTapAction, 330L)
}
}
dragging = false
return true
}
MotionEvent.ACTION_CANCEL -> {
handler.removeCallbacks(longPress)
dragging = false
return true
}
}
return false
}
})
}

private fun attachEyeTouchHandler(view: EyeButtonView, params: WindowManager.LayoutParams) {
view.setOnTouchListener(object : View.OnTouchListener {
private var initX = 0; private var initY = 0
private var downX = 0f; private var downY = 0f
private var dragging = false
private val longPress = Runnable { dragging = true }
override fun onTouch(v: View, e: MotionEvent): Boolean {
when (e.actionMasked) {
MotionEvent.ACTION_DOWN -> {
initX = params.x; initY = params.y
downX = e.rawX; downY = e.rawY
dragging = false
handler.postDelayed(longPress, 400)
return true
}
MotionEvent.ACTION_MOVE -> {
val dx = e.rawX - downX
val dy = e.rawY - downY
if (dragging) {
params.x = initX + dx.toInt()
params.y = initY + dy.toInt()
try { wm.updateViewLayout(v, params) } catch (_: Exception) {}
} else if (abs(dx) > 16 || abs(dy) > 16) {
handler.removeCallbacks(longPress)
}
return true
}
MotionEvent.ACTION_UP -> {
handler.removeCallbacks(longPress)
if (dragging) {
app.settings.eyeWidgetX = params.x
app.settings.eyeWidgetY = params.y
} else {
eyeMode = (eyeMode + 1) % 3
view.closed = (eyeMode == 2)
view.showAllMode = (eyeMode == 1)
view.invalidate()
updateVisibility()
}
dragging = false
return true
}
MotionEvent.ACTION_CANCEL -> {
handler.removeCallbacks(longPress)
dragging = false
return true
}
}
return false
}
})
}
private class EyeButtonView(ctx: Context) : View(ctx) {
var closed = false
var showAllMode = false
private val paint = Paint(Paint.ANTI_ALIAS_FLAG)
private val eyePath = Path()
override fun onDraw(canvas: Canvas) {
val w = width.toFloat(); val h = height.toFloat()
val cx = w / 2f; val cy = h / 2f
paint.style = Paint.Style.FILL
paint.color = 0xCC141820.toInt()
canvas.drawCircle(cx, cy, w * 0.46f, paint)
paint.style = Paint.Style.STROKE
paint.strokeWidth = 2.5f
paint.color = when {
closed -> 0xFF9E9E9E.toInt()
showAllMode -> 0xFFFFD600.toInt()
else -> 0xFF7CFF00.toInt()
}
canvas.drawCircle(cx, cy, w * 0.46f, paint)
val ew = w * 0.30f; val eh = h * 0.18f
eyePath.reset()
eyePath.moveTo(cx - ew, cy)
eyePath.quadTo(cx, cy - eh * 1.4f, cx + ew, cy)
eyePath.quadTo(cx, cy + eh * 1.4f, cx - ew, cy)
eyePath.close()
canvas.drawPath(eyePath, paint)
if (!closed) {
paint.style = Paint.Style.FILL
canvas.drawCircle(cx, cy, w * 0.09f, paint)
} else {
canvas.drawLine(cx - ew * 0.85f, cy + eh, cx + ew * 0.85f, cy - eh, paint)
}
}
}
}