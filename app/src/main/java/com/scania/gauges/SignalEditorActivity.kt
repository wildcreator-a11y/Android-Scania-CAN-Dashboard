package com.scania.gauges

import android.app.Activity
import android.os.Bundle
import android.text.InputType
import android.widget.Button
import android.widget.EditText
import android.widget.LinearLayout

class SignalEditorActivity : Activity() {
    private lateinit var store: SignalStore
    private lateinit var def: SignalDef

    private lateinit var etTitle: EditText
    private lateinit var etSource: EditText
    private lateinit var etEspKey: EditText
    private lateinit var etCanId: EditText
    private lateinit var etStart: EditText
    private lateinit var etLen: EditText
    private lateinit var etScale: EditText
    private lateinit var etOffset: EditText
    private lateinit var etUnit: EditText
    private lateinit var etSelByte: EditText
    private lateinit var etSelVal: EditText

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        store = SignalStore(this)

        val id = intent.getStringExtra("id")
        def = id?.let { store.byId(it) } ?: SignalDef()

        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(24, 24, 24, 24)
        }

        etTitle = add(root, "Название", def.title)
        etSource = add(root, "Источник (ESP/CAN)", def.source)
        etEspKey = add(root, "ESP key", def.espKey)
        etCanId = add(root, "CAN ID (hex)", Integer.toHexString(def.canId))
        etStart = add(root, "Start byte", def.startByte.toString())
        etLen = add(root, "Length", def.length.toString())
        etScale = add(root, "Scale", def.scale.toString())
        etOffset = add(root, "Offset", def.offset.toString())
        etUnit = add(root, "Unit", def.unit)
        etSelByte = add(root, "Selector byte (-1 нет)", def.selectorByte.toString())
        etSelVal = add(root, "Selector value", def.selectorValue.toString())

        root.addView(Button(this).apply {
            text = "Сохранить"
            isAllCaps = false
            setOnClickListener { save() }
        })

        setContentView(root)
    }

    private fun add(root: LinearLayout, hint: String, value: String): EditText {
        val e = EditText(this).apply {
            this.hint = hint
            setText(value)
            inputType = InputType.TYPE_CLASS_TEXT
        }
        root.addView(e)
        return e
    }

    private fun save() {
        if (def.id.isEmpty()) def.id = "sig.${System.currentTimeMillis()}"

        def.title = etTitle.text.toString()
        def.source = etSource.text.toString().trim().uppercase()
        def.espKey = etEspKey.text.toString().trim()
        def.canId = etCanId.text.toString()
            .replace("0x", "").replace("0X", "")
            .toIntOrNull(16) ?: 0
        def.startByte = etStart.text.toString().toIntOrNull() ?: 0
        def.length = etLen.text.toString().toIntOrNull() ?: 1
        def.scale = etScale.text.toString().toFloatOrNull() ?: 1f
        def.offset = etOffset.text.toString().toFloatOrNull() ?: 0f
        def.unit = etUnit.text.toString()
        def.selectorByte = etSelByte.text.toString().toIntOrNull() ?: -1
        def.selectorValue = etSelVal.text.toString().toIntOrNull() ?: 0

        store.upsert(def)
        store.save()
        finish()
    }
}