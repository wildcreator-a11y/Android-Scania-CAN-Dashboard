package com.scania.gauges

import android.app.Activity
import android.app.AlertDialog
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.graphics.Color
import android.hardware.usb.UsbDevice
import android.hardware.usb.UsbManager
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.view.View
import android.view.ViewGroup
import android.widget.AdapterView
import android.widget.ArrayAdapter
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.Spinner
import android.widget.TextView
import kotlin.math.abs

class MainActivity : Activity() {
    private val app: App get() = application as App
    private lateinit var store: SignalStore
    private lateinit var repo: TelemetryRepository
    private lateinit var settings: AppSettings
    private lateinit var brightness: BrightnessController
    private lateinit var usb: UsbConnectionManager
    private lateinit var dashboard: DashboardView
    private lateinit var statusView: TextView
    private var rootView: View? = null
    private val handler = Handler(Looper.getMainLooper())
    private var lastAppliedBrightness = -1
    private var lastIllPercent = -1
    private var lastBrightnessApplyMs = 0L

    private val refreshRunnable = object : Runnable {
        override fun run() {
            updateGaugeValues()
            repo.sendOverridesToEsp(settings.espTxIntervalMs)
            applyAutoBrightness()
            updateStatus()
            handler.postDelayed(this, 100)
        }
    }

    private val usbReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context?, intent: Intent?) {
            val dev = intent?.getParcelableExtra<UsbDevice>(UsbManager.EXTRA_DEVICE) ?: return
            when (intent.action) {
                UsbManager.ACTION_USB_DEVICE_ATTACHED -> usb.handleAttach(dev)
                UsbManager.ACTION_USB_DEVICE_DETACHED -> usb.handleDetach(dev)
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
        usb = UsbConnectionManager(this)

        val svcIntent = Intent(this, CanForegroundService::class.java)
        if (Build.VERSION.SDK_INT >= 26) startForegroundService(svcIntent)
        else startService(svcIntent)

        // Root: header + dashboard
        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(Ui.BG_BLACK)
        }

        val header = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            setPadding(16, 8, 16, 8)
        }
        statusView = Ui.text(this, "", 13f, Ui.TEXT_DIM).apply {
            layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
        }
        header.addView(statusView)
        header.addView(Ui.button(this, "+ Прибор") { addGauge() })
        header.addView(Ui.button(this, "Все сигналы") {
            startActivity(Intent(this@MainActivity, SignalsListActivity::class.java))
        })
        header.addView(Ui.button(this, "Настройки") {
            startActivity(Intent(this@MainActivity, SettingsActivity::class.java))
        })
        root.addView(header)

        dashboard = DashboardView(this).apply {
            gridSizePx = (16 * resources.displayMetrics.density).toInt().coerceAtLeast(24)
        }
        dashboard.setGauges(app.gaugeStore.all())
        dashboard.onGaugeMoved = { cfg ->
            app.gaugeStore.upsert(cfg)
            app.gaugeStore.save()
        }
        dashboard.onGaugeClicked = { g -> showGaugeEditor(g.config) }
        dashboard.onGaugeLongClicked = { g -> showGaugeContextMenu(g.config) }
        root.addView(dashboard, LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f
        ))

        rootView = root
        setContentView(root)
        registerUsbReceiver()
    }

    private fun registerUsbReceiver() {
        val filter = IntentFilter().apply {
            addAction(UsbManager.ACTION_USB_DEVICE_ATTACHED)
            addAction(UsbManager.ACTION_USB_DEVICE_DETACHED)
        }
        registerReceiver(usbReceiver, filter)
    }

    override fun onResume() {
        super.onResume()
        usb.autoConnect()
        updateStatus()
        dashboard.setGauges(app.gaugeStore.all())
        handler.post(refreshRunnable)
    }

    override fun onPause() {
        super.onPause()
        handler.removeCallbacks(refreshRunnable)
    }

    override fun onDestroy() {
        super.onDestroy()
        try { unregisterReceiver(usbReceiver) } catch (_: Exception) {}
    }

    private fun updateGaugeValues() {
        for (cfg in app.gaugeStore.all()) {
            val v = repo.get(cfg.signalId)
            dashboard.updateValue(cfg.signalId, v)
        }
    }

    private fun updateStatus() {
        val e = if (usb.isEspConnected()) "ESP OK" else "ESP —"
        val c = if (usb.isCanConnected()) "CAN OK" else "CAN —"
        statusView.text = "$e   $c"
        statusView.setTextColor(if (usb.isEspConnected() && usb.isCanConnected()) Ui.GREEN else Ui.TEXT_DIM)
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

    private fun addGauge() {
        val def = store.all().firstOrNull { it.source == "CAN" && it.enabled }
        app.gaugeStore.addNew(def)
        dashboard.setGauges(app.gaugeStore.all())
    }

    private fun showGaugeContextMenu(cfg: GaugeConfig?) {
        if (cfg == null) return
        AlertDialog.Builder(this)
            .setTitle(cfg.title.ifEmpty { "Прибор" })
            .setItems(arrayOf("Редактировать", "Удалить")) { _, which ->
                when (which) {
                    0 -> showGaugeEditor(cfg)
                    1 -> {
                        app.gaugeStore.remove(cfg.id)
                        dashboard.setGauges(app.gaugeStore.all())
                    }
                }
            }
            .show()
    }

    private fun showGaugeEditor(cfg: GaugeConfig?) {
        if (cfg == null) return
        val signalDefs = store.all().filter { it.source == "CAN" && it.enabled }
        if (signalDefs.isEmpty()) return
        val names = signalDefs.map { "${it.title} (${it.id})" }.toTypedArray()
        val curIdx = signalDefs.indexOfFirst { it.id == cfg.signalId }.coerceAtLeast(0)

        val box = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(48, 24, 48, 24)
        }
        box.addView(Ui.text(this, "Сигнал:", 12f, Ui.TEXT_DIM))
        val spinner = Spinner(this).apply {
            adapter = ArrayAdapter(this@MainActivity, android.R.layout.simple_spinner_item, names)
            setSelection(curIdx)
        }
        box.addView(spinner)

        box.addView(Ui.text(this, "Минимум:", 12f, Ui.TEXT_DIM))
        val etMin = Ui.editNumber(this, cfg.minVal.toString())
        box.addView(etMin)

        box.addView(Ui.text(this, "Максимум:", 12f, Ui.TEXT_DIM))
        val etMax = Ui.editNumber(this, cfg.maxVal.toString())
        box.addView(etMax)

        AlertDialog.Builder(this)
            .setTitle("Настройка прибора")
            .setView(box)
            .setPositiveButton("OK") { _, _ ->
                val sel = signalDefs.getOrNull(spinner.selectedItemPosition)
                if (sel != null) {
                    cfg.signalId = sel.id
                    cfg.title = sel.title
                    cfg.unit = sel.unit
                }
                cfg.minVal = etMin.text.toString().toFloatOrNull() ?: 0f
                cfg.maxVal = etMax.text.toString().toFloatOrNull() ?: 100f
                app.gaugeStore.upsert(cfg)
                app.gaugeStore.save()
                dashboard.setGauges(app.gaugeStore.all())
            }
            .setNegativeButton("Отмена", null)
            .show()
    }
}