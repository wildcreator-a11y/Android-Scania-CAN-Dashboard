package com.scania.gauges

import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.util.AttributeSet
import android.view.MotionEvent
import android.view.ViewGroup
import kotlin.math.abs
import kotlin.math.roundToInt

class DashboardView @JvmOverloads constructor(
    context: Context, attrs: AttributeSet? = null
) : ViewGroup(context, attrs) {

    var onGaugeMoved: ((GaugeConfig) -> Unit)? = null
    var onGaugeClicked: ((GaugeConfig) -> Unit)? = null
    var onGaugeLongClicked: ((GaugeConfig) -> Unit)? = null

    var displayProvider: ((String) -> Float?)? = null

    private var configs: List<GaugeConfig> = emptyList()
    private val gridPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = 0x40FFFFFF; strokeWidth = 2f; style = Paint.Style.STROKE
    }
    var gridSizePx: Int = 40
    private var dragGauge: android.view.View? = null
    private var dragCfg: GaugeConfig? = null
    private var dragOffsetX = 0f
    private var dragOffsetY = 0f
    private var downX = 0f
    private var downY = 0f
    private var dragging = false
    private var showGrid = false
    private var longPressRunnable: Runnable? = null

    fun setGauges(list: List<GaugeConfig>) {
        configs = list
        removeAllViews()
        list.forEach { cfg ->
            val v = createView(cfg)
            addView(v)
        }
        requestLayout(); invalidate()
    }

    private fun createView(cfg: GaugeConfig): android.view.View {
        return when (cfg.gaugeType) {
            "accel" -> AccelGaugeView(context).apply { config = cfg }
            "steer" -> SteerGaugeView(context).apply { config = cfg }
            "lamp" -> LampGaugeView(context).apply { config = cfg }
            else -> GaugeView(context).apply { config = cfg }
        }
    }

    fun refreshAll() {
        for (i in 0 until childCount) updateChild(getChildAt(i), configs.getOrNull(i))
    }

    private fun updateChild(child: android.view.View, cfg: GaugeConfig?) {
        if (cfg == null) return
        when (child) {
            is GaugeView -> {
                child.value = displayProvider?.invoke(cfg.signalId)
                child.invalidate()
            }
            is AccelGaugeView -> {
                child.latValue = displayProvider?.invoke(cfg.signalId)
                child.longValue = displayProvider?.invoke(cfg.signalId2)
                child.invalidate()
            }
            is SteerGaugeView -> {
                child.steerAngleDeg = displayProvider?.invoke(cfg.signalId)
                child.yawRate = displayProvider?.invoke(cfg.signalId2)
                child.invalidate()
            }
            is LampGaugeView -> {
                child.value = displayProvider?.invoke(cfg.signalId)
                child.invalidate()
            }
        }
    }

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        val w = MeasureSpec.getSize(widthMeasureSpec)
        val h = MeasureSpec.getSize(heightMeasureSpec)
        setMeasuredDimension(w, h)
        for (i in 0 until childCount) {
            val child = getChildAt(i)
            val cfg = configs.getOrNull(i)
            val size = cfg?.sizePx ?: 340
            child.measure(
                MeasureSpec.makeMeasureSpec(size, MeasureSpec.EXACTLY),
                MeasureSpec.makeMeasureSpec(size, MeasureSpec.EXACTLY)
            )
        }
    }

    override fun onLayout(changed: Boolean, l: Int, t: Int, r: Int, b: Int) {
        for (i in 0 until childCount) {
            val child = getChildAt(i)
            val cfg = configs.getOrNull(i) ?: continue
            child.layout(cfg.xPx, cfg.yPx, cfg.xPx + child.measuredWidth, cfg.yPx + child.measuredHeight)
        }
    }

    override fun dispatchDraw(canvas: Canvas) {
        super.dispatchDraw(canvas)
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
                dragGauge = getChildAt(idx)
                dragCfg = configs.getOrNull(idx)
                val cfg = dragCfg ?: return false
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
                val g = dragGauge ?: return false
                val cfg = dragCfg ?: return false
                val dx = event.x - downX; val dy = event.y - downY
                if (!dragging && (abs(dx) > 15 || abs(dy) > 15)) {
                    dragging = true; showGrid = true
                    longPressRunnable?.let { removeCallbacks(it) }
                    invalidate()
                }
                if (dragging) {
                    val newX = (event.x - dragOffsetX).coerceIn(0f, (width - g.measuredWidth).toFloat())
                    val newY = (event.y - dragOffsetY).coerceIn(0f, (height - g.measuredHeight).toFloat())
                    cfg.xPx = newX.toInt(); cfg.yPx = newY.toInt()
                    g.layout(cfg.xPx, cfg.yPx, cfg.xPx + g.measuredWidth, cfg.yPx + g.measuredHeight)
                    invalidate()
                }
                return true
            }
            MotionEvent.ACTION_UP -> {
                longPressRunnable?.let { removeCallbacks(it) }
                val g = dragGauge; val cfg = dragCfg
                if (g != null && cfg != null) {
                    if (dragging) {
                        val snappedX = ((cfg.xPx.toFloat() / gridSizePx).roundToInt() * gridSizePx).coerceAtLeast(0)
                        val snappedY = ((cfg.yPx.toFloat() / gridSizePx).roundToInt() * gridSizePx).coerceAtLeast(0)
                        cfg.xPx = snappedX; cfg.yPx = snappedY
                        g.layout(snappedX, snappedY, snappedX + g.measuredWidth, snappedY + g.measuredHeight)
                        onGaugeMoved?.invoke(cfg)
                    } else onGaugeClicked?.invoke(cfg)
                }
                dragging = false; showGrid = false; dragGauge = null; dragCfg = null; invalidate()
                return true
            }
            MotionEvent.ACTION_CANCEL -> {
                longPressRunnable?.let { removeCallbacks(it) }
                dragging = false; showGrid = false; dragGauge = null; dragCfg = null; invalidate()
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