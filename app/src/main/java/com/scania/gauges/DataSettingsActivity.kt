package com.scania.gauges

import android.app.Activity
import android.os.Bundle
import android.widget.*

class DataSettingsActivity : Activity() {
    private lateinit var store: SignalStore
    private lateinit var list: LinearLayout

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        store = SignalStore(this)
        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(24, 24, 24, 24)
        }
        list = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        root.addView(list)
        setContentView(ScrollView(this).apply { addView(root) })
        refresh()
    }

    private fun refresh() {
        list.removeAllViews()
        store.all().forEach { d ->
            val row = LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL
                setPadding(0, 8, 0, 8)
            }
            row.addView(TextView(this).apply {
                text = "${d.title} [${d.id}]"
                layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
            })
            val spinner = Spinner(this).apply {
                adapter = ArrayAdapter(this@DataSettingsActivity,
                    android.R.layout.simple_spinner_item,
                    listOf("EVENT", "FAST", "SLOW")).also {
                    it.setDropDownViewResource(android.R.layout.simple_spinner_dropdown_item)
                }
                setSelection(listOf("EVENT", "FAST", "SLOW").indexOf(d.updateMode).coerceAtLeast(0))
                onItemSelectedListener = object : AdapterView.OnItemSelectedListener {
                    override fun onItemSelected(p: AdapterView<*>?, v: View?, pos: Int, id: Long) {
                        d.updateMode = listOf("EVENT", "FAST", "SLOW")[pos]
                        store.upsert(d)
                        store.save()
                    }
                    override fun onNothingSelected(p: AdapterView<*>?) {}
                }
            }
            row.addView(spinner)
            row.addView(Button(this).apply {
                text = "Правка"; isAllCaps = false
                setOnClickListener {
                    startActivity(android.content.Intent(this@DataSettingsActivity,
                        SignalEditorActivity::class.java).putExtra("id", d.id))
                }
            })
            list.addView(row)
        }
    }

    override fun onResume() {
        super.onResume()
        refresh()
    }
}