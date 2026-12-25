package com.scania.gauges

import android.app.Activity
import android.content.Intent
import android.hardware.usb.UsbManager
import android.os.Bundle
import android.widget.*
import com.hoho.android.usbserial.driver.UsbSerialProber

class MainActivity : Activity() {
    private lateinit var store: SignalStore
    private lateinit var repo: TelemetryRepository
    private var esp: EspSerialClient? = null
    private var can: GsUsbCanClient? = null
    private lateinit var list: LinearLayout
    private lateinit var status: TextView

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        store = SignalStore(this)
        repo = TelemetryRepository(store)

        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(24, 24, 24, 24)
        }

        status = TextView(this).apply { text = "USB не подключён" }
        root.addView(status)

        root.addView(Button(this).apply {
            text = "Найти ESP и CANable"
            isAllCaps = false
            setOnClickListener { connectUsb() }
        })

        list = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        root.addView(list)

        setContentView(ScrollView(this).apply { addView(root) })
        refreshList()

        repo.addListener { runOnUiThread { refreshValues() } }
    }

    private fun refreshList() {
        list.removeAllViews()
        store.all().forEach { d ->
            list.addView(Button(this).apply {
                text = "${d.title}  [${d.id}]"
                isAllCaps = false
                setOnClickListener {
                    startActivity(Intent(this@MainActivity, SignalEditorActivity::class.java)
                        .putExtra("id", d.id))
                }
            })
        }
    }

    private fun refreshValues() {
        val sb = StringBuilder()
        store.all().forEach { d ->
            val v = repo.get(d.id)
            if (v != null) {
                sb.append(d.title).append(": ")
                    .append(String.format("%.2f", v)).append(" ")
                    .append(d.unit).append("\n")
            }
        }
        status.text = if (sb.isEmpty()) "Нет данных" else sb.toString()
        repo.sendOverridesToEsp()
    }

    private fun connectUsb() {
        val mgr = getSystemService(USB_SERVICE) as UsbManager

        // ESP CH340 / CP210x и т.п.
        val drivers = UsbSerialProber.getDefaultProber().findAllDrivers(mgr)
        if (drivers.isNotEmpty()) {
            val d = drivers[0]
            if (!mgr.hasPermission(d.device)) {
                mgr.requestPermission(d.device, null)
            } else {
                esp = EspSerialClient()
                if (esp?.open(mgr, d) == true) repo.attachEsp(esp!!)
            }
        }

        // CANable candleLight
        mgr.deviceList.values.forEach { dev ->
            if (dev.vendorId == 0x1D50 && dev.productId == 0x606F) {
                if (!mgr.hasPermission(dev)) {
                    mgr.requestPermission(dev, null)
                } else {
                    can = GsUsbCanClient(mgr)
                    if (can?.open(dev) == true) repo.attachCan(can!!)
                }
            }
        }
    }

    override fun onResume() {
        super.onResume()
        refreshList()
    }

    override fun onDestroy() {
        super.onDestroy()
        esp?.close()
        can?.close()
    }
}