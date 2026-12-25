package com.scania.gauges

import android.app.Activity
import android.os.Bundle
import android.text.InputType
import android.widget.*

class SettingsActivity : Activity() {
    private lateinit var settings: AppSettings

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        settings = AppSettings(this)

        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(24, 24, 24, 24)
        }

        val etEspVid = add(root, "ESP VID (hex)", Integer.toHexString(settings.espVendorId))
        val etEspPid = add(root, "ESP PID (hex)", Integer.toHexString(settings.espProductId))
        val etCanVid = add(root, "CAN VID (hex)", Integer.toHexString(settings.canVendorId))
        val etCanPid = add(root, "CAN PID (hex)", Integer.toHexString(settings.canProductId))
        val etBitrate = add(root, "CAN кбит/с (125/250/500/1000)",
            settings.canBitrateKbps.toString())

        val cbCan = CheckBox(this).apply {
            text = "Использовать CANable"
            isChecked = settings.canEnabled
        }
        root.addView(cbCan)

        root.addView(Button(this).apply {
            text = "Сохранить"
            isAllCaps = false
            setOnClickListener {
                settings.espVendorId = parseHex(etEspVid.text.toString(), 0x1A86)
                settings.espProductId = parseHex(etEspPid.text.toString(), 0x7523)
                settings.canVendorId = parseHex(etCanVid.text.toString(), 0x1D50)
                settings.canProductId = parseHex(etCanPid.text.toString(), 0x606F)
                settings.canBitrateKbps =
                    etBitrate.text.toString().toIntOrNull()
                        ?.takeIf { it in listOf(125, 250, 500, 1000) } ?: 250
                settings.canEnabled = cbCan.isChecked
                finish()
            }
        })

        setContentView(ScrollView(this).apply { addView(root) })
    }

    private fun parseHex(s: String, def: Int): Int =
        s.trim().replace("0x", "").replace("0X", "").toIntOrNull(16) ?: def

    private fun add(root: LinearLayout, hint: String, value: String): EditText {
        root.addView(TextView(this).apply { text = hint })
        return EditText(this).apply {
            setText(value)
            inputType = InputType.TYPE_CLASS_TEXT
        }.also { root.addView(it) }
    }
}