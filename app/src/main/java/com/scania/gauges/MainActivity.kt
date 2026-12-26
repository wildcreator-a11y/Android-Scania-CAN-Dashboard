package com.scania.gauges

import android.app.Activity
import android.app.AlertDialog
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
import android.view.ViewGroup
import android.widget.AdapterView
import android.widget.ArrayAdapter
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
    private lateinit var gaugeStore: GaugeStore
    private val handler = Handler(Looper.getMainLooper())
    private var lastAppliedBrightness = -1
    private var lastIllPercent = -1
    private var lastBrightnessApplyMs = 0L

    private val refreshRunnable = object : Runnable {
        override fun run() {
            dashboard.refreshAll()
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
        store = app.store; repo = app.repo; settings = app.settings
        brightness = app.brightness; usb = UsbConnectionManager(this)
        gaugeStore = app.gaugeStore

        val svcIntent = Intent(this, CanForegroundService::class.java)
        if (Build.VERSION.SDK_INT >= 26) startForegroundService(svcIntent)
        else startService(svcIntent)

        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL; setBackgroundColor(Ui.BG_BLACK)
        }

        val header = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL; setPadding(16, 8, 16, 8)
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
            displayProvider = { signalId -> repo.getDisplayValue(signalId) }
        }
        dashboard.setGauges(gaugeStore.all())
        dashboard.onGaugeMoved = { cfg ->
            gaugeStore.upsert(cfg); gaugeStore.save()
        }
        dashboard.onGaugeClicked = { cfg -> showGaugeEditor(cfg) }
        dashboard.onGaugeLongClicked = { cfg -> showGaugeContextMenu(cfg) }
        root.addView(dashboard, LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f
        ))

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
        dashboard.setGauges(gaugeStore.all())
        handler.post(refreshRunnable)
    }

    override fun onPause() { super.onPause(); handler.removeCallbacks(refreshRunnable) }
    override fun onDestroy() {
        super.onDestroy()
        try { unregisterReceiver(usbReceiver) } catch (_: Exception) {}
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
            lastIllPercent = p; return
        }
        brightness.setBrightnessRaw(target)
        lastAppliedBrightness = target; lastIllPercent = p
        lastBrightnessApplyMs = now
    }

    private fun addGauge() {
        val def = store.all().firstOrNull { it.source == "CAN" && it.enabled }
        gaugeStore.addNew(def)
        dashboard.setGauges(gaugeStore.all())
    }

    private fun showGaugeContextMenu(cfg: GaugeConfig) {
        AlertDialog.Builder(this)
            .setTitle(cfg.title.ifEmpty { "Прибор" })
            .setItems(arrayOf("Редактировать", "Удалить")) { _, which ->
                when (which) {
                    0 -> showGaugeEditor(cfg)
                    1 -> { gaugeStore.remove(cfg.id); dashboard.setGauges(gaugeStore.all()) }
                }
            }
            .show()
    }

    private fun showGaugeEditor(cfg: GaugeConfig) {
        val signalDefs = store.all().filter { it.source == "CAN" && it.enabled }
        val names = signalDefs.map { "${it.title} (${it.id})" }.toTypedArray()
        val curIdx = signalDefs.indexOfFirst { it.id == cfg.signalId }.coerceAtLeast(0)

        val box = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL; setPadding(48, 24, 48, 24)
        }

        box.addView(Ui.text(this, "Тип прибора:", 12f, Ui.TEXT_DIM))
        val types = listOf("numeric", "accel", "steer", "lamp")
        val spType = Spinner(this).apply {
            adapter = ArrayAdapter(this@MainActivity, android.R.layout.simple_spinner_item, types)
            setSelection(types.indexOf(cfg.gaugeType).coerceAtLeast(0))
        }
        box.addView(spType)

        box.addView(Ui.text(this, "Сигнал 1:", 12f, Ui.TEXT_DIM))
        val spinner = Spinner(this).apply {
            adapter = ArrayAdapter(this@MainActivity, android.R.layout.simple_spinner_item, names)
            setSelection(curIdx)
        }
        box.addView(spinner)

        box.addView(Ui.text(this, "Сигнал 2 (accel — long, steer — yaw):", 12f, Ui.TEXT_DIM))
        val sp2 = Spinner(this).apply {
            adapter = ArrayAdapter(this@MainActivity, android.R.layout.simple_spinner_item, names)
            val i2 = signalDefs.indexOfFirst { it.id == cfg.signalId2 }.coerceAtLeast(0)
            setSelection(i2)
        }
        box.addView(sp2)

        box.addView(Ui.text(this, "Минимум:", 12f, Ui.TEXT_DIM))
        val etMin = Ui.editNumber(this, cfg.minVal.toString()); box.addView(etMin)
        box.addView(Ui.text(this, "Максимум:", 12f, Ui.TEXT_DIM))
        val etMax = Ui.editNumber(this, cfg.maxVal.toString()); box.addView(etMax)

        box.addView(Ui.text(this, "Иконка лампы (parking_brake / position_lights / headlights / main_beam / turn_left / turn_right / generic):", 12f, Ui.TEXT_DIM))
        val etLampIcon = Ui.edit(this, cfg.lampIcon); box.addView(etLampIcon)

        box.addView(Ui.text(this, "Порог включения лампы (по умолч. 0.5):", 12f, Ui.TEXT_DIM))
        val etThresh = Ui.editNumber(this, cfg.lampOnThreshold.toString()); box.addView(etThresh)

        AlertDialog.Builder(this)
            .setTitle("Настройка прибора")
            .setView(box)
            .setPositiveButton("OK") { _, _ ->
                cfg.gaugeType = spType.selectedItem.toString()
                val sel = signalDefs.getOrNull(spinner.selectedItemPosition)
                if (sel != null) {
                    cfg.signalId = sel.id
                    cfg.title = sel.title
                    cfg.unit = sel.displayUnitEffective()
                }
                val sel2 = signalDefs.getOrNull(sp2.selectedItemPosition)
                if (sel2 != null) cfg.signalId2 = sel2.id
                cfg.minVal = etMin.text.toString().toFloatOrNull() ?: 0f
                cfg.maxVal = etMax.text.toString().toFloatOrNull() ?: 100f
                cfg.lampIcon = etLampIcon.text.toString().trim()
                cfg.lampOnThreshold = etThresh.text.toString().toFloatOrNull() ?: 0.5f
                gaugeStore.upsert(cfg); gaugeStore.save()
                dashboard.setGauges(gaugeStore.all())
            }
            .setNegativeButton("Отмена", null)
            .show()
    }
}