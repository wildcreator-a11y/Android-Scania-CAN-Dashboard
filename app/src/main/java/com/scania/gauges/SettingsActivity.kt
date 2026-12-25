package com.scania.gauges

import android.app.Activity
import android.content.Intent
import android.os.Bundle
import android.view.View
import android.widget.LinearLayout

class SettingsActivity : Activity() {
    private val app: App get() = application as App
    private var rootView: View? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(24, 24, 24, 24)
        }
        root.addView(Ui.text(this, "Настройки", 22f, Ui.TEXT))
        root.addView(Ui.button(this, "Устройства (USB / CAN)") {
            startActivity(Intent(this, DeviceSettingsActivity::class.java))
        })
        root.addView(Ui.button(this, "Данные и датчики") {
            startActivity(Intent(this, DataSettingsActivity::class.java))
        })
        root.addView(Ui.button(this, "Экран и внешний вид") {
            startActivity(Intent(this, ScreenSettingsActivity::class.java))
        })
        root.addView(Ui.button(this, "Сырые данные и диагностика") {
            startActivity(Intent(this, RawDataActivity::class.java))
        })
        rootView = Ui.scroll(this, app.settings.backgroundStyle, root)
        setContentView(rootView)
    }

    override fun onResume() {
        super.onResume()
        rootView?.background = Ui.background(this, app.settings.backgroundStyle)
    }
}