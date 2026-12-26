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
    var onGaugeClicked: ((GaugeView) -> Unit)? = null
    var onGaugeLongClicked: ((GaugeView) -> Unit)? = null

    private var configs: List<GaugeConfig> = emptyList()
    private val gridPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = 0x40FFFFFF
        strokeWidth = 2f
        style = Paint.Style.STROKE
    }

    var gridSizePx: Int = 40
    var editMode: Boolean = false
        set(v) { field = v; invalidate() }

    private var dragGauge: GaugeView? = null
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
            val v = GaugeView(context)
            v.config = cfg
            addView(v)
        }
        requestLayout()
        invalidate()
    }

    fun updateValue(signalId: String, value: Float?) {
        for (i in 0 until childCount) {
            val v = getChildAt(i) as? GaugeView ?: continue
            if (v.config?.signalId == signalId) {
                v.value = value
                v.invalidate()
            }
        }
    }

    fun refreshAll() {
        for (i in 0 until childCount) {
            (getChildAt(i) as? GaugeView)?.invalidate()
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
            val left = cfg.xPx
            val top = cfg.yPx
            child.layout(left, top, left + child.measuredWidth, top + child.measuredHeight)
        }
    }

    override fun dispatchDraw(canvas: Canvas) {
        super.dispatchDraw(canvas)
        if (showGrid || editMode) {
            val w = width.toFloat()
            val h = height.toFloat()
            var x = 0f
            while (x <= w) {
                canvas.drawLine(x, 0f, x, h, gridPaint)
                x += gridSizePx
            }
            var y = 0f
            while (y <= h) {
                canvas.drawLine(0f, y, w, y, gridPaint)
                y += gridSizePx
            }
        }
    }

    override fun onInterceptTouchEvent(ev: MotionEvent): Boolean {
        return ev.actionMasked == MotionEvent.ACTION_DOWN
    }

    override fun onTouchEvent(event: MotionEvent): Boolean {
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                val g = findGaugeAt(event.x, event.y) ?: return false
                dragGauge = g
                val cfg = g.config ?: return false
                dragOffsetX = event.x - cfg.xPx
                dragOffsetY = event.y - cfg.yPx
                downX = event.x
                downY = event.y
                dragging = false
                longPressRunnable = Runnable {
                    if (!dragging && dragGauge != null) {
                        onGaugeLongClicked?.invoke(dragGauge!!)
                    }
                }
                postDelayed(longPressRunnable, 500)
                return true
            }
            MotionEvent.ACTION_MOVE -> {
                val g = dragGauge ?: return false
                val cfg = g.config ?: return false
                val dx = event.x - downX
                val dy = event.y - downY
                if (!dragging && (abs(dx) > 15 || abs(dy) > 15)) {
                    dragging = true
                    showGrid = true
                    longPressRunnable?.let { removeCallbacks(it) }
                    invalidate()
                }
                if (dragging) {
                    val newX = (event.x - dragOffsetX)
                        .coerceIn(0f, (width - g.measuredWidth).toFloat())
                    val newY = (event.y - dragOffsetY)
                        .coerceIn(0f, (height - g.measuredHeight).toFloat())
                    cfg.xPx = newX.toInt()
                    cfg.yPx = newY.toInt()
                    g.layout(cfg.xPx, cfg.yPx, cfg.xPx + g.measuredWidth, cfg.yPx + g.measuredHeight)
                    invalidate()
                }
                return true
            }
            MotionEvent.ACTION_UP -> {
                longPressRunnable?.let { removeCallbacks(it) }
                val g = dragGauge
                if (g != null) {
                    val cfg = g.config
                    if (cfg != null) {
                        if (dragging) {
                            val snappedX = ((cfg.xPx.toFloat() / gridSizePx).roundToInt()
                                * gridSizePx).coerceAtLeast(0)
                            val snappedY = ((cfg.yPx.toFloat() / gridSizePx).roundToInt()
                                * gridSizePx).coerceAtLeast(0)
                            cfg.xPx = snappedX
                            cfg.yPx = snappedY
                            g.layout(snappedX, snappedY,
                                snappedX + g.measuredWidth, snappedY + g.measuredHeight)
                            onGaugeMoved?.invoke(cfg)
                        } else {
                            onGaugeClicked?.invoke(g)
                        }
                    }
                }
                dragging = false
                showGrid = false
                dragGauge = null
                invalidate()
                return true
            }
            MotionEvent.ACTION_CANCEL -> {
                longPressRunnable?.let { removeCallbacks(it) }
                dragging = false
                showGrid = false
                dragGauge = null
                invalidate()
                return true
            }
        }
        return super.onTouchEvent(event)
    }

    private fun findGaugeAt(x: Float, y: Float): GaugeView? {
        for (i in childCount - 1 downTo 0) {
            val c = getChildAt(i) as? GaugeView ?: continue
            if (x >= c.x && x < c.x + c.width && y >= c.y && y < c.y + c.height) return c
        }
        return null
    }
}