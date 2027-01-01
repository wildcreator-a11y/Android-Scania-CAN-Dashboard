package com.scania.gauges

import android.Manifest
import android.app.Activity
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.hardware.usb.UsbDevice
import android.hardware.usb.UsbManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.provider.Settings
import android.view.ViewGroup
import android.widget.Button
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast
import java.io.File
import java.io.FileOutputStream

class MainActivity : Activity() {
    private companion object {
        const val REQ_LOCATION = 1001
        const val REQ_PICK_ICON_ON = 1002
        const val REQ_PICK_ICON_OFF = 1003
    }

    private val app: App get() = application as App
    private lateinit var store: SignalStore
    private lateinit var repo: TelemetryRepository
    private lateinit var settings: AppSettings
    private lateinit var usb: UsbConnectionManager
    private lateinit var dashboard: DashboardView
    private lateinit var statusView: TextView
    private val screenBtns = ArrayList<Button>(4)
    private lateinit var btnLayoutMode: Button
    private lateinit var gaugeStore: GaugeStore
    private val handler = Handler(Looper.getMainLooper())

    private var currentScreen = 0
    private var lastStatusText = ""
    private var editingConfig: GaugeConfig? = null

    private val refreshRunnable = object : Runnable {
        override fun run() {
            dashboard.refreshAll()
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
        gaugeStore = app.gaugeStore
        usb = UsbConnectionManager(this)

        val svcIntent = Intent(this, CanForegroundService::class.java)
        if (Build.VERSION.SDK_INT >= 26) startForegroundService(svcIntent)
        else startService(svcIntent)

        if (!app.location.hasPermission() && Build.VERSION.SDK_INT >= 23) {
            requestPermissions(
            arrayOf(Manifest.permission.ACCESS_FINE_LOCATION, Manifest.permission.ACCESS_COARSE_LOCATION,Manifest.permission.ACCESS_BACKGROUND_LOCATION),
                REQ_LOCATION
            )
        } else {
            app.location.start()
        }

        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(Ui.BG_BLACK)
        }

        val header = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            setPadding(12, 6, 12, 6)
        }
        statusView = Ui.text(this, "", 13f, Ui.TEXT_DIM).apply {
            layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
        }
        header.addView(statusView)

        screenBtns.clear()
        for (i in 0..3) {
            val btn = Ui.button(this, "Экран ${i + 1}") { switchScreen(i) }
            screenBtns.add(btn)
            header.addView(btn)
        }

        btnLayoutMode = Ui.button(this, "Разметка") {
            dashboard.editMode = !dashboard.editMode
            btnLayoutMode.setTextColor(if (dashboard.editMode) Ui.GREEN else Ui.TEXT)
        }
        header.addView(btnLayoutMode)

        header.addView(Ui.button(this, "+ Прибор") { addItem(isWidget = false) })
        header.addView(Ui.button(this, "+ Виджет") { addItem(isWidget = true) })
        header.addView(Ui.button(this, "Сигналы") {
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
        dashboard.onGaugeMoved = { cfg -> gaugeStore.upsert(cfg); gaugeStore.save() }
        dashboard.onGaugeResized = { cfg -> gaugeStore.upsert(cfg); gaugeStore.save() }
        dashboard.onGaugeClicked = { cfg -> openEditor(cfg) }
        dashboard.onGaugeLongClicked = { cfg -> openEditor(cfg) }
        dashboard.onSwipeScreen = { delta ->
            val next = (currentScreen + delta).coerceIn(0, 3)
            if (next != currentScreen) switchScreen(next)
        }

        root.addView(dashboard, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f))

        setContentView(root)
        switchScreen(0)
        registerUsbReceiver()
    }

    private fun switchScreen(idx: Int) {
        currentScreen = idx
        for (i in screenBtns.indices) {
            screenBtns[i].setTextColor(if (i == idx) Ui.GREEN else Ui.TEXT_DIM)
        }
        reloadDashboard()
        dashboard.refreshAll()
    }

