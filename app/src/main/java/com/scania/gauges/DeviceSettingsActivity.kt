package com.scania.gauges

import android.app.Activity
import android.hardware.usb.UsbManager
import android.os.Bundle
import android.view.View
import android.widget.*

class DeviceSettingsActivity : Activity() {
    private val app: App get() = application as App
    private var rootView: View? = null
    private lateinit var espList: LinearLayout
    private lateinit var canList: LinearLayout
    private lateinit var bitrateSpinner: Spinner
    private lateinit var cbCan: CheckBox
    private lateinit var tvVin: TextView
    private lateinit var tvDriverCard: TextView

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val settings = app.settings
        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(24, 24, 24, 24)
        }
        root.addView(Ui.text(this, "Устройства", 22f, Ui.TEXT))
        tvVin = Ui.text(this, "VIN: —", 14f, Ui.TEXT_DIM)
        tvDriverCard = Ui.text(this, "Карта водителя: —", 14f, Ui.TEXT_DIM)
        root.addView(tvVin)
        root.addView(tvDriverCard)

        root.addView(Ui.text(this, "ESP (USB-UART):", 16f, Ui.TEXT))
        espList = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        root.addView(espList)

        root.addView(Ui.text(this, "CANable (gs_usb):", 16f, Ui.TEXT))
        canList = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        root.addView(canList)

        cbCan = CheckBox(this).apply {
            text = "Использовать CANable"
            isChecked = settings.canEnabled
            setTextColor(Ui.TEXT)
        }
        root.addView(cbCan)

        root.addView(Ui.text(this, "Скорость CAN (кбит/с):", 16f, Ui.TEXT))
        bitrateSpinner = Spinner(this).apply {
            adapter = ArrayAdapter(this@DeviceSettingsActivity,
                android.R.layout.simple_spinner_item,
                listOf("125", "250", "500", "1000")).also {
                it.setDropDownViewResource(android.R.layout.simple_spinner_dropdown_item)
            }
            setSelection(listOf(125, 250, 500, 1000)
                .indexOf(settings.canBitrateKbps).coerceAtLeast(0))
        }
        root.addView(bitrateSpinner)

        root.addView(Ui.accentButton(this, "Сохранить и подключиться") {
            settings.canBitrateKbps =
                bitrateSpinner.selectedItem.toString().toIntOrNull() ?: 250
            settings.canEnabled = cbCan.isChecked
            getSharedPreferences("scania_flags", MODE_PRIVATE)
                .edit().putBoolean("reconnect", true).apply()
            finish()
        })
        root.addView(Ui.button(this, "Сохранить без переподключения") {
            settings.canBitrateKbps =
                bitrateSpinner.selectedItem.toString().toIntOrNull() ?: 250
            settings.canEnabled = cbCan.isChecked
            finish()
        })

        rootView = Ui.scroll(this, settings.backgroundStyle, root)
        setContentView(rootView)
        fillDevices()
        refreshTextInfo()
    }

    private fun refreshTextInfo() {
        val textStore = app.textStore
        tvVin.text = "VIN: ${textStore.vin.ifEmpty { "—" }}"
        tvDriverCard.text = "Карта водителя: ${textStore.driverCard.ifEmpty { "—" }}"
    }

    private fun fillDevices() {
        val settings = app.settings
        val mgr = getSystemService(USB_SERVICE) as UsbManager
        espList.removeAllViews()
        canList.removeAllViews()
        val all = mgr.deviceList.values.toList()
        if (all.isEmpty()) {
            espList.addView(Ui.text(this, "USB-устройств нет", 14f, Ui.TEXT_DIM))
            return
        }
        all.forEach { d ->
            val name = listOfNotNull(d.productName, d.manufacturerName)
                .joinToString(" / ").ifEmpty { "USB device" }
            val label = "$name  (${Integer.toHexString(d.vendorId)}:${Integer.toHexString(d.productId)})"
            val espSelected = d.vendorId == settings.espVendorId && d.productId == settings.espProductId
            val canSelected = d.vendorId == settings.canVendorId && d.productId == settings.canProductId

            espList.addView(Ui.button(this, (if (espSelected) "✓ " else "") + label) {
                settings.espVendorId = d.vendorId
                settings.espProductId = d.productId
                fillDevices()
            })
            canList.addView(Ui.button(this, (if (canSelected) "✓ " else "") + label) {
                settings.canVendorId = d.vendorId
                settings.canProductId = d.productId
                fillDevices()
            })
        }
    }

    override fun onResume() {
        super.onResume()
        rootView?.background = Ui.background(this, app.settings.backgroundStyle)
        refreshTextInfo()
    }
}