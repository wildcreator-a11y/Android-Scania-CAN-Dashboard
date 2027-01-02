package com.scania.gauges

import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Path
import android.util.AttributeSet
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import kotlin.math.abs
import kotlin.math.roundToInt

class DashboardView @JvmOverloads constructor(
    context: Context, attrs: AttributeSet? = null
) : ViewGroup(context, attrs) {

    var onGaugeMoved: ((GaugeConfig) -> Unit)? = null
    var onSwipeScreen: ((Int) -> Unit)? = null
    var onGaugeClicked: ((GaugeConfig) -> Unit)? = null
    var onGaugeLongClicked: ((GaugeConfig) -> Unit)? = null
    var onGaugeResized: ((GaugeConfig) -> Unit)? = null

    var rawProvider: ((String) -> Float?)? = null
    var unitProvider: ((String) -> String?)? = null

    var editMode: Boolean = false
        set(value) {
            field = value
            invalidate()
        }

    private var configs: List<GaugeConfig> = emptyList()
    private val gridPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = 0x35FFFFFF; strokeWidth = 1.5f; style = Paint.Style.STROKE
    }
    private val handlePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = 0x997CFF00.toInt(); style = Paint.Style.FILL
    }
    private val handlePath = Path()

    private val density = context.resources.displayMetrics.density
    private val handleSizePx = (24 * density).toInt()
    val gridSizePx: Int = (24 * density).toInt().coerceAtLeast(32)
    private val minSizePx = gridSizePx * 2

    private var dragGauge: View? = null
    private var dragCfg: GaugeConfig? = null
    private var dragOffsetX = 0f
    private var dragOffsetY = 0f
    private var downX = 0f
    private var downY = 0f
    private var dragging = false
    private var longPressRunnable: Runnable? = null

    private var resizingGauge: View? = null
    private var resizingCfg: GaugeConfig? = null
    private var resizeStartW = 0
    private var resizeStartH = 0
    private var isResizing = false

    fun setGauges(list: List<GaugeConfig>) {
        configs = list.toList()
        removeAllViews()
        configs.forEach { cfg -> addView(createView(cfg)) }
        requestLayout()
        invalidate()
    }

        private fun createView(cfg: GaugeConfig): View {
        val app = context.applicationContext as App
        return when (cfg.gaugeType) {
            "accel" -> AccelGaugeView(context)
            "steer" -> SteerGaugeView(context)
            "gear" -> GearGaugeView(context).apply { config = cfg }
            "lamp" -> LampGaugeView(context).apply { config = cfg }
            "lamp_cluster" -> LampClusterView(context).apply { config = cfg }
            "bar" -> BarGaugeView(context)
            "digital" -> DigitalGaugeView(context).apply { gaugeId = cfg.id }
            "arc_graph" -> ArcGraphGaugeView(context).apply { gaugeId = cfg.id }
            "truck" -> TruckGaugeView(context).apply { config = cfg }
            "pneumatic" -> PneumaticGaugeView(context).apply { config = cfg }
            "overweight" -> OverweightView(context).apply { config = cfg }
            "incline" -> InclinometerView(context).apply { config = cfg }
            "fuel_acc" -> FuelAccountingView(context).apply {
                config = cfg
                onDataChanged = {
                    refreshAll()
                    app.overlayManager.refreshValues()
                }
            }
            "trip" -> TripComputerView(context).apply {
                config = cfg
                onResetRequested = { id ->
                    app.tripStore.resetTrip(id)
                    refreshAll()
                    app.overlayManager.refreshValues()
                }
            }
            else -> GaugeView(context).apply { config = cfg }
        }
    }


    fun refreshAll() {
        val app = context.applicationContext as App
        for (i in 0 until childCount) {
            val child = getChildAt(i)
            val cfg = configs.getOrNull(i) ?: continue
            bindGaugeData(child, cfg, app)
        }
    }

        companion object {
        fun bindGaugeData(child: View, cfg: GaugeConfig, app: App) {
            val repo = app.repo
            val store = app.store
            val swSpd = app.settings.fuelSwitchSpeedKmh
            val curSpd = repo.get("can.speed") ?: repo.get("esp.spd")
            when (child) {
                is GaugeView -> {
                    val raw = repo.get(cfg.signalId)
                    val dep = if (cfg.conversionDep.isNotEmpty()) repo.get(cfg.conversionDep) else curSpd
                    val converted = cfg.convert(raw, dep, swSpd)
                    val base = store.byId(cfg.signalId)?.unit ?: ""
                    child.update(converted, cfg.effectiveUnit(base, dep, swSpd), cfg.decimals)
                }
                is BarGaugeView -> {
                    val raw = repo.get(cfg.signalId)
                    val dep = if (cfg.conversionDep.isNotEmpty()) repo.get(cfg.conversionDep) else curSpd
                    val converted = cfg.convert(raw, dep, swSpd)
                    val base = store.byId(cfg.signalId)?.unit ?: ""
                    child.update(cfg, converted, cfg.effectiveUnit(base, dep, swSpd), cfg.decimals)
                }
                is DigitalGaugeView -> {
                    val raw = repo.get(cfg.signalId)
                    val dep = if (cfg.conversionDep.isNotEmpty()) repo.get(cfg.conversionDep) else curSpd
                    val converted = cfg.convert(raw, dep, swSpd)
                    val base = store.byId(cfg.signalId)?.unit ?: ""
                    child.gaugeId = cfg.id
                    child.update(cfg, converted, cfg.effectiveUnit(base, dep, swSpd), cfg.decimals)
                }
                is ArcGraphGaugeView -> {
                    val raw = repo.get(cfg.signalId)
                    val dep = if (cfg.conversionDep.isNotEmpty()) repo.get(cfg.conversionDep) else curSpd
                    val converted = cfg.convert(raw, dep, swSpd)
                    val base = store.byId(cfg.signalId)?.unit ?: ""
                    child.gaugeId = cfg.id
                    child.update(cfg, converted, cfg.effectiveUnit(base, dep, swSpd), cfg.decimals)
                }
		is LampGaugeView -> {
	  	    child.config = cfg
		    child.value = repo.get(cfg.signalId)
		    child.coolantTempC = repo.get("can.coolant")
		    child.coolantTtsState = repo.get("tts.coolant_state")
		    child.invalidate()
		}
		is LampClusterView -> {
		    child.config = cfg
		    child.activeItems = LampClusterView.collectActive(cfg, repo)
		    child.invalidate()
		}

                is TruckGaugeView -> {
                    child.config = cfg
                    child.ax1Kg = repo.get("can.ax0")
                    child.ax2Kg = repo.get("can.ax1")
                    child.ax3Kg = repo.get("can.ax2")
                    child.fuelPercent = repo.get("can.fuel_level")
                    child.threshold1 = cfg.thr1; child.threshold2 = cfg.thr2
                    child.threshold3 = cfg.thr3; child.threshold23Sum = cfg.thr23
                    child.tankCount = cfg.tankCount
                    child.invalidate()
                }
                is PneumaticGaugeView -> {
                    child.config = cfg
                    child.c1Bar = repo.get("can.air_c1")
                    child.c2Bar = repo.get("can.air_c2")
                    child.c3Bar = repo.get("can.air_c3")
                    child.invalidate()
                }
                is TripComputerView -> {
                    child.config = cfg
                    child.tripData = app.tripStore.getTrip(cfg.id)
                    child.invalidate()
                }

	        is InclinometerView -> {
                    child.config = cfg
                    child.gradeDeg = repo.get("virt.grade_deg")
                    child.gradePct = repo.get("virt.grade_pct")
                    child.altitudeM = repo.get("gps.altitude") ?: repo.get("virt.baro_altitude")
                    child.invalidate()
                }

		is FuelAccountingView -> {
		    child.config = cfg
		    child.account = app.fuelAccStore.getAccount(cfg.id)
		    child.invalidate()
		}

                
                is AccelGaugeView -> {
                    var lat = repo.get("can.lat_accel")
                    var lng = repo.get("can.long_accel")
                    if (cfg.flipH) lat = lat?.let { -it }
                    if (cfg.flipV) lng = lng?.let { -it }
                    child.latValue = lat; child.longValue = lng
                    child.invalidate()
                }
                is SteerGaugeView -> {
                    var angle = repo.get("can.steer_angle")
                    var yaw = repo.get("can.yaw_rate")
                    if (cfg.flipH) angle = angle?.let { -it }
                    if (cfg.flipV) yaw = yaw?.let { -it }
                    child.steerAngleDeg = angle; child.yawRate = yaw
                    child.invalidate()
                }
                is GearGaugeView -> {
                    child.config = cfg
                    child.selectedValue = repo.get("can.gear_selected")
                    child.currentValue = repo.get("can.gear_current")
                    child.invalidate()
                }
            }
        }
    }

    private fun snapToGrid(px: Int): Int =
        (((px + gridSizePx / 2) / gridSizePx) * gridSizePx).coerceAtLeast(gridSizePx)

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        val w = MeasureSpec.getSize(widthMeasureSpec)
        val h = MeasureSpec.getSize(heightMeasureSpec)
        setMeasuredDimension(w, h)

        for (i in 0 until childCount) {
            val child = getChildAt(i)
            val cfg = configs.getOrNull(i) ?: continue
            val wf = if (cfg.widthFactor <= 0f) 1f else cfg.widthFactor
            val childH = cfg.sizePx.coerceIn(minSizePx, h.coerceAtLeast(minSizePx))
            val childW = (childH * wf).roundToInt().coerceIn(minSizePx / 2, w.coerceAtLeast(minSizePx))
            child.measure(
                MeasureSpec.makeMeasureSpec(childW, MeasureSpec.EXACTLY),
                MeasureSpec.makeMeasureSpec(childH, MeasureSpec.EXACTLY)
            )
        }
    }

    override fun onLayout(changed: Boolean, l: Int, t: Int, r: Int, b: Int) {
        for (i in 0 until childCount) {
            val child = getChildAt(i)
            val cfg = configs.getOrNull(i) ?: continue
            val maxX = (width - child.measuredWidth).coerceAtLeast(0)
            val maxY = (height - child.measuredHeight).coerceAtLeast(0)
            cfg.xPx = cfg.xPx.coerceIn(0, maxX)
            cfg.yPx = cfg.yPx.coerceIn(0, maxY)
            child.layout(cfg.xPx, cfg.yPx, cfg.xPx + child.measuredWidth, cfg.yPx + child.measuredHeight)
        }
    }
    override fun dispatchDraw(canvas: Canvas) {
        if (editMode) {
            val w = width.toFloat(); val h = height.toFloat()
            var x = 0f
            while (x <= w) { canvas.drawLine(x, 0f, x, h, gridPaint); x += gridSizePx }
            var y = 0f
            while (y <= h) { canvas.drawLine(0f, y, w, y, gridPaint); y += gridSizePx }
        }
        super.dispatchDraw(canvas)
        if (editMode) {
            for (i in 0 until childCount) {
                val child = getChildAt(i)
                val cfg = configs.getOrNull(i) ?: continue
                val right = (cfg.xPx + child.width).toFloat()
                val bottom = (cfg.yPx + child.height).toFloat()
                val hs = handleSizePx.toFloat()
                handlePath.reset()
                handlePath.moveTo(right - hs, bottom)
                handlePath.lineTo(right, bottom)
                handlePath.lineTo(right, bottom - hs)
                handlePath.close()
                canvas.drawPath(handlePath, handlePaint)
            }
        }
    }

    private var swipeDownX = 0f
    private var swipeDownY = 0f

    override fun onInterceptTouchEvent(ev: MotionEvent): Boolean {
        if (!editMode) {
            when (ev.actionMasked) {
                MotionEvent.ACTION_DOWN -> {
                    swipeDownX = ev.x
                    swipeDownY = ev.y
                }
                MotionEvent.ACTION_MOVE -> {
                    val dx = ev.x - swipeDownX
                    val dy = ev.y - swipeDownY
                    if (abs(dx) > gridSizePx && abs(dx) > abs(dy) * 1.5f) {
                        return true // Перехватываем горизонтальный свайп
                    }
                }
            }
            return false
        }
        return ev.actionMasked == MotionEvent.ACTION_DOWN
    }


    override fun onTouchEvent(event: MotionEvent): Boolean {
        if (!editMode) {
            if (event.actionMasked == MotionEvent.ACTION_UP) {
                val dx = event.x - swipeDownX
                val dy = event.y - swipeDownY
                if (abs(dx) > gridSizePx * 1.5f && abs(dx) > abs(dy) * 1.4f) {
                    onSwipeScreen?.invoke(if (dx < 0) 1 else -1)
                }
            }
            return true
        }


        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                val idx = findGaugeIndexAt(event.x, event.y) ?: return false
                val cfg = configs.getOrNull(idx) ?: return false
                val child = getChildAt(idx)

                val handleZone = handleSizePx.toFloat() * 1.8f
                val right = (cfg.xPx + child.width).toFloat()
                val bottom = (cfg.yPx + child.height).toFloat()
                if (event.x >= right - handleZone && event.y >= bottom - handleZone) {
                    resizingGauge = child
                    resizingCfg = cfg
                    resizeStartW = child.width
                    resizeStartH = child.height
                    isResizing = true
                    downX = event.x; downY = event.y
                    return true
                }

                dragGauge = child
                dragCfg = cfg
                dragOffsetX = event.x - cfg.xPx
                dragOffsetY = event.y - cfg.yPx
                downX = event.x; downY = event.y
                dragging = false
                longPressRunnable = Runnable {
                    if (!dragging && dragCfg != null) onGaugeLongClicked?.invoke(dragCfg!!)
                }
                postDelayed(longPressRunnable, 500)
                return true
            }
            MotionEvent.ACTION_MOVE -> {
                if (isResizing && resizingCfg != null) {
                    val cfg = resizingCfg!!
                    val newW = (resizeStartW + (event.x - downX).toInt()).coerceIn(minSizePx / 2, width - cfg.xPx)
                    val newH = (resizeStartH + (event.y - downY).toInt()).coerceIn(minSizePx, height - cfg.yPx)
                    cfg.sizePx = newH
                    cfg.widthFactor = (newW.toFloat() / newH.toFloat()).coerceIn(0.15f, 4.0f)
                    requestLayout(); invalidate()
                    return true
                }
                val g = dragGauge ?: return false
                val cfg = dragCfg ?: return false
                val dx = event.x - downX; val dy = event.y - downY
                if (!dragging && (abs(dx) > 15 || abs(dy) > 15)) {
                    dragging = true
                    longPressRunnable?.let { removeCallbacks(it) }
                }
                if (dragging) {
                    val maxX = (width - g.measuredWidth).coerceAtLeast(0).toFloat()
                    val maxY = (height - g.measuredHeight).coerceAtLeast(0).toFloat()
                    cfg.xPx = (event.x - dragOffsetX).coerceIn(0f, maxX).toInt()
                    cfg.yPx = (event.y - dragOffsetY).coerceIn(0f, maxY).toInt()
                    g.layout(cfg.xPx, cfg.yPx, cfg.xPx + g.measuredWidth, cfg.yPx + g.measuredHeight)
                    invalidate()
                }
                return true
            }
            MotionEvent.ACTION_UP -> {
                longPressRunnable?.let { removeCallbacks(it) }
                if (isResizing && resizingCfg != null) {
                    val cfg = resizingCfg!!
                    val curW = (cfg.sizePx * cfg.widthFactor).roundToInt()
                    val snappedH = snapToGrid(cfg.sizePx).coerceIn(minSizePx, height - cfg.yPx)
                    val snappedW = snapToGrid(curW).coerceIn(gridSizePx, width - cfg.xPx)
                    cfg.sizePx = snappedH
                    cfg.widthFactor = (snappedW.toFloat() / snappedH.toFloat()).coerceIn(0.15f, 4.0f)
                    onGaugeResized?.invoke(cfg)
                    isResizing = false; resizingGauge = null; resizingCfg = null
                    requestLayout(); invalidate()
                    return true
                }
                val g = dragGauge; val cfg = dragCfg
                if (g != null && cfg != null) {
                    if (dragging) {
                        val maxX = (width - g.measuredWidth).coerceAtLeast(0)
                        val maxY = (height - g.measuredHeight).coerceAtLeast(0)
                        cfg.xPx = (((cfg.xPx.toFloat() / gridSizePx).roundToInt() * gridSizePx)).coerceIn(0, maxX)
                        cfg.yPx = (((cfg.yPx.toFloat() / gridSizePx).roundToInt() * gridSizePx)).coerceIn(0, maxY)
                        g.layout(cfg.xPx, cfg.yPx, cfg.xPx + g.measuredWidth, cfg.yPx + g.measuredHeight)
                        onGaugeMoved?.invoke(cfg)
                    } else {
                        onGaugeClicked?.invoke(cfg)
                    }
                }
                dragging = false; dragGauge = null; dragCfg = null; invalidate()
                return true
            }
            MotionEvent.ACTION_CANCEL -> {
                longPressRunnable?.let { removeCallbacks(it) }
                dragging = false; dragGauge = null; dragCfg = null
                isResizing = false; resizingGauge = null; resizingCfg = null
                invalidate()
                return true
            }
        }
        return false
    }

    private fun findGaugeIndexAt(x: Float, y: Float): Int? {
        for (i in childCount - 1 downTo 0) {
            val c = getChildAt(i)
            if (x >= c.x && x < c.x + c.width && y >= c.y && y < c.y + c.height) return i
        }
        return null
    }
}
