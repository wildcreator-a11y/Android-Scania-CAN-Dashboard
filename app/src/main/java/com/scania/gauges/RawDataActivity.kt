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
import android.widget.Toast
import java.io.File

class RawDataActivity : Activity() {
    private val app: App get() = application as App
    private var rootView: View? = null
    private lateinit var list: LinearLayout
    private lateinit var diagText: TextView
    private lateinit var mediaSniffText: TextView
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

        root.addView(Ui.text(this, "Медиа-сниффер (TXT -> ESP32):", 16f, Ui.GREEN))
        val mediaBtnRow = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        mediaBtnRow.addView(Ui.button(this, "Доступ к уведомлениям") {
            try { startActivity(Intent("android.settings.ACTION_NOTIFICATION_LISTENER_SETTINGS")) } catch (_: Exception) {}
        })
        mediaBtnRow.addView(Ui.button(this, "Очистить лог") {
            app.mediaTracker.clearSniffDump()
            updateDiag()
        })
        root.addView(mediaBtnRow)

        mediaSniffText = Ui.text(this, "", 12f, Ui.TEXT).apply {
            typeface = android.graphics.Typeface.MONOSPACE
        }
        root.addView(mediaSniffText)

        val fileRow = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        fileRow.addView(Ui.accentButton(this, "Сохранить DBC") { saveDbc() })
        fileRow.addView(Ui.accentButton(this, "Загрузить DBC") { loadDbc() })
        root.addView(fileRow)

        val dbcPath = Ui.text(this, "Файл: ${dbcFile().absolutePath}", 11f, Ui.TEXT_DIM)
        root.addView(dbcPath)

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

    private fun dbcFile(): File {
        val dir = getExternalFilesDir(null) ?: filesDir
        if (!dir.exists()) dir.mkdirs()
        return File(dir, "scania_gauges.dbc")
    }

    private fun saveDbc() {
        try {
            val file = dbcFile()
            val content = DbcCodec.encode(app.store.all())
            file.writeText(content, Charsets.UTF_8)
            Toast.makeText(this,
                "Сохранено: ${file.absolutePath}\n(${content.length} байт)",
                Toast.LENGTH_LONG).show()
        } catch (e: Exception) {
            Toast.makeText(this, "Ошибка: ${e.message}", Toast.LENGTH_LONG).show()
        }
    }

    private fun loadDbc() {
        try {
            val file = dbcFile()
            if (!file.exists()) {
                Toast.makeText(this,
                    "Файл не найден:\n${file.absolutePath}",
                    Toast.LENGTH_LONG).show()
                return
            }
            val defs = DbcCodec.decode(file.readText(Charsets.UTF_8))
            if (defs.isNullOrEmpty()) {
                Toast.makeText(this, "Файл не содержит сигналов", Toast.LENGTH_LONG).show()
                return
            }
            app.store.replaceAll(defs)
            refreshList()
            Toast.makeText(this, "Загружено ${defs.size} сигналов", Toast.LENGTH_SHORT).show()
        } catch (e: Exception) {
            Toast.makeText(this, "Ошибка: ${e.message}", Toast.LENGTH_LONG).show()
        }
    }

    private fun updateDiag() {
        diagText.text = "CAN кадров: ${app.repo.getCanFrames()}   ошибок: ${app.repo.getCanErrors()}"
        mediaSniffText.text = "Активно: ${app.mediaTracker.lastSourceDebug}\n${app.mediaTracker.getSniffDump()}"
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
            val tlmInfo = if (d.sendToEsp && d.tlmName.isNotEmpty()) "  TLM=${d.tlmName}" else ""
            panel.addView(Ui.text(this, "${d.id}  [${d.source}]  ${d.updateMode}$tlmInfo", 12f, Ui.TEXT_DIM))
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
