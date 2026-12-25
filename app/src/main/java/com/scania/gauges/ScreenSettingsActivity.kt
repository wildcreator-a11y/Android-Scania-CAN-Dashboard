package com.scania.gauges

import android.app.Activity
import android.content.Context
import android.os.Bundle
import android.widget.*

class ScreenSettingsActivity : Activity() {
    private val prefs by lazy { getSharedPreferences("scania_screen", Context.MODE_PRIVATE) }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(24, 24, 24, 24)
        }
        root.addView(TextView(this).apply { text = "Яркость (0–100):" })
        val bright = EditText(this).apply {
            setText(prefs.getInt("brightness", 70).toString())
        }
        root.addView(bright)

        root.addView(CheckBox(this).apply {
            text = "Плавающие виджеты поверх всех"
            isChecked = prefs.getBoolean("overlay", false)
            setOnCheckedChangeListener { _, v -> prefs.edit().putBoolean("overlay", v).apply() }
        })

        root.addView(Button(this).apply {
            text = "Сохранить"; isAllCaps = false
            setOnClickListener {
                prefs.edit().putInt("brightness",
                    bright.text.toString().toIntOrNull()?.coerceIn(0, 100) ?: 70).apply()
                finish()
            }
        })
        setContentView(ScrollView(this).apply { addView(root) })
    }
}