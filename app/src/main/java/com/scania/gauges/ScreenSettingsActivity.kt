package com.scania.gauges

import android.app.Activity
import android.os.Bundle
import android.view.View
import android.widget.*

class ScreenSettingsActivity : Activity() {
    private val app: App get() = application as App
    private var rootView: View? = null
    private val steps = listOf(2, 4, 8, 14, 22, 32, 44, 58, 76, 100)
    private val fields = LinkedHashMap<Int, EditText>()
    private val bgStyles = listOf("scania", "graphite", "coal", "blue")

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val settings = app.settings
        val brightness = app.brightness

        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(24, 24, 24, 24)
        }
        root.addView(Ui.text(this, "Экран и внешний вид", 22f, Ui.TEXT))

        root.addView(Ui.text(this,
            if (brightness.canWrite()) "Разрешение на яркость: есть"
            else "Разрешение на яркость: НЕТ", 14f, Ui.TEXT))
        root.addView(Ui.button(this, "Разрешить управление яркостью") {
            brightness.requestWritePermission()
        })

        val cbAuto = CheckBox(this).apply {
            text = "Авто-яркость по ступеням Scania"
            isChecked = settings.autoBrightness
            setTextColor(Ui.TEXT)
        }
        root.addView(cbAuto)

        val cbNightAction = CheckBox(this).apply {
            text = "Реагировать на ночной режим Scania (night)"
            isChecked = settings.nightModeActionEnabled
            setTextColor(Ui.TEXT)
        }
        root.addView(cbNightAction)

        val cbNightBlackout = CheckBox(this).apply {
            text = "Гасить экран полностью в режиме «Ночь» (тап — 15с на минимуме)"
            isChecked = settings.nightBlackoutEnabled
            setTextColor(Ui.TEXT)
        }
        root.addView(cbNightBlackout)

        root.addView(Ui.text(this, "Scania % → яркость магнитолы (0–255):", 14f, Ui.TEXT_DIM))
        val map = settings.brightnessMap()
        steps.forEach { step ->
            val row = LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL
                setPadding(0, 4, 0, 4)
            }
            row.addView(Ui.text(this, "$step%", 14f, Ui.TEXT).apply {
                layoutParams = LinearLayout.LayoutParams(80, LinearLayout.LayoutParams.WRAP_CONTENT)
            })
            val et = Ui.editNumber(this, map[step]?.toString() ?: "")
            et.layoutParams = LinearLayout.LayoutParams(140, LinearLayout.LayoutParams.WRAP_CONTENT)
            fields[step] = et
            row.addView(et)
            root.addView(row)
        }

        root.addView(Ui.text(this, "Фон приложения:", 14f, Ui.TEXT_DIM))
        val spBg = Spinner(this).apply {
            adapter = ArrayAdapter(this@ScreenSettingsActivity,
                android.R.layout.simple_spinner_item, bgStyles).also {
                it.setDropDownViewResource(android.R.layout.simple_spinner_dropdown_item)
            }
            setSelection(bgStyles.indexOf(settings.backgroundStyle).coerceAtLeast(0))
            onItemSelectedListener = object : AdapterView.OnItemSelectedListener {
                override fun onItemSelected(p: AdapterView<*>?, v: View?, pos: Int, id: Long) {
                    settings.backgroundStyle = bgStyles[pos]
                    rootView?.background = Ui.background(this@ScreenSettingsActivity, bgStyles[pos])
                }
                override fun onNothingSelected(p: AdapterView<*>?) {}
            }
        }
        root.addView(spBg)

        root.addView(Ui.accentButton(this, "Сохранить") {
            val newMap = LinkedHashMap<Int, Int>()
            fields.forEach { (step, et) ->
                val v = et.text.toString().toIntOrNull()
                if (v != null) newMap[step] = v.coerceIn(0, 255)
            }
            settings.saveBrightnessMap(newMap)
            settings.autoBrightness = cbAuto.isChecked
            settings.nightModeActionEnabled = cbNightAction.isChecked
            settings.nightBlackoutEnabled = cbNightBlackout.isChecked
            settings.backgroundStyle = bgStyles[spBg.selectedItemPosition]
            finish()
        })

        rootView = Ui.scroll(this, settings.backgroundStyle, root)
        setContentView(rootView)
    }

    override fun onResume() {
        super.onResume()
        rootView?.background = Ui.background(this, app.settings.backgroundStyle)
    }
}