    private fun reloadDashboard() {
        val visibleOnScreen = gaugeStore.all().filter { !it.isWidget && it.screenIndex == currentScreen }
        dashboard.setGauges(visibleOnScreen)
    }

    private fun addItem(isWidget: Boolean) {
        val all = store.all().filter { it.enabled }
        val def = all.firstOrNull { it.bitLength <= 0 && it.unit.isNotEmpty() } ?: all.firstOrNull()
        val cfg = gaugeStore.addNew(def)
        cfg.screenIndex = currentScreen
        cfg.isWidget = isWidget
        cfg.overlayEnabled = isWidget
        gaugeStore.upsert(cfg)
        gaugeStore.save()

        if (isWidget) {
            if (!app.overlayManager.canDrawOverlays()) {
                startActivity(Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION, Uri.parse("package:$packageName")))
            }
            app.overlayManager.syncWidgets()
            Toast.makeText(this, "Виджет добавлен! Появится поверх окон при сворачивании (двойной тап — настройка)", 				Toast.LENGTH_LONG).show()
            openEditor(cfg)
        } else {
            reloadDashboard()
            openEditor(cfg)
        }
    }

    private fun openEditor(cfg: GaugeConfig) {
        editingConfig = cfg
        GaugeEditorDialog.show(
            ctx = this,
            cfg = cfg,
            fromOverlay = false,
            onPickIconOn = {
                startActivityForResult(Intent(Intent.ACTION_OPEN_DOCUMENT).apply { type = "image/*" }, REQ_PICK_ICON_ON)
            },
            onPickIconOff = {
                startActivityForResult(Intent(Intent.ACTION_OPEN_DOCUMENT).apply { type = "image/*" }, REQ_PICK_ICON_OFF)
            },
            onSaved = { reloadDashboard() }
        )
    }

    @Deprecated("Deprecated in Java")
    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        super.onActivityResult(requestCode, resultCode, data)
        if (resultCode != RESULT_OK) return
        val uri = data?.data ?: return
        val cfg = editingConfig ?: return
        if (requestCode == REQ_PICK_ICON_ON || requestCode == REQ_PICK_ICON_OFF) {
            val savedPath = copyIconToInternal(uri, "${cfg.id}_${if (requestCode == REQ_PICK_ICON_ON) "on" else "off"}.png")
            if (savedPath != null) {
                if (requestCode == REQ_PICK_ICON_ON) cfg.customIconOnPath = savedPath
                else cfg.customIconOffPath = savedPath
                gaugeStore.upsert(cfg)
                gaugeStore.save()
            }
        }
    }

    private fun copyIconToInternal(uri: Uri, fileName: String): String? {
        return try {
            val dir = File(filesDir, "lamp_icons").apply { if (!exists()) mkdirs() }
            val outFile = File(dir, fileName)
            contentResolver.openInputStream(uri)?.use { input ->
                FileOutputStream(outFile).use { output -> input.copyTo(output) }
            }
            outFile.absolutePath
        } catch (_: Exception) { null }
    }

    override fun onRequestPermissionsResult(requestCode: Int, permissions: Array<out String>, grantResults: IntArray) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults)
        if (requestCode == REQ_LOCATION) app.location.start()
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
        if (app.location.hasPermission()) app.location.start()
        reloadDashboard()
        updateStatus()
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

    private fun updateStatus() {
        val e = if (app.esp?.isRunning() == true) "ESP OK" else "ESP —"
        val c = if (usb.isCanConnected()) "CAN OK" else "CAN —"
        val txt = "$e   $c"
        if (txt != lastStatusText) {
            lastStatusText = txt
            statusView.text = txt
            statusView.setTextColor(if (app.esp?.isRunning() == true && usb.isCanConnected()) Ui.GREEN else Ui.TEXT_DIM)
        }
    }
}
