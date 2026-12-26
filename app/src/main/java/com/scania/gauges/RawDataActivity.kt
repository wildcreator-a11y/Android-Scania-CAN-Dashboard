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

class RawDataActivity : Activity() {
    private val app: App get() = application as App
    private var rootView: View? = null
    private lateinit var list: LinearLayout
    private lateinit var diagText: TextView
    private val handler = Handler(Looper.getMainLooper())
    private val REQ_SAVE_DBC = 1001
    private val REQ_LOAD_DBC = 1002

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

        val fileRow = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        fileRow.addView(Ui.accentButton(this, "Сохранить DBC") { saveDbc() })
        fileRow.addView(Ui.accentButton(this, "Загрузить DBC") { loadDbc() })
        root.addView(fileRow)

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

    private fun saveDbc() {
        val intent = Intent(Intent.ACTION_CREATE_DOCUMENT).apply {
            addCategory(Intent.CATEGORY_OPENABLE)
            type = "application/octet-stream"
            putExtra(Intent.EXTRA_TITLE, "scania_gauges.dbc")
        }
        startActivityForResult(intent, REQ_SAVE_DBC)
    }

    private fun loadDbc() {
        val intent = Intent(Intent.ACTION_OPEN_DOCUMENT).apply {
            addCategory(Intent.CATEGORY_OPENABLE)
            type = "*/*"
        }
        startActivityForResult(intent, REQ_LOAD_DBC)
    }

    @Deprecated("Deprecated in Java")
    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        super.onActivityResult(requestCode, resultCode, data)
        if (resultCode != RESULT_OK) return
        val uri = data?.data ?: return
        when (requestCode) {
            REQ_SAVE_DBC -> {
                try {
                    contentResolver.openOutputStream(uri)?.use { out ->
                        out.write(DbcCodec.encode(app.store.all()).toByteArray(Charsets.UTF_8))
                    }
                    Toast.makeText(this, "Сохранено", Toast.LENGTH_SHORT).show()
                } catch (e: Exception) {
                    Toast.makeText(this, "Ошибка: ${e.message}", Toast.LENGTH_LONG).show()
                }
            }
            REQ_LOAD_DBC -> {
                try {
                    val text = contentResolver.openInputStream(uri)
                        ?.bufferedReader(Charsets.UTF_8)?.readText() ?: return
                    val defs = DbcCodec.decode(text)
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
        }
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