package com.scania.gauges

import android.app.Activity
import android.os.Bundle
import android.widget.*

class ScreenSettingsActivity : Activity() {
    private lateinit var settings: AppSettings
    private lateinit var brightness: BrightnessController
    private val steps = listOf(2, 4, 8, 14, 22, 32, 44, 58, 76, 100)
    private val fields = LinkedHashMap<Int, EditText>()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        settings = AppSettings(this)
        brightness = BrightnessController(this)

        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(24, 24, 24, 24)
        }

        root.addView(TextView(this).apply {
            text = if (brightness.canWrite()) "Разрешение на яркость: есть"
                   else "Разрешение на яркость: НЕТ"
        })
        root.addView(Button(this).apply {
            text = "Разрешить управление яркостью"; isAllCaps = false
            setOnClickListener { brightness.requestWritePermission() }
        })

        val cbAuto = CheckBox(this).apply {
            text = "Авто-яркость по ступеням Scania"
            isChecked = settings.autoBrightness
        }
        root.addView(cbAuto)

        val map = settings.brightnessMap()
        root.addView(TextView(this).apply {
            text = "Scania % → яркость магнитолы (0–255):"
        })

        steps.forEach { step ->
            val row = LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL
                setPadding(0, 4, 0, 4)
            }
            row.addView(TextView(this).apply {
                text = "$step%"
                layoutParams = LinearLayout.LayoutParams(80, LinearLayout.LayoutParams.WRAP_CONTENT)
            })
            val et = EditText(this).apply {
                setText(map[step]?.toString() ?: "")
                inputType = android.text.InputType.TYPE_CLASS_NUMBER
                layoutParams = LinearLayout.LayoutParams(120, LinearLayout.LayoutParams.WRAP_CONTENT)
            }
            fields[step] = et
            row.addView(et)
            root.addView(row)
        }

        root.addView(Button(this).apply {
            text = "Сохранить"; isAllCaps = false
            setOnClickListener {
                val newMap = LinkedHashMap<Int, Int>()
                fields.forEach { (step, et) ->
                    val v = et.text.toString().toIntOrNull()
                    if (v != null) newMap[step] = v.coerceIn(0, 255)
                }
                settings.saveBrightnessMap(newMap)
                settings.autoBrightness = cbAuto.isChecked
                finish()
            }
        })

        setContentView(ScrollView(this).apply { addView(root) })
    }

    override fun onResume() {
        super.onResume()
        recreate()
    }
}