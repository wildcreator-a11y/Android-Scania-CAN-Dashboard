package com.scania.gauges

import android.app.Activity
import android.content.Intent
import android.os.Bundle
import android.view.View
import android.widget.*

class DataSettingsActivity : Activity() {
    private val app: App get() = application as App
    private var rootView: View? = null
    private lateinit var list: LinearLayout

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(24, 24, 24, 24)
        }
        root.addView(Ui.text(this, "Данные и датчики", 22f, Ui.TEXT))
        list = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        root.addView(list)
        root.addView(Ui.button(this, "Редактор сигналов (сырые данные)") {
            startActivity(Intent(this, RawDataActivity::class.java))
        })
        rootView = Ui.scroll(this, app.settings.backgroundStyle, root)
        setContentView(rootView)
        refresh()
    }

    private fun refresh() {
        list.removeAllViews()
        val modes = listOf("EVENT", "FAST", "SLOW")
        app.store.all().forEach { d ->
            val panel = Ui.panel(this)
            val row = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
            row.addView(Ui.text(this, d.title, 15f, Ui.TEXT).apply {
                layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
            })
            val cb = CheckBox(this).apply {
                text = "Вкл"
                isChecked = d.enabled
                setTextColor(Ui.TEXT)
                setOnCheckedChangeListener { _, v ->
                    d.enabled = v
                    app.store.upsert(d)
                    app.store.save()
                }
            }
            row.addView(cb)
            panel.addView(row)
            val spinner = Spinner(this).apply {
                adapter = ArrayAdapter(this@DataSettingsActivity,
                    android.R.layout.simple_spinner_item, modes).also {
                    it.setDropDownViewResource(android.R.layout.simple_spinner_dropdown_item)
                }
                setSelection(modes.indexOf(d.updateMode).coerceAtLeast(0))
                onItemSelectedListener = object : AdapterView.OnItemSelectedListener {
                    override fun onItemSelected(p: AdapterView<*>?, v: View?, pos: Int, id: Long) {
                        d.updateMode = modes[pos]
                        app.store.upsert(d)
                        app.store.save()
                    }
                    override fun onNothingSelected(p: AdapterView<*>?) {}
                }
            }
            panel.addView(spinner)
            list.addView(panel)
        }
    }

    override fun onResume() {
        super.onResume()
        rootView?.background = Ui.background(this, app.settings.backgroundStyle)
        refresh()
    }
}