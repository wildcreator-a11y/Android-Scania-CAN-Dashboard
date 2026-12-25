package com.scania.gauges

import android.app.Activity
import android.os.Bundle
import android.widget.*

class ScreenSettingsActivity : Activity() {
    private lateinit var settings: AppSettings
    private lateinit var brightness: BrightnessController

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        settings = AppSettings(this)
        brightness = BrightnessController(this)

        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(24, 24, 24, 24)
        }

        val tvPerm = TextView(this).apply {
            text = if (brightness.canWrite()) "Разрешение на яркость: есть"
                   else "Разрешение на яркость: НЕТ (нажмите кнопку)"
        }
        root.addView(tvPerm)

        root.addView(Button(this).apply {
            text = "Разрешить управление яркостью"; isAllCaps = false
            setOnClickListener { brightness.requestWritePermission() }
        })

        val cbAuto = CheckBox(this).apply {
            text = "Авто-яркость от подсветки Scania (esp.ill_pct)"
            isChecked = settings.autoBrightness
        }
        root.addView(cbAuto)

        root.addView(TextView(this).apply { text = "Яркость min (0–100):" })
        val etMin = EditText(this).apply { setText(settings.brightnessMin.toString()) }
        root.addView(etMin)

        root.addView(TextView(this).apply { text = "Яркость max (0–100):" })
        val etMax = EditText(this).apply { setText(settings.brightnessMax.toString()) }
        root.addView(etMax)

        root.addView(Button(this).apply {
            text = "Применить вручную (min сейчас)"; isAllCaps = false
            setOnClickListener {
                brightness.setBrightnessPercent(etMin.text.toString().toIntOrNull() ?: 30)
            }
        })

        root.addView(Button(this).apply {
            text = "Сохранить"; isAllCaps = false
            setOnClickListener {
                settings.autoBrightness = cbAuto.isChecked
                settings.brightnessMin = (etMin.text.toString().toIntOrNull() ?: 20).coerceIn(0, 100)
                settings.brightnessMax = (etMax.text.toString().toIntOrNull() ?: 90).coerceIn(0, 100)
                finish()
            }
        })

        setContentView(ScrollView(this).apply { addView(root) })
    }

    override fun onResume() {
        super.onResume()
        // обновить индикатор разрешения
        recreate()
    }
}