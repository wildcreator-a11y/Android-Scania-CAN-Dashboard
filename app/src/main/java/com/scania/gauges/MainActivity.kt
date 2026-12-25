package com.scania.gauges

import android.app.Activity
import android.content.Intent
import android.hardware.usb.UsbDevice
import android.hardware.usb.UsbManager
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.view.View
import android.widget.LinearLayout
import android.widget.TextView
import com.hoho.android.usbserial.driver.UsbSerialProber
import kotlin.math.abs

class MainActivity : Activity() {
    private val app: App get() = application as App
    private lateinit var store: SignalStore
    private lateinit var repo: TelemetryRepository
    private lateinit var settings: AppSettings
    private lateinit var brightness: BrightnessController
    private var esp: EspSerialClient? = null
    private var can: GsUsbCanClient? = null
    private lateinit var statusView: TextView
    private lateinit var list: LinearLayout
    private var rootView: View? = null
    private val valueViews = HashMap<String, TextView>()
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
        store = app.store
        repo = app.repo
        settings = app.settings
        brightness = app.brightness

        val svcIntent = Intent(this, CanForegroundService::class.java)
        if (Build.VERSION.SDK_INT >= 26) startForegroundService(svcIntent)
        else startService(svcIntent)

        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(24, 24, 24, 24)
        }

        statusView = Ui.text(this, "USB не подключён", 14f, Ui.TEXT)
        root.addView(statusView)

        val btnRow = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        btnRow.addView(Ui.accentButton(this, "Подключить") { connectUsb() })
        btnRow.addView(Ui.button(this, "Настройки") {
            startActivity(Intent(this@MainActivity, SettingsActivity::class.java))
        })
        root.addView(btnRow)

        list = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        root.addView(list)

        rootView = Ui.scroll(this, settings.backgroundStyle, root)
        setContentView(rootView)
        refreshList()
        handler.post(refreshRunnable)
    }

    override fun onResume() {
        super.onResume()
        rootView?.background = Ui.background(this, settings.backgroundStyle)
        refreshList()
    }

    private fun applyAutoBrightness() {
        if (!settings.autoBrightness) return
        val ill = repo.get("esp.ill_pct") ?: return
        if (repo.ageMs("esp.ill_pct") > 5000) return
        val p = ill.toInt().coerceIn(0, 100)
        if (p == lastIllPercent) return
        val map = settings.brightnessMap()
        if (map.isEmpty()) return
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

    private fun connectUsb() {
        val mgr = getSystemService(USB_SERVICE) as UsbManager
        val diag = StringBuilder()
        diag.append("Поиск устройств...\n")

        var espDev: UsbDevice? = null
        if (settings.espVendorId >= 0) {
            mgr.deviceList.values.forEach { dev ->
                if (dev.vendorId == settings.espVendorId && dev.productId == settings.espProductId)
                    espDev = dev
            }
        }
        if (espDev == null) {
            diag.append("ESP не выбран в настройках устройств\n")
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
                diag.append("CANable не выбран в настройках устройств\n")
            } else {
                val dev = canDev!!
                if (!mgr.hasPermission(dev)) {
                    UsbPermissionHelper.request(mgr, dev, this) { granted ->
                        if (granted) openCanable(mgr, dev)
                    }
                } else openCanable(mgr, dev)
            }
        }
        statusView.text = diag.toString()
    }

    private fun openEsp(mgr: UsbManager, dev: UsbDevice) {
        val drivers = UsbSerialProber.getDefaultProber().findAllDrivers(mgr)
        val drv = drivers.firstOrNull { it.device == dev }
        if (drv == null) { statusView.text = "ESP: драйвер не найден"; return }
        esp = EspSerialClient()
        if (esp?.open(mgr, drv) == true) {
            repo.attachEsp(esp!!)
            statusView.text = "ESP открыт"
        } else statusView.text = "ESP не открылся"
    }

    private fun openCanable(mgr: UsbManager, dev: UsbDevice) {
        val client = GsUsbCanClient(mgr, settings.canBrp())
        client.errorListener = { }
        can = client
        if (client.open(dev)) {
            repo.attachCan(client)
            statusView.text = "CANable запущен на ${settings.canBitrateKbps} кбит/с"
        } else {
            statusView.text = "CANable не открылся"
        }
    }

    private fun refreshList() {
        list.removeAllViews()
        valueViews.clear()
        store.all().filter { it.enabled }.forEach { d ->
            val panel = Ui.panel(this)
            panel.addView(Ui.text(this, d.title, 14f, Ui.TEXT))
            val tv = Ui.valueText(this, "—", 24f)
            valueViews[d.id] = tv
            panel.addView(tv)
            list.addView(panel)
        }
    }

    private fun refreshValues() {
        valueViews.forEach { (id, tv) ->
            val v = repo.get(id)
            val def = store.byId(id)
            tv.text = if (v != null) String.format("%.1f %s", v, def?.unit ?: "") else "—"
        }
        repo.sendOverridesToEsp(settings.espTxIntervalMs)
    }

    override fun onDestroy() {
        super.onDestroy()
        handler.removeCallbacks(refreshRunnable)
        esp?.close()
        can?.close()
    }
}