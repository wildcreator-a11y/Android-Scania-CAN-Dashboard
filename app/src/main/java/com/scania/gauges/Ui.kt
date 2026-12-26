package com.scania.gauges

import android.content.Context
import android.graphics.drawable.ColorDrawable
import android.graphics.drawable.Drawable
import android.graphics.drawable.GradientDrawable
import android.text.InputType
import android.view.Gravity
import android.view.View
import android.widget.Button
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView

object Ui {
    const val BG_BLACK = 0xFF000000.toInt()
    const val PANEL = 0xFF141414.toInt()
    const val PANEL_BORDER = 0xFF2A2A2A.toInt()
    const val TEXT = 0xFFFFFFFF.toInt()
    const val TEXT_DIM = 0xFF9E9E9E.toInt()
    const val GREEN = 0xFF00E676.toInt()
    const val RED = 0xFFE53935.toInt()

    fun background(ctx: Context, style: String): Drawable {
        return when (style) {
            "graphite" -> GradientDrawable(
                GradientDrawable.Orientation.TOP_BOTTOM,
                intArrayOf(0xFF1E1E1E.toInt(), 0xFF0A0A0A.toInt())
            )
            "coal" -> GradientDrawable(
                GradientDrawable.Orientation.TOP_BOTTOM,
                intArrayOf(0xFF222222.toInt(), 0xFF121212.toInt())
            )
            "blue" -> GradientDrawable(
                GradientDrawable.Orientation.TOP_BOTTOM,
                intArrayOf(0xFF0C1A2A.toInt(), 0xFF05080C.toInt())
            )
            else -> GradientDrawable(
                GradientDrawable.Orientation.TOP_BOTTOM,
                intArrayOf(0xFF0A0A0A.toInt(), 0xFF000000.toInt())
            )
        }
    }

    fun scroll(ctx: Context, style: String, child: View): ScrollView {
        return ScrollView(ctx).apply {
            background = background(ctx, style)
            addView(child)
        }
    }

    fun text(ctx: Context, s: String, size: Float = 16f, color: Int = TEXT): TextView {
        return TextView(ctx).apply {
            text = s
            textSize = size
            setTextColor(color)
            setPadding(8, 6, 8, 6)
        }
    }

    fun valueText(ctx: Context, s: String, size: Float = 22f): TextView {
        return TextView(ctx).apply {
            text = s
            textSize = size
            setTextColor(GREEN)
            setPadding(8, 6, 8, 6)
        }
    }

    fun panel(ctx: Context): LinearLayout {
        return LinearLayout(ctx).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(16, 12, 16, 12)
            background = GradientDrawable().apply {
                shape = GradientDrawable.RECTANGLE
                cornerRadius = 12f
                setColor(PANEL)
                setStroke(1, PANEL_BORDER)
            }
        }
    }

    fun button(ctx: Context, s: String, onClick: () -> Unit): Button {
        return Button(ctx).apply {
            text = s
            isAllCaps = false
            textSize = 15f
            setTextColor(TEXT)
            background = GradientDrawable().apply {
                shape = GradientDrawable.RECTANGLE
                cornerRadius = 10f
                setColor(0xFF1C1C1C.toInt())
                setStroke(1, PANEL_BORDER)
            }
            setOnClickListener { onClick() }
            setPadding(16, 10, 16, 10)
        }
    }

    fun accentButton(ctx: Context, s: String, onClick: () -> Unit): Button {
        return Button(ctx).apply {
            text = s
            isAllCaps = false
            textSize = 15f
            setTextColor(GREEN)
            background = GradientDrawable().apply {
                shape = GradientDrawable.RECTANGLE
                cornerRadius = 10f
                setColor(0xFF102016.toInt())
                setStroke(1, 0xFF1E5C36.toInt())
            }
            setOnClickListener { onClick() }
            setPadding(16, 10, 16, 10)
        }
    }

    fun row(ctx: Context): LinearLayout {
        return LinearLayout(ctx).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
    }

    fun edit(ctx: Context, value: String, hint: String = ""): EditText {
        return EditText(ctx).apply {
            setText(value)
            this.hint = hint
            setTextColor(TEXT)
            setHintTextColor(TEXT_DIM)
            background = GradientDrawable().apply {
                shape = GradientDrawable.RECTANGLE
                cornerRadius = 8f
                setColor(0xFF1A1A1A.toInt())
                setStroke(1, PANEL_BORDER)
            }
            setPadding(12, 8, 12, 8)
            inputType = InputType.TYPE_CLASS_TEXT
        }
    }

    fun editNumber(ctx: Context, value: String): EditText {
    return edit(ctx, value).apply {
        inputType = InputType.TYPE_CLASS_NUMBER or
                InputType.TYPE_NUMBER_FLAG_DECIMAL or
                InputType.TYPE_NUMBER_FLAG_SIGNED
    }
}
}