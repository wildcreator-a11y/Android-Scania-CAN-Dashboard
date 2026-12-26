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
import kotlin.math.min
import kotlin.math.roundToInt

class DashboardView @JvmOverloads constructor(
    context: Context, attrs: AttributeSet? = null
) : ViewGroup(context, attrs) {

    var onGaugeMoved: ((GaugeConfig) -> Unit)? = null
    var onGaugeClicked: ((GaugeConfig) -> Unit)? = null
    var onGaugeLongClicked: ((GaugeConfig) -> Unit)? = null
    var onGaugeResized: ((GaugeConfig) -> Unit)? = null

    var rawProvider: ((String) -> Float?)? = null
    var unitProvider: ((String) -> String?)? = null

    private var configs: List<GaugeConfig> = emptyList()
    private val gridPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = 0x40FFFFFF; strokeWidth = 2f; style = Paint.Style.STROKE
    }
    private val handlePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = 0x66FFFFFF; style = Paint.Style.FILL
    }
    private val handlePath = Path()

    private val density = context.resources.displayMetrics.density
    private val handleSizePx = (22 * density).toInt()
    val gridSizePx: Int = (16 * density).toInt().coerceAtLeast(24)
    private val minSizePx = (120 * density).toInt()

    private var dragGauge: View? = null
    private var dragCfg: GaugeConfig? = null
    private var dragOffsetX = 0f
    private var dragOffsetY = 0f
    private var downX = 0f
    private var downY = 0f
    private var dragging = false
    private var showGrid = false
    private var longPressRunnable: Runnable? = null

    private var resizingGauge: View? = null
    private var resizingCfg: GaugeConfig? = null
    private var resizeStartSize = 0
    private var isResizing = false

    fun setGauges(list: List<GaugeConfig>) {
        configs = list.toList()
        removeAllViews()
        configs.forEach { cfg -> addView(createView(cfg)) }
        requestLayout(); invalidate()
    }

    private fun createView(cfg: GaugeConfig): View = when (cfg.gaugeType) {
        "accel" -> AccelGaugeView(context)
        "steer" -> SteerGaugeView(context)
        "lamp" -> LampGaugeView(context).apply { config = cfg }
        else -> GaugeView(context).apply { config = cfg }
    }

    fun refreshAll() {
        for (i in 0 until childCount) {
            val child = getChildAt(i)
            val cfg = configs.getOrNull(i) ?: continue
            updateChild(child, cfg)
        }
    }

    private fun updateChild(child: View, cfg: GaugeConfig) {
        when (child) {
            is GaugeView -> {
                val raw = rawProvider?.invoke(cfg.signalId)
                val dep = if (cfg.conversionDep.isNotEmpty())
                    rawProvider?.invoke(cfg.conversionDep) else null
                val converted = cfg.convert(raw, dep)
                val base = unitProvider?.invoke(cfg.signalId) ?: ""
                val unit = cfg.effectiveUnit(base, dep)
                child.update(converted, unit, cfg.decimals)
            }
            is LampGaugeView -> {
                child.config = cfg
                child.value = rawProvider?.invoke(cfg.signalId)
                child.invalidate()
            }
            is AccelGaugeView -> {
                child.latValue = rawProvider?.invoke("can.lat_accel")
                child.longValue = rawProvider?.invoke("can.long_accel")
                child.invalidate()
            }
            is SteerGaugeView -> {
                child.steerAngleDeg = rawProvider?.invoke("can.steer_angle")
                child.yawRate = rawProvider?.invoke("can.yaw_rate")
                child.invalidate()
            }
        }
    }

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        val w = MeasureSpec.getSize(widthMeasureSpec)
        val h = MeasureSpec.getSize(heightMeasureSpec)
        setMeasuredDimension(w, h)
        val maxSide = min(w, h)
        for (i in 0 until childCount) {
            val child = getChildAt(i)
            val cfg = configs.getOrNull(i) ?: continue
            val clamped = cfg.sizePx.coerceIn(minSizePx, maxSide)
            if (clamped != cfg.sizePx) cfg.sizePx = clamped
            child.measure(
                MeasureSpec.makeMeasureSpec(clamped, MeasureSpec.EXACTLY),
                MeasureSpec.makeMeasureSpec(clamped, MeasureSpec.EXACTLY)
            )
        }
    }

    override fun onLayout(changed: Boolean, l: Int, t: Int, r: Int, b: Int) {
        for (i in 0 until childCount) {
            val child = getChildAt(i)
            val cfg = configs.getOrNull(i) ?: continue
            val maxX = (width - child.measuredWidth).coerceAtLeast(0)
            val maxY = (height - child.measuredHeight).coerceAtLeast(0)
            val x = cfg.xPx.coerceIn(0, maxX)
            val y = cfg.yPx.coerceIn(0, maxY)
            if (x != cfg.xPx) cfg.xPx = x
            if (y != cfg.yPx) cfg.yPx = y
            child.layout(x, y, x + child.measuredWidth, y + child.measuredHeight)
        }
    }

    override fun dispatchDraw(canvas: Canvas) {
        super.dispatchDraw(canvas)
        for (i in 0 until childCount) {
            val child = getChildAt(i)
            val cfg = configs.getOrNull(i) ?: continue
            val right = (cfg.xPx + child.width).toFloat()
            val bottom = (cfg.yPx + child.height).toFloat()
            val hs = handleSizePx.toFloat()
            // Треугольник ВНУТРИ угла плитки (не выходит за рамку)
            handlePath.reset()
            handlePath.moveTo(right - hs, bottom)
            handlePath.lineTo(right, bottom)
            handlePath.lineTo(right, bottom - hs)
            handlePath.close()
            canvas.drawPath(handlePath, handlePaint)
        }
        if (showGrid) {
            val w = width.toFloat(); val h = height.toFloat()
            var x = 0f
            while (x <= w) { canvas.drawLine(x, 0f, x, h, gridPaint); x += gridSizePx }
            var y = 0f
            while (y <= h) { canvas.drawLine(0f, y, w, y, gridPaint); y += gridSizePx }
        }
    }

    override fun onInterceptTouchEvent(ev: MotionEvent): Boolean =
        ev.actionMasked == MotionEvent.ACTION_DOWN

    override fun onTouchEvent(event: MotionEvent): Boolean {
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                val idx = findGaugeIndexAt(event.x, event.y) ?: return false
                val cfg = configs.getOrNull(idx) ?: return false
                val child = getChildAt(idx)

                val handleZone = handleSizePx.toFloat() * 1.6f
                val right = (cfg.xPx + child.width).toFloat()
                val bottom = (cfg.yPx + child.height).toFloat()
                if (event.x >= right - handleZone && event.y >= bottom - handleZone) {
                    resizingGauge = child
                    resizingCfg = cfg
                    resizeStartSize = cfg.sizePx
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
                    val delta = maxOf(event.x - downX, event.y - downY)
                    val maxByX = (width - cfg.xPx).coerceAtLeast(minSizePx)
                    val maxByY = (height - cfg.yPx).coerceAtLeast(minSizePx)
                    val maxAllowed = minOf(maxByX, maxByY, minOf(width, height))
                    val newSize = (resizeStartSize + delta.toInt())
                        .coerceIn(minSizePx, maxAllowed.coerceAtLeast(minSizePx))
                    if (newSize != cfg.sizePx) {
                        cfg.sizePx = newSize
                        requestLayout(); invalidate()
                    }
                    return true
                }
                val g = dragGauge ?: return false
                val cfg = dragCfg ?: return false
                val dx = event.x - downX; val dy = event.y - downY
                if (!dragging && (abs(dx) > 15 || abs(dy) > 15)) {
                    dragging = true; showGrid = true
                    longPressRunnable?.let { removeCallbacks(it) }
                    invalidate()
                }
                if (dragging) {
                    val maxX = (width - g.measuredWidth).coerceAtLeast(0).toFloat()
                    val maxY = (height - g.measuredHeight).coerceAtLeast(0).toFloat()
                    val newX = (event.x - dragOffsetX).coerceIn(0f, maxX)
                    val newY = (event.y - dragOffsetY).coerceIn(0f, maxY)
                    cfg.xPx = newX.toInt(); cfg.yPx = newY.toInt()
                    g.layout(cfg.xPx, cfg.yPx, cfg.xPx + g.measuredWidth, cfg.yPx + g.measuredHeight)
                    invalidate()
                }
                return true
            }
            MotionEvent.ACTION_UP -> {
                longPressRunnable?.let { removeCallbacks(it) }
                if (isResizing && resizingCfg != null) {
                    val cfg = resizingCfg!!
                    val snapped = ((cfg.sizePx + gridSizePx / 2) / gridSizePx) * gridSizePx
                    val maxByX = (width - cfg.xPx).coerceAtLeast(minSizePx)
                    val maxByY = (height - cfg.yPx).coerceAtLeast(minSizePx)
                    val maxAllowed = minOf(maxByX, maxByY, minOf(width, height))
                    cfg.sizePx = snapped.coerceIn(minSizePx, maxAllowed.coerceAtLeast(minSizePx))
                    onGaugeResized?.invoke(cfg)
                    isResizing = false; resizingGauge = null; resizingCfg = null
                    requestLayout(); invalidate()
                    return true
                }
                val g = dragGauge; val cfg = dragCfg
                if (g != null && cfg != null) {
                    if (dragging) {
                        val snappedX = ((cfg.xPx.toFloat() / gridSizePx).roundToInt() * gridSizePx)
                        val snappedY = ((cfg.yPx.toFloat() / gridSizePx).roundToInt() * gridSizePx)
                        val maxX = (width - g.measuredWidth).coerceAtLeast(0)
                        val maxY = (height - g.measuredHeight).coerceAtLeast(0)
                        cfg.xPx = snappedX.coerceIn(0, maxX)
                        cfg.yPx = snappedY.coerceIn(0, maxY)
                        g.layout(cfg.xPx, cfg.yPx, cfg.xPx + g.measuredWidth, cfg.yPx + g.measuredHeight)
                        onGaugeMoved?.invoke(cfg)
                    } else onGaugeClicked?.invoke(cfg)
                }
                dragging = false; showGrid = false; dragGauge = null; dragCfg = null; invalidate()
                return true
            }
            MotionEvent.ACTION_CANCEL -> {
                longPressRunnable?.let { removeCallbacks(it) }
                dragging = false; showGrid = false
                dragGauge = null; dragCfg = null
                isResizing = false; resizingGauge = null; resizingCfg = null
                invalidate()
                return true
            }
        }
        return super.onTouchEvent(event)
    }

    private fun findGaugeIndexAt(x: Float, y: Float): Int? {
        for (i in childCount - 1 downTo 0) {
            val c = getChildAt(i)
            if (x >= c.x && x < c.x + c.width && y >= c.y && y < c.y + c.height) return i
        }
        return null
    }
}