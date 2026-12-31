package com.scania.gauges

import android.content.Context
import android.content.Intent
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Path
import android.graphics.PixelFormat
import android.graphics.Rect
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
    @Volatile private var userWidgetsHidden = false
    @Volatile private var keyboardVisible = false

    fun setMainScreenVisible(visible: Boolean) {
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

            val showWidgets = !mainScreenVisible && !userWidgetsHidden && !keyboardVisible
            val vis = if (showWidgets) View.VISIBLE else View.GONE
            for ((_, pair) in windows) {
                pair.first.visibility = vis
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
                            // Сразу поднимаем подсветку до минимума при касании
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

            val showWidgets = !mainScreenVisible && !userWidgetsHidden && !keyboardVisible
            val targetVis = if (showWidgets) View.VISIBLE else View.GONE

            for (cfg in enabledList) {
                val existing = windows[cfg.id]
                val wf = if (cfg.widthFactor <= 0f) 1f else cfg.widthFactor
                val hPx = cfg.overlaySizePx.coerceIn(60, 1000)
                val wPx = if (cfg.overlayWidthPx > 0) cfg.overlayWidthPx.coerceIn(60, 1600)
                          else (hPx * wf).toInt().coerceAtLeast(60)

                // Если тип виджета изменился — удаляем старую View и создаём новую
                if (existing != null && existing.third != cfg.gaugeType) {
                    try { wm.removeView(existing.first) } catch (_: Exception) {}
                    windows.remove(cfg.id)
                }

                val current = windows[cfg.id]
                if (current == null) {
                    val v = createGaugeView(cfg)
                    v.alpha = (cfg.overlayAlpha.coerceIn(20, 255) / 255f)
                    v.visibility = targetVis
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
                    v.visibility = targetVis
                    if (params.width != wPx || params.height != hPx) {
                        params.width = wPx
                        params.height = hPx
                        try { wm.updateViewLayout(v, params) } catch (_: Exception) {}
                    }
                }
            }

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
                closed = userWidgetsHidden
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
                closed = userWidgetsHidden
                invalidate()
            }
        }
    }

    fun refreshValues() {
        checkKeyboardState()
        if (windows.isEmpty() || mainScreenVisible || userWidgetsHidden || keyboardVisible) return
        handler.post {
            for ((id, pair) in windows) {
                val cfg = app.gaugeStore.byId(id) ?: continue
                DashboardView.bindGaugeData(pair.first, cfg, app)
            }
        }
    }

    fun removeAll() {
        handler.post {
            eyeView?.let { try { wm.removeView(it) } catch (_: Exception) {} }
            eyeView = null
            eyeParams = null
            nightCurtainView?.let { try { wm.removeView(it) } catch (_: Exception) {} }
            nightCurtainView = null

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
                val intent = Intent(ctx, MainActivity::class.java).apply {
                    addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP)
                }
                ctx.startActivity(intent)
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
                            userWidgetsHidden = !userWidgetsHidden
                            view.closed = userWidgetsHidden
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
            paint.color = if (closed) 0xFF9E9E9E.toInt() else 0xFF7CFF00.toInt()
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