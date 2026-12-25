package com.scania.gauges

import android.app.Activity
import android.hardware.usb.UsbManager
import android.os.Bundle
import android.widget.*

class DeviceSettingsActivity : Activity() {
    private lateinit var settings: AppSettings
    private lateinit var espList: LinearLayout
    private lateinit var canList: LinearLayout
    private lateinit var bitrateSpinner: Spinner
    private lateinit var cbCan: CheckBox
    private lateinit var tvVin: TextView
    private lateinit var tvDriverCard: TextView

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        settings = AppSettings(this)

        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(24, 24, 24, 24)
        }

        tvVin = TextView(this).apply { text = "VIN: —" }
        tvDriverCard = TextView(this).apply { text = "Карта водителя: —" }
        root.addView(tvVin)
        root.addView(tvDriverCard)

        root.addView(TextView(this).apply { text = "ESP (USB-UART):" })
        espList = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        root.addView(espList)

        root.addView(TextView(this).apply { text = "CANable (gs_usb):" })
        canList = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        root.addView(canList)

        cbCan = CheckBox(this).apply {
            text = "Использовать CANable"
            isChecked = settings.canEnabled
        }
        root.addView(cbCan)

        root.addView(TextView(this).apply { text = "Скорость CAN:" })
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

        root.addView(Button(this).apply {
            text = "Сохранить"; isAllCaps = false
            setOnClickListener {
                settings.canBitrateKbps =
                    bitrateSpinner.selectedItem.toString().toIntOrNull() ?: 250
                settings.canEnabled = cbCan.isChecked
                finish()
            }
        })

        setContentView(ScrollView(this).apply { addView(root) })
        fillDevices()
        refreshTextInfo()
    }

    private fun refreshTextInfo() {
        val textStore = TextInfoStore(this)
        tvVin.text = "VIN: ${textStore.vin.ifEmpty { "—" }}"
        tvDriverCard.text = "Карта водителя: ${textStore.driverCard.ifEmpty { "—" }}"
    }

    private fun fillDevices() {
        val mgr = getSystemService(USB_SERVICE) as UsbManager
        espList.removeAllViews()
        canList.removeAllViews()
        val all = mgr.deviceList.values.toList()
        if (all.isEmpty()) {
            espList.addView(TextView(this).apply { text = "USB-устройств нет" })
            return
        }
        all.forEach { d ->
            val label = "VID=${Integer.toHexString(d.vendorId)} " +
                    "PID=${Integer.toHexString(d.productId)} if=${d.interfaceCount}"
            espList.addView(Button(this).apply {
                text = "$label  [ESP]"
                isAllCaps = false
                setOnClickListener {
                    settings.espVendorId = d.vendorId
                    settings.espProductId = d.productId
                    Toast.makeText(this@DeviceSettingsActivity,
                        "ESP выбран: $label", Toast.LENGTH_SHORT).show()
                }
            })
            canList.addView(Button(this).apply {
                text = "$label  [CAN]"
                isAllCaps = false
                setOnClickListener {
                    settings.canVendorId = d.vendorId
                    settings.canProductId = d.productId
                    Toast.makeText(this@DeviceSettingsActivity,
                        "CAN выбран: $label", Toast.LENGTH_SHORT).show()
                }
            })
        }
    }

    override fun onResume() {
        super.onResume()
        refreshTextInfo()
    }
}