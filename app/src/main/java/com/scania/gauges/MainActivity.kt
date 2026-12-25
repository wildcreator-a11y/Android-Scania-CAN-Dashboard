package com.scania.gauges

import android.app.Activity
import android.content.Intent
import android.hardware.usb.UsbDevice
import android.hardware.usb.UsbManager
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.widget.*
import com.hoho.android.usbserial.driver.UsbSerialProber
import kotlin.math.abs

class MainActivity : Activity() {
    private lateinit var store: SignalStore
    private lateinit var repo: TelemetryRepository
    private lateinit var settings: AppSettings
    private lateinit var textStore: TextInfoStore
    private lateinit var brightness: BrightnessController
    private var esp: EspSerialClient? = null
    private var can: GsUsbCanClient? = null
    private lateinit var list: LinearLayout
    private lateinit var status: TextView
    private val diag = StringBuilder()
    private val handler = Handler(Looper.getMainLooper())
    private var lastAppliedBrightness = -1
    private var lastIllPercent = -1
    private var lastBrightnessApplyMs = 0L
    private val refreshRunnable = object : Runnable {
        override fun run() {
            refreshValues()
            applyAutoBrightness()
            handler.postDelayed(this, 500)
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        store = SignalStore(this)
        repo = TelemetryRepository(store)
        settings = AppSettings(this)
        textStore = TextInfoStore(this)
        brightness = BrightnessController(this)
        repo.attachTextParser(TextInfoParser(textStore))

        val svcIntent = Intent(this, CanForegroundService::class.java)
        if (Build.VERSION.SDK_INT >= 26) startForegroundService(svcIntent)
        else startService(svcIntent)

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
            text = "Настройки устройств"; isAllCaps = false
            setOnClickListener {
                startActivity(Intent(this@MainActivity, DeviceSettingsActivity::class.java))
            }
        })
        root.addView(Button(this).apply {
            text = "Настройки данных/датчиков"; isAllCaps = false
            setOnClickListener {
                startActivity(Intent(this@MainActivity, DataSettingsActivity::class.java))
            }
        })
        root.addView(Button(this).apply {
            text = "Настройки экрана"; isAllCaps = false
            setOnClickListener {
                startActivity(Intent(this@MainActivity, ScreenSettingsActivity::class.java))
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
        handler.post(refreshRunnable)
    }

    private fun applyAutoBrightness() {
        if (!settings.autoBrightness) return
        val ill = repo.get("esp.ill_pct") ?: return
        if (repo.ageMs("esp.ill_pct") > 5000) return
        val p = ill.toInt().coerceIn(0, 100)

        // Обновляем только если Scania % реально изменился
        if (p == lastIllPercent) return

        val map = settings.brightnessMap()
        if (map.isEmpty()) return

        // Берём ближайшую ступень (или точное совпадение)
        val step = map.keys.minByOrNull { abs(it - p) } ?: return
        val target = map[step] ?: return

        val now = System.currentTimeMillis()
        if (now - lastBrightnessApplyMs < 500) return
        if (lastAppliedBrightness >= 0 && abs(target - lastAppliedBrightness) < 3) {
            lastIllPercent = p
            return
        }

        brightness.setBrightnessRaw(target)
        lastAppliedBrightness = target
        lastIllPercent = p
        lastBrightnessApplyMs = now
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
        }
    }

    private fun connectUsb() {
        val mgr = getSystemService(USB_SERVICE) as UsbManager
        diag.setLength(0)

        var espDev: UsbDevice? = null
        if (settings.espVendorId >= 0) {
            mgr.deviceList.values.forEach { dev ->
                if (dev.vendorId == settings.espVendorId && dev.productId == settings.espProductId)
                    espDev = dev
            }
        }
        if (espDev == null) {
            log("ESP не выбран в настройках устройств")
        } else {
            val dev = espDev!!
            if (!mgr.hasPermission(dev)) {
                UsbPermissionHelper.request(mgr, dev, this) { granted ->
                    if (granted) openEsp(mgr, dev)
                }
            } else openEsp(mgr, dev)
        }

        if (settings.canEnabled && settings.canVendorId >= 0) {
            var canDev: UsbDevice? = null
            mgr.deviceList.values.forEach { dev ->
                if (dev.vendorId == settings.canVendorId && dev.productId == settings.canProductId)
                    canDev = dev
            }
            if (canDev == null) {
                log("CANable не выбран в настройках устройств")
            } else {
                val dev = canDev!!
                if (!mgr.hasPermission(dev)) {
                    UsbPermissionHelper.request(mgr, dev, this) { granted ->
                        if (granted) openCanable(mgr, dev)
                    }
                } else openCanable(mgr, dev)
            }
        }
    }

    private fun openEsp(mgr: UsbManager, dev: UsbDevice) {
        val drivers = UsbSerialProber.getDefaultProber().findAllDrivers(mgr)
        val drv = drivers.firstOrNull { it.device == dev }
        if (drv == null) { log("ESP: драйвер не найден"); return }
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
            log("CANable не открылся")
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
        repo.sendOverridesToEsp(settings.espTxIntervalMs)
    }

    override fun onResume() {
        super.onResume()
        refreshList()
    }

    override fun onDestroy() {
        super.onDestroy()
        handler.removeCallbacks(refreshRunnable)
        esp?.close()
        can?.close()
    }
}