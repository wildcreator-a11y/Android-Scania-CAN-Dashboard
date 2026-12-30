package com.scania.gauges

import android.app.Activity
import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.text.InputType
import android.view.View
import android.view.ViewGroup
import android.widget.AdapterView
import android.widget.ArrayAdapter
import android.widget.Button
import android.widget.CheckBox
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.Spinner
import android.widget.TextView
import androidx.core.content.FileProvider
import java.util.Locale

class CanConsoleActivity : Activity() {
    private val app: App get() = application as App
    private val handler = Handler(Looper.getMainLooper())

    private lateinit var etId: EditText
    private lateinit var etData: EditText
    private lateinit var etFilter: EditText
    private lateinit var tvLog: TextView
    private lateinit var tvStatus: TextView
    private lateinit var tvRecStatus: TextView
    private lateinit var btnRecord: Button
    private lateinit var btnShare: Button
    private lateinit var cbPaused: CheckBox

    private val presets = listOf(
        "DM1 (ошибки активные)" to "18EA25F9 | CA FE 00",
        "DM2 (ошибки сохранённые)" to "18EA25F9 | CB FE 00",
        "VEP1 (напряжение АКБ)" to "18EA25F9 | F7 FE 00",
        "HRLFC (расход топлива)" to "18EA25F9 | B7 FE 00",
        "TPMS (давление шин)" to "18EA25F9 | F4 FE 00",
        "Карта водителя" to "18EA25F9 | 6B FE 00",
        "TD (дата/время)" to "18EA25F9 | E6 FE 00"
    )

