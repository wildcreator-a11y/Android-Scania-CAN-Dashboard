package com.scania.gauges

import android.app.Activity
import android.content.Intent
import android.hardware.usb.UsbDevice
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
    private val diag = StringBuilder()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        store = SignalStore(this)
        repo = TelemetryRepository(store)

        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL; setPadding(24, 24, 24, 24)
        }
        status = TextView(this).apply { text = "USB не подключён" }
        root.addView(status)
        root.addView(Button(this).apply {
            text = "Найти ESP и CANable"; isAllCaps = false
            setOnClickListener { connectUsb() }
        })
        root.addView(Button(this).apply {
            text = "CANable: диагностика"; isAllCaps = false
            setOnClickListener { dumpUsb() }
        })
        list = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        root.addView(list)
        setContentView(ScrollView(this).apply { addView(root) })
        refreshList()
        repo.addListener { runOnUiThread { refreshValues() } }
    }

    private fun log(s: String) {
        runOnUiThread {
            diag.append(s).append('\n')
            status.text = diag.toString()
        }
    }

    private fun dumpUsb() {
        val mgr = getSystemService(USB_SERVICE) as UsbManager
        diag.setLength(0)
        log("USB устройств: ${mgr.deviceList.size}")
        mgr.deviceList.values.forEach { d ->
            log("VID=${Integer.toHexString(d.vendorId)} PID=${Integer.toHexString(d.productId)} " +
                    "class=${d.deviceClass} ifaces=${d.interfaceCount} " +
                    "name=${d.deviceName} perm=${mgr.hasPermission(d)}")
            for (i in 0 until d.interfaceCount) {
                val intf = d.getInterface(i)
                log("  intf[$i] id=${intf.id} class=0x${Integer.toHexString(intf.interfaceClass)} " +
                        "eps=${intf.endpointCount}")
            }
        }
    }

    private fun connectUsb() {
        val mgr = getSystemService(USB_SERVICE) as UsbManager
        diag.setLength(0)

        // ESP
        val drivers = UsbSerialProber.getDefaultProber().findAllDrivers(mgr)
        if (drivers.isNotEmpty()) {
            val d = drivers[0]
            if (!mgr.hasPermission(d.device)) {
                log("ESP: запрос разрешения")
                UsbPermissionHelper.request(mgr, d.device, this) { granted ->
                    log("ESP permission=$granted")
                    if (granted) openEsp(mgr, d)
                }
            } else openEsp(mgr, d)
        } else log("ESP (CH340/CP210x) не найден")

        // CANable
        var found = false
        mgr.deviceList.values.forEach { dev ->
            if (dev.vendorId == 0x1D50 && dev.productId == 0x606F) {
                found = true
                if (!mgr.hasPermission(dev)) {
                    log("CANable: запрос разрешения")
                    UsbPermissionHelper.request(mgr, dev, this) { granted ->
                        log("CANable permission=$granted")
                        if (granted) openCanable(mgr, dev)
                    }
                } else openCanable(mgr, dev)
            }
        }
        if (!found) {
            log("CANable 1D50:606F не найден. Список:")
            dumpUsb()
        }
    }

    private fun openEsp(mgr: UsbManager, d: com.hoho.android.usbserial.driver.UsbSerialDriver) {
        esp = EspSerialClient()
        if (esp?.open(mgr, d) == true) { repo.attachEsp(esp!!); log("ESP открыт") }
        else log("ESP не открылся")
    }

    private fun openCanable(mgr: UsbManager, dev: UsbDevice) {
        val client = GsUsbCanClient(mgr)
        client.errorListener = { e -> log("CAN: $e") }
        can = client
        if (client.open(dev)) {
            repo.attachCan(client)
        } else {
            log("CANable не открылся (см. лог выше)")
        }
    }

    private fun refreshList() {
        list.removeAllViews()
        store.all().forEach { d ->
            list.addView(Button(this).apply {
                text = "${d.title}  [${d.id}]"; isAllCaps = false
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
            if (v != null) sb.append(d.title).append(": ")
                .append(String.format("%.2f", v)).append(" ")
                .append(d.unit).append("\n")
        }
        // Не перетираем лог диагностики, если он есть
        if (diag.isEmpty() || sb.isNotEmpty()) {
            val base = if (sb.isEmpty()) "Нет данных" else sb.toString()
            status.text = if (diag.isEmpty()) base else "$base\n---\n$diag"
        }
        repo.sendOverridesToEsp()
    }

    override fun onResume() { super.onResume(); refreshList() }
    override fun onDestroy() { super.onDestroy(); esp?.close(); can?.close() }
}