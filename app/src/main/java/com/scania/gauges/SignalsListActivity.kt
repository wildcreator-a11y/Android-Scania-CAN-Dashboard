package com.scania.gauges

import android.app.Activity
import android.content.Intent
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.view.ViewGroup
import android.widget.LinearLayout
import android.widget.TextView

class SignalsListActivity : Activity() {
    private val app: App get() = application as App
    private lateinit var list: LinearLayout
    private val valueViews = HashMap<String, TextView>()
    private val handler = Handler(Looper.getMainLooper())

    private val refreshRunnable = object : Runnable {
        override fun run() {
            updateValues()
            handler.postDelayed(this, 250)
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(24, 24, 24, 24)
        }

        val header = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
        }
        header.addView(Ui.text(this, "Все сигналы", 20f, Ui.TEXT).apply {
            layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
        })
        header.addView(Ui.button(this, "Настройки") {
            startActivity(Intent(this@SignalsListActivity, SettingsActivity::class.java))
        })
        root.addView(header)

        list = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        root.addView(list)

        setContentView(Ui.scroll(this, app.settings.backgroundStyle, root))
        refreshList()
        handler.post(refreshRunnable)
    }

    private fun refreshList() {
        list.removeAllViews()
        valueViews.clear()
        app.store.all().filter { it.enabled }.forEach { d ->
            val panel = Ui.panel(this)
            panel.addView(Ui.text(this, d.title, 14f, Ui.TEXT))
            val tv = Ui.valueText(this, "—", 24f)
            valueViews[d.id] = tv
            panel.addView(tv)
            list.addView(panel)
        }
    }

    private fun updateValues() {
        valueViews.forEach { (id, tv) ->
            val v = app.repo.get(id)
            val def = app.store.byId(id)
            tv.text = if (v != null) String.format("%.1f %s", v, def?.unit ?: "") else "—"
        }
    }

    override fun onResume() {
        super.onResume()
        refreshList()
    }

    override fun onPause() {
        super.onPause()
        handler.removeCallbacks(refreshRunnable)
    }
}