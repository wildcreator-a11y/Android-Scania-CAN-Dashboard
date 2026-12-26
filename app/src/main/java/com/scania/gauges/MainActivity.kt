package com.scania.gauges

import android.app.Activity
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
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
    private var lastListVersion = -1L

    private val refreshRunnable = object : Runnable {
        override fun run() {
            refreshValues()
            applyAutoBrightness()
            updateStatus()
            handler.postDelayed(this, 500)
        }
    }

    private val usbReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context?, intent: Intent?) {
            when (intent?.action) {
                UsbManager.ACTION_USB_DEVICE_ATTACHED -> {
                    val dev = intent.getParcelableExtra<UsbDevice>(UsbManager.EXTRA_DEVICE)
                    if (dev != null) handleAttach(dev)
                }
                UsbManager.ACTION_USB_DEVICE_DETACHED -> {
                    val dev = intent.getParcelableExtra<UsbDevice>(UsbManager.EXTRA_DEVICE)
                    if (dev != null) handleDetach(dev)
                }
            }
            updateStatus()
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

        statusView = Ui.text(this, "", 14f, Ui.TEXT_DIM)
        root.addView(statusView)

        root.addView(Ui.button(this, "Настройки") {
            startActivity(Intent(this@MainActivity, SettingsActivity::class.java))
        })

        list = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        root.addView(list)

        rootView = Ui.scroll(this, settings.backgroundStyle, root)
        setContentView(rootView)
        refreshList()
        registerUsbReceiver()
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        if (intent.action == UsbManager.ACTION_USB_DEVICE_ATTACHED) {
            val dev = intent.getParcelableExtra<UsbDevice>(UsbManager.EXTRA_DEVICE)
            if (dev != null) handleAttach(dev)
        }
    }

    override fun onResume() {
        super.onResume()
        rootView?.background = Ui.background(this, settings.backgroundStyle)
        refreshListIfChanged()

        val flags = getSharedPreferences("scania_flags", MODE_PRIVATE)
        if (flags.getBoolean("reconnect", false)) {
            flags.edit().putBoolean("reconnect", false).apply()
            disconnectAll()
            manualConnect()
        } else if (esp == null || (can == null && settings.canEnabled)) {
            autoConnect()
        }
        updateStatus()

        handler.removeCallbacks(refreshRunnable)
        handler.post(refreshRunnable)
    }

    override fun onPause() {
        super.onPause()
        handler.removeCallbacks(refreshRunnable)
    }

    override fun onDestroy() {
        super.onDestroy()
        handler.removeCallbacks(refreshRunnable)
        try { unregisterReceiver(usbReceiver) } catch (_: Exception) {}
        disconnectAll()
    }

    private fun registerUsbReceiver() {
        val filter = IntentFilter().apply {
            addAction(UsbManager.ACTION_USB_DEVICE_ATTACHED)
            addAction(UsbManager.ACTION_USB_DEVICE_DETACHED)
        }
        registerReceiver(usbReceiver, filter)
    }

    private fun handleAttach(dev: UsbDevice) {
        if (dev.vendorId == settings.espVendorId && dev.productId == settings.espProductId) {
            esp?.close()
            esp = null
        }
        if (dev.vendorId == settings.canVendorId && dev.productId == settings.canProductId) {
            can?.close()
            can = null
        }
        manualConnect()
    }

    private fun handleDetach(dev: UsbDevice) {
        if (dev.vendorId == settings.espVendorId && dev.productId == settings.espProductId) {
            esp?.close()
            esp = null
        }
        if (dev.vendorId == settings.canVendorId && dev.productId == settings.canProductId) {
            can?.close()
            can = null
        }
    }

    private fun updateStatus() {
        val e = if (esp != null) "ESP: OK" else "ESP: —"
        val c = if (can != null) "CAN: OK" else "CAN: —"
        statusView.text = "$e   $c"
        statusView.setTextColor(if (esp != null && can != null) Ui.GREEN else Ui.TEXT_DIM)
    }

    private fun autoConnect() {
        val needEsp = esp == null && settings.espVendorId >= 0
        val needCan = can == null && settings.canEnabled && settings.canVendorId >= 0
        if (!needEsp && !needCan) return

        val mgr = getSystemService(USB_SERVICE) as UsbManager
        val devices = mgr.deviceList.values.toList()

        if (needEsp) {
            val dev = devices.firstOrNull {
                it.vendorId == settings.espVendorId && it.productId == settings.espProductId
            }
            if (dev != null && mgr.hasPermission(dev)) openEsp(mgr, dev)
        }
        if (needCan) {
            val dev = devices.firstOrNull {
                it.vendorId == settings.canVendorId && it.productId == settings.canProductId
            }
            if (dev != null && mgr.hasPermission(dev)) openCanable(mgr, dev)
        }
    }

    private fun manualConnect() {
        val mgr = getSystemService(USB_SERVICE) as UsbManager
        if (esp == null && settings.espVendorId >= 0) {
            val dev = mgr.deviceList.values.firstOrNull {
                it.vendorId == settings.espVendorId && it.productId == settings.espProductId
            }
            if (dev != null) {
                if (mgr.hasPermission(dev)) openEsp(mgr, dev)
                else UsbPermissionHelper.request(mgr, dev, this) { granted ->
                    if (granted) openEsp(mgr, dev)
                    updateStatus()
                }
            }
        }
        if (can == null && settings.canEnabled && settings.canVendorId >= 0) {
            val dev = mgr.deviceList.values.firstOrNull {
                it.vendorId == settings.canVendorId && it.productId == settings.canProductId
            }
            if (dev != null) {
                if (mgr.hasPermission(dev)) openCanable(mgr, dev)
                else UsbPermissionHelper.request(mgr, dev, this) { granted ->
                    if (granted) openCanable(mgr, dev)
                    updateStatus()
                }
            }
        }
    }

    private fun disconnectAll() {
        esp?.close()
        esp = null
        can?.close()
        can = null
    }

    private fun openEsp(mgr: UsbManager, dev: UsbDevice) {
        val drivers = UsbSerialProber.getDefaultProber().findAllDrivers(mgr)
        val drv = drivers.firstOrNull { it.device == dev } ?: return
        esp = EspSerialClient()
        if (esp?.open(mgr, drv) == true) {
            repo.attachEsp(esp!!)
        } else {
            esp = null
        }
    }

    private fun openCanable(mgr: UsbManager, dev: UsbDevice) {
        val client = GsUsbCanClient(mgr, settings.canBrp())
        client.errorListener = { }
        can = client
        if (client.open(dev)) {
            repo.attachCan(client)
        } else {
            can = null
        }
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

    private fun refreshListIfChanged() {
        val v = store.version
        if (v == lastListVersion) return
        lastListVersion = v
        refreshList()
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
}