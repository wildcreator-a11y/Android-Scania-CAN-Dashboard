package com.scania.gauges

import android.app.Activity
import android.content.Intent
import android.hardware.usb.UsbManager
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.view.View
import android.widget.LinearLayout
import android.widget.TextView

class RawDataActivity : Activity() {
    private val app: App get() = application as App
    private var rootView: View? = null
    private lateinit var list: LinearLayout
    private lateinit var diagText: TextView
    private val handler = Handler(Looper.getMainLooper())
    private val runnable = object : Runnable {
        override fun run() {
            updateDiag()
            handler.postDelayed(this, 500)
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(24, 24, 24, 24)
        }
        root.addView(Ui.text(this, "Сырые данные и диагностика", 22f, Ui.TEXT))
        diagText = Ui.text(this, "", 13f, Ui.TEXT_DIM)
        root.addView(diagText)
        root.addView(Ui.button(this, "Показать USB-устройства") { dumpUsb() })
        list = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        root.addView(list)
        root.addView(Ui.accentButton(this, "Добавить сигнал") {
            startActivity(Intent(this, SignalEditorActivity::class.java))
        })
        root.addView(Ui.button(this, "Сбросить signals.json к значениям по умолчанию") {
            app.store.resetToDefaults()
            refreshList()
        })
        rootView = Ui.scroll(this, app.settings.backgroundStyle, root)
        setContentView(rootView)
        refreshList()
        handler.post(runnable)
    }

    private fun updateDiag() {
        diagText.text = "CAN кадров: ${app.repo.getCanFrames()}   ошибок: ${app.repo.getCanErrors()}"
    }

    private fun dumpUsb() {
        val mgr = getSystemService(USB_SERVICE) as UsbManager
        val sb = StringBuilder()
        sb.append("USB устройств: ${mgr.deviceList.size}\n")
        mgr.deviceList.values.forEach { d ->
            val name = listOfNotNull(d.productName, d.manufacturerName)
                .joinToString(" / ").ifEmpty { "USB device" }
            sb.append("$name  VID=${Integer.toHexString(d.vendorId)} PID=${Integer.toHexString(d.productId)} " +
                    "ifaces=${d.interfaceCount} perm=${mgr.hasPermission(d)}\n")
        }
        diagText.text = sb.toString()
    }

    private fun refreshList() {
        list.removeAllViews()
        app.store.all().forEach { d ->
            val panel = Ui.panel(this)
            panel.addView(Ui.text(this, d.title, 15f, Ui.TEXT))
            panel.addView(Ui.text(this, "${d.id}  [${d.source}]  ${d.updateMode}", 12f, Ui.TEXT_DIM))
            val row = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
            row.addView(Ui.button(this, "Правка") {
                startActivity(Intent(this, SignalEditorActivity::class.java).putExtra("id", d.id))
            })
            row.addView(Ui.button(this, "Удалить") {
                app.store.remove(d.id)
                refreshList()
            })
            panel.addView(row)
            list.addView(panel)
        }
    }

    override fun onResume() {
        super.onResume()
        rootView?.background = Ui.background(this, app.settings.backgroundStyle)
        refreshList()
    }

    override fun onDestroy() {
        super.onDestroy()
        handler.removeCallbacks(runnable)
    }
}