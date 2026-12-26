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
import android.widget.ScrollView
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
        store = app.store
        repo = app.repo
        settings = app.settings
        brightness = app.brightness
        gaugeStore = app.gaugeStore
        usb = UsbConnectionManager(this)

        val svcIntent = Intent(this, CanForegroundService::class.java)
        if (Build.VERSION.SDK_INT >= 26) startForegroundService(svcIntent)
        else startService(svcIntent)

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
            rawProvider = { signalId -> repo.get(signalId) }
            unitProvider = { signalId -> store.byId(signalId)?.unit }
        }
        dashboard.setGauges(gaugeStore.all())
        dashboard.onGaugeMoved = { cfg -> gaugeStore.upsert(cfg); gaugeStore.save() }
        dashboard.onGaugeResized = { cfg -> gaugeStore.upsert(cfg); gaugeStore.save() }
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
        statusView.setTextColor(
            if (usb.isEspConnected() && usb.isCanConnected()) Ui.GREEN else Ui.TEXT_DIM
        )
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
        val def = store.all().firstOrNull { it.enabled }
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
        val allSignals = store.all().filter { it.enabled }
        val names = allSignals.map { "${it.title} (${it.id})" }.toTypedArray()
        val curIdx = allSignals.indexOfFirst { it.id == cfg.signalId }.coerceAtLeast(0)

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

        val lblSig1 = Ui.text(this, "Сигнал:", 12f, Ui.TEXT_DIM); box.addView(lblSig1)
        val spinner = Spinner(this).apply {
            adapter = ArrayAdapter(this@MainActivity, android.R.layout.simple_spinner_item, names)
            setSelection(curIdx)
        }
        box.addView(spinner)

        val lblFixed = Ui.text(this,
            "Фиксированные: accel — can.lat_accel + can.long_accel; steer — can.steer_angle + can.yaw_rate",
            11f, Ui.TEXT_DIM)
        lblFixed.visibility = View.GONE; box.addView(lblFixed)

        box.addView(Ui.text(this, "Название прибора (пусто = название сигнала):", 12f, Ui.TEXT_DIM))
        val etTitle = Ui.edit(this, cfg.title); box.addView(etTitle)

        val lblMin = Ui.text(this, "Минимум:", 12f, Ui.TEXT_DIM); box.addView(lblMin)
        val etMin = Ui.editNumber(this, cfg.minVal.toString()); box.addView(etMin)
        val lblMax = Ui.text(this, "Максимум:", 12f, Ui.TEXT_DIM); box.addView(lblMax)
        val etMax = Ui.editNumber(this, cfg.maxVal.toString()); box.addView(etMax)

        val lblLampIcon = Ui.text(this,
            "Иконка лампы (parking_brake / position_lights / headlights / main_beam / turn_left / turn_right / drl / reverse / generic):",
            12f, Ui.TEXT_DIM); box.addView(lblLampIcon)
        val etLampIcon = Ui.edit(this, cfg.lampIcon); box.addView(etLampIcon)

        val lblThresh = Ui.text(this, "Порог включения лампы:", 12f, Ui.TEXT_DIM); box.addView(lblThresh)
        val etThresh = Ui.editNumber(this, cfg.lampOnThreshold.toString()); box.addView(etThresh)

        box.addView(Ui.text(this, "Отображение", 16f, Ui.TEXT))
        box.addView(Ui.text(this, "Знаков после запятой (0–4):", 12f, Ui.TEXT_DIM))
        val etDec = Ui.editNumber(this, cfg.decimals.toString()); box.addView(etDec)
        box.addView(Ui.text(this, "Единица отображения (пусто = unit сигнала):", 12f, Ui.TEXT_DIM))
        val etUnit = Ui.edit(this, cfg.displayUnit); box.addView(etUnit)
        box.addView(Ui.text(this, "Множитель (LINEAR, напр. бар→мм рт.ст. = 750.06):", 12f, Ui.TEXT_DIM))
        val etScale = Ui.editNumber(this, cfg.displayScale.toString()); box.addView(etScale)
        box.addView(Ui.text(this, "Смещение (LINEAR):", 12f, Ui.TEXT_DIM))
        val etOffset = Ui.editNumber(this, cfg.displayOffset.toString()); box.addView(etOffset)

        val convTypes = listOf("NONE", "LINEAR", "FUEL_L100KM")
        box.addView(Ui.text(this, "Тип преобразования:", 12f, Ui.TEXT_DIM))
        val spConv = Spinner(this).apply {
            adapter = ArrayAdapter(this@MainActivity, android.R.layout.simple_spinner_item, convTypes)
            setSelection(convTypes.indexOf(cfg.conversionType).coerceAtLeast(0))
        }
        box.addView(spConv)

        val depNames = listOf("(нет)") + allSignals.map { "${it.title} (${it.id})" }
        val curDep = if (cfg.conversionDep.isEmpty()) 0
                     else (allSignals.indexOfFirst { it.id == cfg.conversionDep } + 1).coerceAtLeast(0)
        box.addView(Ui.text(this, "Зависимость (для FUEL_L100KM — скорость):", 12f, Ui.TEXT_DIM))
        val spDep = Spinner(this).apply {
            adapter = ArrayAdapter(this@MainActivity, android.R.layout.simple_spinner_item, depNames)
            setSelection(curDep)
        }
        box.addView(spDep)

        fun updateVisibility(type: String) {
            val isSpecial = type == "accel" || type == "steer"
            val isLamp = type == "lamp"
            val isNumeric = type == "numeric"

            lblSig1.visibility = if (isSpecial) View.GONE else View.VISIBLE
            spinner.visibility = if (isSpecial) View.GONE else View.VISIBLE
            lblFixed.visibility = if (isSpecial) View.VISIBLE else View.GONE

            lblMin.visibility = if (isNumeric) View.VISIBLE else View.GONE
            etMin.visibility = if (isNumeric) View.VISIBLE else View.GONE
            lblMax.visibility = if (isNumeric) View.VISIBLE else View.GONE
            etMax.visibility = if (isNumeric) View.VISIBLE else View.GONE

            lblLampIcon.visibility = if (isLamp) View.VISIBLE else View.GONE
            etLampIcon.visibility = if (isLamp) View.VISIBLE else View.GONE
            lblThresh.visibility = if (isLamp) View.VISIBLE else View.GONE
            etThresh.visibility = if (isLamp) View.VISIBLE else View.GONE
        }
        updateVisibility(types[spType.selectedItemPosition])

        // Авто-название: зависит от типа и выбранного сигнала
        fun computeAutoTitle(typePos: Int, sigPos: Int): String = when (types[typePos]) {
            "accel" -> "Ускорения"
            "steer" -> "Руль"
            else -> allSignals.getOrNull(sigPos)?.title ?: ""
        }
        var prevAutoTitle = computeAutoTitle(spType.selectedItemPosition, spinner.selectedItemPosition)

        // Обновляем поле названия, только если оно ещё содержит предыдущее авто-название или пусто
        fun onAutoChanged(newAuto: String) {
            val current = etTitle.text.toString().trim()
            if (current.isEmpty() || current == prevAutoTitle) {
                etTitle.setText(newAuto)
            }
            prevAutoTitle = newAuto
        }

        spType.onItemSelectedListener = object : AdapterView.OnItemSelectedListener {
            override fun onItemSelected(parent: AdapterView<*>?, view: View?, pos: Int, id: Long) {
                updateVisibility(types[pos])
                onAutoChanged(computeAutoTitle(pos, spinner.selectedItemPosition))
            }
            override fun onNothingSelected(parent: AdapterView<*>?) {}
        }
        spinner.onItemSelectedListener = object : AdapterView.OnItemSelectedListener {
            override fun onItemSelected(parent: AdapterView<*>?, view: View?, pos: Int, id: Long) {
                onAutoChanged(computeAutoTitle(spType.selectedItemPosition, pos))
            }
            override fun onNothingSelected(parent: AdapterView<*>?) {}
        }

        AlertDialog.Builder(this)
            .setTitle("Настройка прибора")
            .setView(ScrollView(this).apply { addView(box) })
            .setPositiveButton("OK") { _, _ ->
                val type = spType.selectedItem.toString()
                cfg.gaugeType = type
                val customTitle = etTitle.text.toString().trim()

                when (type) {
                    "accel" -> {
                        cfg.signalId = "can.lat_accel"
                        cfg.signalId2 = "can.long_accel"
                        cfg.unit = "м/с²"
                        cfg.title = customTitle.ifEmpty { "Ускорения" }
                    }
                    "steer" -> {
                        cfg.signalId = "can.steer_angle"
                        cfg.signalId2 = "can.yaw_rate"
                        cfg.unit = "°"
                        cfg.title = customTitle.ifEmpty { "Руль" }
                    }
                    else -> {
                        val sel = allSignals.getOrNull(spinner.selectedItemPosition)
                        if (sel != null) {
                            cfg.signalId = sel.id
                            cfg.unit = sel.unit
                            cfg.title = customTitle.ifEmpty { sel.title }
                        } else {
                            cfg.title = customTitle.ifEmpty { cfg.title }
                        }
                    }
                }

                cfg.minVal = etMin.text.toString().toFloatOrNull() ?: 0f
                cfg.maxVal = etMax.text.toString().toFloatOrNull() ?: 100f
                cfg.lampIcon = etLampIcon.text.toString().trim()
                cfg.lampOnThreshold = etThresh.text.toString().toFloatOrNull() ?: 0.5f
                cfg.decimals = (etDec.text.toString().toIntOrNull() ?: 1).coerceIn(0, 4)
                cfg.displayUnit = etUnit.text.toString()
                cfg.displayScale = etScale.text.toString().toFloatOrNull() ?: 1f
                cfg.displayOffset = etOffset.text.toString().toFloatOrNull() ?: 0f
                cfg.conversionType = spConv.selectedItem.toString()
                cfg.conversionDep = if (spDep.selectedItemPosition == 0) ""
                                     else allSignals.getOrNull(spDep.selectedItemPosition - 1)?.id ?: ""

                gaugeStore.upsert(cfg); gaugeStore.save()
                dashboard.setGauges(gaugeStore.all())
            }
            .setNegativeButton("Отмена", null)
            .show()
    }
}