    private val refreshRunnable = object : Runnable {
        override fun run() {
            if (!cbPaused.isChecked) refreshLog()
            refreshRecordUi()
            handler.postDelayed(this, 500)
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(24, 24, 24, 24)
        }

        root.addView(Ui.text(this, "CAN консоль", 22f, Ui.TEXT))

        tvStatus = Ui.text(this, "CAN: —", 13f, Ui.TEXT_DIM)
        root.addView(tvStatus)

        root.addView(Ui.text(this, "Пресет:", 12f, Ui.TEXT_DIM))
        val spPreset = Spinner(this).apply {
            adapter = ArrayAdapter(this@CanConsoleActivity,
                android.R.layout.simple_spinner_item,
                presets.map { it.first })
        }
        root.addView(spPreset)

        val rowId = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        etId = EditText(this).apply {
            hint = "CAN ID (hex)"; setText("18EA25F9")
            inputType = InputType.TYPE_CLASS_TEXT
            setTextColor(Ui.TEXT); setHintTextColor(Ui.TEXT_DIM)
            background = null
        }
        rowId.addView(etId, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        etFilter = EditText(this).apply {
            hint = "Фильтр по ID (hex, пусто=все)"
            inputType = InputType.TYPE_CLASS_TEXT
            setTextColor(Ui.TEXT); setHintTextColor(Ui.TEXT_DIM)
            background = null
        }
        rowId.addView(etFilter, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        root.addView(rowId)

        etData = EditText(this).apply {
            hint = "Data (hex, через пробел)"; setText("CA FE 00")
            inputType = InputType.TYPE_CLASS_TEXT
            setTextColor(Ui.TEXT); setHintTextColor(Ui.TEXT_DIM)
            background = null
        }
        root.addView(etData)

        val rowBtns = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        rowBtns.addView(Ui.accentButton(this, "Отправить") { doSend() })
        rowBtns.addView(Ui.button(this, "Очистить лог") { app.canLog.clear(); refreshLog() })
        cbPaused = CheckBox(this).apply {
            text = "Пауза лога"; setTextColor(Ui.TEXT)
        }
        rowBtns.addView(cbPaused)
        root.addView(rowBtns)

        val rowRec = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        btnRecord = Ui.accentButton(this, "● Запись ASC") { toggleRecord() }
        rowRec.addView(btnRecord)
        btnShare = Ui.button(this, "Поделиться ASC") { shareAsc() }
        rowRec.addView(btnShare)
        root.addView(rowRec)

        tvRecStatus = Ui.text(this, "ASC: не записывается", 12f, Ui.TEXT_DIM)
        root.addView(tvRecStatus)

        tvLog = TextView(this).apply {
            textSize = 11f
            setTextColor(Ui.GREEN)
            setPadding(8, 8, 8, 8)
            typeface = android.graphics.Typeface.MONOSPACE
            setBackgroundColor(0xFF0A0A0A.toInt())
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f)
        }
        root.addView(tvLog)

        spPreset.onItemSelectedListener = object : AdapterView.OnItemSelectedListener {
            override fun onItemSelected(p: AdapterView<*>?, v: View?, pos: Int, id: Long) {
                val parts = presets[pos].second.split(" | ")
                if (parts.size == 2) {
                    etId.setText(parts[0])
                    etData.setText(parts[1])
                }
            }
            override fun onNothingSelected(p: AdapterView<*>?) {}
        }

        setContentView(root)
    }

    override fun onResume() {
        super.onResume()
        refreshStatus()
        refreshRecordUi()
        refreshLog()
        handler.post(refreshRunnable)
    }

    override fun onPause() {
        super.onPause()
        handler.removeCallbacks(refreshRunnable)
    }

    override fun onDestroy() {
        super.onDestroy()
        // Запись не останавливаем принудительно, чтобы можно было свернуть — пусть идёт
    }

    private fun refreshStatus() {
        val canOk = app.can != null
        val espOk = app.esp != null
        tvStatus.text = "CAN: ${if (canOk) "OK" else "—"}   ESP: ${if (espOk) "OK" else "—"}"
        tvStatus.setTextColor(if (canOk) Ui.GREEN else Ui.TEXT_DIM)
    }

    private fun toggleRecord() {
    if (app.ascRecorder.isRecording()) {
        app.ascRecorder.stop()
    } else {
        val f = app.ascRecorder.start()
        if (f == null) {
            val err = app.ascRecorder.lastError ?: "неизвестная ошибка"
            tvStatus.text = "Не удалось создать ASC: $err"
        }
    }
    refreshRecordUi()
    }

    private fun refreshRecordUi() {
        val rec = app.ascRecorder
        if (rec.isRecording()) {
            btnRecord.text = "■ Стоп (${rec.getFrameCount()})"
            val f = rec.getCurrentFile()
            val dur = if (rec.getStartMs() > 0) (System.currentTimeMillis() - rec.getStartMs()) / 1000.0 else 0.0
            tvRecStatus.text = String.format(Locale.US, "ASC запись: %.1f с, %d кадров\n%s",
                dur, rec.getFrameCount(), f?.absolutePath ?: "")
        } else {
            btnRecord.text = "● Запись ASC"
            val f = rec.getCurrentFile()
            if (f != null && f.exists()) {
                tvRecStatus.text = "ASC последний: ${f.absolutePath} (${f.length()} байт)"
            } else {
                tvRecStatus.text = "ASC: не записывается"
            }
        }
    }

    private fun shareAsc() {
        val f = app.ascRecorder.getCurrentFile()
        if (f == null || !f.exists()) {
            tvStatus.text = "Нет ASC-файла для отправки"
            return
        }
        try {
            val uri: Uri = FileProvider.getUriForFile(this, "com.scania.gauges.fileprovider", f)
            val intent = Intent(Intent.ACTION_SEND).apply {
                type = "text/plain"
                putExtra(Intent.EXTRA_STREAM, uri)
                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            }
            startActivity(Intent.createChooser(intent, "Поделиться ASC"))
        } catch (e: Exception) {
            tvStatus.text = "Share error: ${e.message}"
        }
    }

    private fun doSend() {
        val idStr = etId.text.toString().trim().replace("0x", "").replace("0X", "")
        val id = idStr.toLongOrNull(16)?.toInt() ?: run {
            tvStatus.text = "Неверный CAN ID"; return
        }
        val dataStr = etData.text.toString().trim()
        val bytes = parseHexBytes(dataStr)
        if (bytes == null) {
            tvStatus.text = "Неверные данные"; return
        }
        val ok = app.sendRawCan(id, bytes, bytes.size)
        tvStatus.text = "TX ${String.format("%08X", id)} [${bytes.size}] " +
                (if (ok) "OK" else "FAIL (CAN не подключён?)")
    }

    private fun parseHexBytes(s: String): ByteArray? {
        val clean = s.replace(",", " ").replace("-", " ").replace(":", " ").trim()
        if (clean.isEmpty()) return ByteArray(0)
        val parts = clean.split(Regex("\\s+"))
        val out = ByteArray(parts.size)
        for (i in parts.indices) {
            val v = parts[i].toIntOrNull(16) ?: return null
            if (v !in 0..0xFF) return null
            out[i] = v.toByte()
        }
        return out
    }

    private fun refreshLog() {
        val snapshot = app.canLog.snapshot()
        val filter = etFilter.text.toString().trim()
            .replace("0x", "").replace("0X", "").uppercase()
        val filtered = if (filter.isEmpty()) snapshot
            else snapshot.filter { String.format("%08X", it.id).startsWith(filter) }

        val tail = filtered.takeLast(200)
        val sb = StringBuilder()
        val now = System.currentTimeMillis()
        for (e in tail) {
            val age = now - e.timeMs
            val t = String.format(Locale.US, "%5.1f", age / 1000.0)
            sb.append(t).append("  ")
            sb.append(String.format("%08X", e.id)).append("  ")
            sb.append(e.dlc).append("  ")
            sb.append(e.hexData()).append('\n')
        }
        tvLog.text = if (sb.isEmpty()) "— нет кадров —" else sb.toString()
    }
}