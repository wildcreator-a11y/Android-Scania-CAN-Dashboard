package com.scania.gauges

import android.app.Activity
import android.os.Bundle
import android.view.View
import android.widget.*

class SignalEditorActivity : Activity() {
    private val app: App get() = application as App
    private var rootView: View? = null
    private var existingId: String? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val id = intent.getStringExtra("id")
        existingId = id
        val def = id?.let { app.store.byId(it) } ?: SignalDef()

        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL; setPadding(24, 24, 24, 24)
        }
        root.addView(Ui.text(this, if (existingId == null) "Новый сигнал" else "Редактирование", 22f, Ui.TEXT))

        fun label(s: String) { root.addView(Ui.text(this, s, 13f, Ui.TEXT_DIM)) }

        label("Название"); val etTitle = Ui.edit(this, def.title); root.addView(etTitle)

        label("Источник")
        val spSource = Spinner(this).apply {
            adapter = ArrayAdapter(this@SignalEditorActivity,
                android.R.layout.simple_spinner_item, listOf("CAN", "ESP"))
            setSelection(if (def.source == "ESP") 1 else 0)
        }
        root.addView(spSource)

        label("ESP key"); val etEspKey = Ui.edit(this, def.espKey); root.addView(etEspKey)
        label("CAN ID (hex)"); val etCanId = Ui.edit(this, Integer.toHexString(def.canId)); root.addView(etCanId)
        label("Start byte"); val etStart = Ui.editNumber(this, def.startByte.toString()); root.addView(etStart)
        label("Length (байт)"); val etLen = Ui.editNumber(this, def.length.toString()); root.addView(etLen)

        val cbLe = CheckBox(this).apply {
            text = "Little endian"; isChecked = def.littleEndian; setTextColor(Ui.TEXT)
        }
        root.addView(cbLe)

        label("Scale (CAN decode)"); val etScale = Ui.editNumber(this, def.scale.toString()); root.addView(etScale)
        label("Offset (CAN decode)"); val etOffset = Ui.editNumber(this, def.offset.toString()); root.addView(etOffset)
        label("Unit (физическая)"); val etUnit = Ui.edit(this, def.unit); root.addView(etUnit)

        label("Selector byte (-1 = нет)"); val etSelByte = Ui.editNumber(this, def.selectorByte.toString()); root.addView(etSelByte)
        label("Selector value (hex)"); val etSelVal = Ui.edit(this, Integer.toHexString(def.selectorValue)); root.addView(etSelVal)
        label("Bit start (-1 = нет)"); val etBitStart = Ui.editNumber(this, def.bitStart.toString()); root.addView(etBitStart)
        label("Bit length"); val etBitLen = Ui.editNumber(this, def.bitLength.toString()); root.addView(etBitLen)

        label("Режим обновления")
        val spMode = Spinner(this).apply {
            adapter = ArrayAdapter(this@SignalEditorActivity,
                android.R.layout.simple_spinner_item, listOf("EVENT", "FAST", "SLOW"))
            setSelection(listOf("EVENT", "FAST", "SLOW").indexOf(def.updateMode).coerceAtLeast(0))
        }
        root.addView(spMode)

        // --- Дисплей ---
        root.addView(Ui.text(this, "Отображение", 18f, Ui.TEXT))

        label("Знаков после запятой (0-3)")
        val etDecimals = Ui.editNumber(this, def.decimals.toString()); root.addView(etDecimals)

        label("Единица отображения (пусто = unit)")
        val etDispUnit = Ui.edit(this, def.displayUnit); root.addView(etDispUnit)

        label("Множитель преобразования (бар→кПа = 100)")
        val etDispScale = Ui.editNumber(this, def.displayScale.toString()); root.addView(etDispScale)

        label("Смещение преобразования")
        val etDispOffset = Ui.editNumber(this, def.displayOffset.toString()); root.addView(etDispOffset)

        label("Тип преобразования")
        val convTypes = listOf("NONE", "LINEAR", "FUEL_L100KM")
        val spConv = Spinner(this).apply {
            adapter = ArrayAdapter(this@SignalEditorActivity,
                android.R.layout.simple_spinner_item, convTypes)
            setSelection(convTypes.indexOf(def.conversionType).coerceAtLeast(0))
        }
        root.addView(spConv)

        label("Зависимость для FUEL_L100KM (id, напр. can.speed)")
        val etConvDep = Ui.edit(this, def.conversionDep); root.addView(etConvDep)

        // --- TLM ---
        root.addView(Ui.text(this, "TLM (отправка в ESP)", 18f, Ui.TEXT))
        label("TLM имя")
        val etTlmName = Ui.edit(this, def.tlmName); root.addView(etTlmName)
        val cbSendEsp = CheckBox(this).apply {
            text = "Отправлять в ESP"; isChecked = def.sendToEsp; setTextColor(Ui.TEXT)
        }
        root.addView(cbSendEsp)

        val cbEnabled = CheckBox(this).apply {
            text = "Включён"; isChecked = def.enabled; setTextColor(Ui.TEXT)
        }
        root.addView(cbEnabled)

        root.addView(Ui.accentButton(this, "Сохранить") {
            val d = SignalDef(
                id = existingId ?: ("sig." + System.currentTimeMillis()),
                title = etTitle.text.toString(),
                source = spSource.selectedItem.toString(),
                espKey = etEspKey.text.toString(),
                canId = parseHex(etCanId.text.toString()),
                startByte = etStart.text.toString().toIntOrNull() ?: 0,
                length = etLen.text.toString().toIntOrNull() ?: 1,
                littleEndian = cbLe.isChecked,
                scale = etScale.text.toString().toFloatOrNull() ?: 1f,
                offset = etOffset.text.toString().toFloatOrNull() ?: 0f,
                unit = etUnit.text.toString(),
                selectorByte = etSelByte.text.toString().toIntOrNull() ?: -1,
                selectorValue = parseHex(etSelVal.text.toString()),
                bitStart = etBitStart.text.toString().toIntOrNull() ?: -1,
                bitLength = etBitLen.text.toString().toIntOrNull() ?: 0,
                updateMode = spMode.selectedItem.toString(),
                enabled = cbEnabled.isChecked,
                tlmName = etTlmName.text.toString().trim(),
                sendToEsp = cbSendEsp.isChecked,
                decimals = (etDecimals.text.toString().toIntOrNull() ?: 1).coerceIn(0, 4),
                displayUnit = etDispUnit.text.toString(),
                displayScale = etDispScale.text.toString().toFloatOrNull() ?: 1f,
                displayOffset = etDispOffset.text.toString().toFloatOrNull() ?: 0f,
                conversionType = spConv.selectedItem.toString(),
                conversionDep = etConvDep.text.toString().trim()
            )
            app.store.upsert(d); app.store.save(); finish()
        })

        if (existingId != null) {
            root.addView(Ui.button(this, "Удалить") {
                app.store.remove(existingId!!); finish()
            })
        }

        rootView = Ui.scroll(this, app.settings.backgroundStyle, root)
        setContentView(rootView)
    }

    private fun parseHex(s: String): Int =
        s.trim().replace("0x", "").replace("0X", "").toIntOrNull(16) ?: 0

    override fun onResume() {
        super.onResume()
        rootView?.background = Ui.background(this, app.settings.backgroundStyle)
    }
}