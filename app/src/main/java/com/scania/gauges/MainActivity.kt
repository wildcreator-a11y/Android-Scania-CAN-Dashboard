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
    private lateinit var settings: AppSettings
    private var esp: EspSerialClient? = null
    private var can: GsUsbCanClient? = null
    private lateinit var list: LinearLayout
    private lateinit var status: TextView
    private val diag = StringBuilder()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        store = SignalStore(this)
        repo = TelemetryRepository(store)
        settings = AppSettings(this)

        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(24, 24, 24, 24)
        }
        status = TextView(this).apply { text = "USB не подключён" }
        root.addView(status)

        root.addView(Button(this).apply {
            text = "Найти ESP и CANable"; isAllCaps = false
            setOnClickListener { connectUsb() }
        })
        root.addView(Button(this).apply {
            text = "Настройки USB/CAN"; isAllCaps = false
            setOnClickListener {
                startActivity(Intent(this@MainActivity, SettingsActivity::class.java))
            }
        })
        root.addView(Button(this).apply {
            text = "USB: диагностика"; isAllCaps = false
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

        // ESP по VID/PID из настроек
        var espDev: UsbDevice? = null
        mgr.deviceList.values.forEach { dev ->
            if (dev.vendorId == settings.espVendorId && dev.productId == settings.espProductId)
                espDev = dev
        }
        if (espDev == null) {
            log("ESP ${Integer.toHexString(settings.espVendorId)}:${Integer.toHexString(settings.espProductId)} не найден")
        } else {
            val dev = espDev!!
            if (!mgr.hasPermission(dev)) {
                log("ESP: запрос разрешения")
                UsbPermissionHelper.request(mgr, dev, this) { granted ->
                    log("ESP permission=$granted")
                    if (granted) openEsp(mgr, dev)
                }
            } else openEsp(mgr, dev)
        }

        // CANable по VID/PID из настроек
        if (settings.canEnabled) {
            var canDev: UsbDevice? = null
            mgr.deviceList.values.forEach { dev ->
                if (dev.vendorId == settings.canVendorId && dev.productId == settings.canProductId)
                    canDev = dev
            }
            if (canDev == null) {
                log("CANable ${Integer.toHexString(settings.canVendorId)}:${Integer.toHexString(settings.canProductId)} не найден")
                dumpUsb()
            } else {
                val dev = canDev!!
                if (!mgr.hasPermission(dev)) {
                    log("CANable: запрос разрешения")
                    UsbPermissionHelper.request(mgr, dev, this) { granted ->
                        log("CANable permission=$granted")
                        if (granted) openCanable(mgr, dev)
                    }
                } else openCanable(mgr, dev)
            }
        }
    }

    private fun openEsp(mgr: UsbManager, dev: UsbDevice) {
        val drivers = UsbSerialProber.getDefaultProber().findAllDrivers(mgr)
        val drv = drivers.firstOrNull { it.device == dev }
        if (drv == null) {
            log("ESP: драйвер не найден")
            return
        }
        esp = EspSerialClient()
        if (esp?.open(mgr, drv) == true) {
            repo.attachEsp(esp!!)
            log("ESP открыт")
        } else log("ESP не открылся")
    }

    private fun openCanable(mgr: UsbManager, dev: UsbDevice) {
        val client = GsUsbCanClient(mgr, settings.canBrp())
        client.errorListener = { e -> log("CAN: $e") }
        can = client
        if (client.open(dev)) {
            repo.attachCan(client)
            log("CANable запущен на ${settings.canBitrateKbps} кбит/с, brp=${settings.canBrp()}")
        } else {
            log("CANable не открылся (см. лог выше)")
        }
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
        val base = if (sb.isEmpty()) "Нет данных" else sb.toString()
        status.text = if (diag.isEmpty()) base else "$base\n---\n$diag"
        repo.sendOverridesToEsp()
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