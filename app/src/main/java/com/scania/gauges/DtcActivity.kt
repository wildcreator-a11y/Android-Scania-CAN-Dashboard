package com.scania.gauges

import android.app.Activity
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.view.View
import android.view.ViewGroup
import android.widget.LinearLayout
import android.widget.TextView

class DtcActivity : Activity() {
    private val app: App get() = application as App
    private lateinit var list: LinearLayout
    private lateinit var lampsText: TextView
    private lateinit var dm1TimeText: TextView
    private lateinit var dm2TimeText: TextView
    private val handler = Handler(Looper.getMainLooper())

    private val refresh = object : Runnable {
        override fun run() {
            render()
            handler.postDelayed(this, 500)
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(24, 24, 24, 24)
        }
        root.addView(Ui.text(this, "Ошибки (DM1 / DM2)", 22f, Ui.TEXT))

        lampsText = Ui.text(this, "Лампы: —", 14f, Ui.TEXT_DIM)
        root.addView(lampsText)

        dm1TimeText = Ui.text(this, "DM1 получено: —", 12f, Ui.TEXT_DIM)
        root.addView(dm1TimeText)
        dm2TimeText = Ui.text(this, "DM2 получено: —", 12f, Ui.TEXT_DIM)
        root.addView(dm2TimeText)

        list = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        root.addView(list)

        setContentView(Ui.scroll(this, app.settings.backgroundStyle, root))
    }

    override fun onResume() {
        super.onResume()
        render()
        handler.post(refresh)
    }

    override fun onPause() {
        super.onPause()
        handler.removeCallbacks(refresh)
    }

    private fun render() {
        val store = app.dtcStore
        val l = store.lamps
        lampsText.text = "Лампы: MIL=${l.name(l.mil)}  Red=${l.name(l.red)}  Amber=${l.name(l.amber)}  Protect=${l.name(l.protect)}"
        dm1TimeText.text = "DM1: ${if (store.dm1TimeMs > 0) ageText(store.dm1TimeMs) else "—"}   ошибок: ${store.active().size}"
        dm2TimeText.text = "DM2: ${if (store.dm2TimeMs > 0) ageText(store.dm2TimeMs) else "—"}   сохранённых: ${store.inactive().size}"

        list.removeAllViews()

        list.addView(Ui.text(this, "Активные (DM1)", 16f, Ui.GREEN))
        val active = store.active()
        if (active.isEmpty()) {
            list.addView(Ui.text(this, "нет активных ошибок", 12f, Ui.TEXT_DIM))
        } else {
            active.forEach { list.addView(dtcRow(it)) }
        }

        list.addView(Ui.text(this, "Сохранённые (DM2)", 16f, Ui.TEXT_DIM))
        val inactive = store.inactive()
        if (inactive.isEmpty()) {
            list.addView(Ui.text(this, "нет сохранённых ошибок", 12f, Ui.TEXT_DIM))
        } else {
            inactive.forEach { list.addView(dtcRow(it)) }
        }
    }

    private fun dtcRow(d: DtcStore.Dtc): View {
        val panel = Ui.panel(this)
        panel.addView(Ui.text(this,
            "SPN ${d.spn}  FMI ${d.fmi}  OC ${d.oc}  CM ${d.cm}",
            14f, Ui.TEXT))
        panel.addView(Ui.text(this, "SPN hex: ${d.spnHex()}", 12f, Ui.TEXT_DIM))
        return panel
    }

    private fun ageText(ms: Long): String {
        val age = System.currentTimeMillis() - ms
        return when {
            age < 5000 -> "${age / 1000} с назад"
            age < 60000 -> "${age / 1000} с назад"
            else -> "${age / 60000} мин назад"
        }
    }
}