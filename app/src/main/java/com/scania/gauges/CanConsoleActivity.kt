package com.scania.gauges

import android.app.Activity
import android.content.Intent
import android.graphics.drawable.GradientDrawable
import android.net.Uri
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.text.InputType
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.*
import androidx.core.content.FileProvider
import java.util.Locale

class CanConsoleActivity : Activity() {
    private val app: App get() = application as App
    private val handler = Handler(Looper.getMainLooper())

    private lateinit var btnTabLog: Button
    private lateinit var btnTabTts: Button
    private lateinit var logContainer: LinearLayout
    private lateinit var ttsScroll: ScrollView
    private lateinit var ttsGrid: LinearLayout

    private lateinit var etId: EditText
    private lateinit var etData: EditText
    private lateinit var etFilter: EditText
    private lateinit var tvLog: TextView
    private lateinit var tvStatus: TextView
    private lateinit var tvRecStatus: TextView
    private lateinit var btnRecord: Button
    private lateinit var btnShare: Button
    private lateinit var cbPaused: CheckBox

    private var activeTab = 0
    private val ttsCellViews = HashMap<String, TextView>()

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
            if (activeTab == 0) {
                if (!cbPaused.isChecked) refreshLog()
                refreshRecordUi()
            } else {
                refreshTtsGrid()
            }
            handler.postDelayed(this, 350)
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(20, 16, 20, 16)
            setBackgroundColor(Ui.BG_BLACK)
        }

        val topBar = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        btnTabLog = Ui.button(this, "CAN Лог / Запросы") { switchTab(0) }
        btnTabTts = Ui.button(this, "Монитор TTS (18FD7D17)") { switchTab(1) }
        topBar.addView(btnTabLog)
        topBar.addView(btnTabTts)
        tvStatus = Ui.text(this, "CAN: —", 13f, Ui.TEXT_DIM).apply {
            gravity = Gravity.END or Gravity.CENTER_VERTICAL
            layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
        }
        topBar.addView(tvStatus)
        root.addView(topBar)

        logContainer = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f)
        }
        val spPreset = Spinner(this).apply {
            adapter = ArrayAdapter(this@CanConsoleActivity, android.R.layout.simple_spinner_item, presets.map { it.first })
        }
        logContainer.addView(spPreset)

        val rowId = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        etId = EditText(this).apply {
            hint = "CAN ID (hex)"; setText("18EA25F9"); inputType = InputType.TYPE_CLASS_TEXT
            setTextColor(Ui.TEXT); setHintTextColor(Ui.TEXT_DIM); background = null
        }
        rowId.addView(etId, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        etFilter = EditText(this).apply {
            hint = "Фильтр по ID (hex)"; inputType = InputType.TYPE_CLASS_TEXT
            setTextColor(Ui.TEXT); setHintTextColor(Ui.TEXT_DIM); background = null
        }
        rowId.addView(etFilter, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        logContainer.addView(rowId)

        etData = EditText(this).apply {
            hint = "Data (hex)"; setText("CA FE 00"); inputType = InputType.TYPE_CLASS_TEXT
            setTextColor(Ui.TEXT); setHintTextColor(Ui.TEXT_DIM); background = null
        }
        logContainer.addView(etData)

        val rowBtns = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        rowBtns.addView(Ui.accentButton(this, "Отправить") { doSend() })
        rowBtns.addView(Ui.button(this, "Очистить") { app.canLog.clear(); refreshLog() })
        cbPaused = CheckBox(this).apply { text = "Пауза"; setTextColor(Ui.TEXT) }
        rowBtns.addView(cbPaused)
        btnRecord = Ui.accentButton(this, "● ASC") { toggleRecord() }
        rowBtns.addView(btnRecord)
        btnShare = Ui.button(this, "Share ASC") { shareAsc() }
        rowBtns.addView(btnShare)
        logContainer.addView(rowBtns)

        tvRecStatus = Ui.text(this, "ASC: не записывается", 12f, Ui.TEXT_DIM)
        logContainer.addView(tvRecStatus)

        tvLog = TextView(this).apply {
            textSize = 11f; setTextColor(Ui.GREEN); setPadding(8, 8, 8, 8)
            typeface = android.graphics.Typeface.MONOSPACE
            setBackgroundColor(0xFF0A0A0A.toInt())
            layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f)
        }
        logContainer.addView(tvLog)
        root.addView(logContainer)

        ttsGrid = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        val ttsHeaderRow = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        ttsHeaderRow.addView(Ui.text(this, "Серый: выкл/база (0/2)  |  Зелёный: горит (1)  |  Жёлтый: мигает (3)  |  Рамка: изменилось < 8с", 12f, Ui.TEXT_DIM).apply {
            layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
        })
        ttsHeaderRow.addView(Ui.button(this, "Сбросить подсветку") {
            app.ttsMonitor.clearHighlights()
            refreshTtsGrid()
        })
        ttsGrid.addView(ttsHeaderRow)
        buildTtsMatrix()

        ttsScroll = ScrollView(this).apply {
            visibility = View.GONE
            layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f)
            addView(ttsGrid)
        }
        root.addView(ttsScroll)

        spPreset.onItemSelectedListener = object : AdapterView.OnItemSelectedListener {
            override fun onItemSelected(p: AdapterView<*>?, v: View?, pos: Int, id: Long) {
                val parts = presets[pos].second.split(" | ")
                if (parts.size == 2) { etId.setText(parts[0]); etData.setText(parts[1]) }
            }
            override fun onNothingSelected(p: AdapterView<*>?) {}
        }

        setContentView(root)
        switchTab(0)
    }

    private fun switchTab(tab: Int) {
        activeTab = tab
        btnTabLog.setTextColor(if (tab == 0) Ui.GREEN else Ui.TEXT_DIM)
        btnTabTts.setTextColor(if (tab == 1) Ui.GREEN else Ui.TEXT_DIM)
        logContainer.visibility = if (tab == 0) View.VISIBLE else View.GONE
        ttsScroll.visibility = if (tab == 1) View.VISIBLE else View.GONE
        if (tab == 1) refreshTtsGrid()
    }

    private fun buildTtsMatrix() {
        ttsCellViews.clear()
        for (blk in 0..4) {
            ttsGrid.addView(Ui.text(this, "Блок 0x8$blk (байт 0 = 0x8$blk / 0xA$blk)", 13f, Ui.GREEN))
            val rowB0 = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
            for (bit in 4..7) {
                val key = "b${blk}_0_bit$bit"
                val tv = makeCellView("b0[$bit]")
                ttsCellViews[key] = tv
                rowB0.addView(tv, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).apply { setMargins(3, 3, 3, 3) })
            }
            ttsGrid.addView(rowB0)

            for (pair in 0..3) {
                val shift = pair * 2
                val row = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
                for (byteIdx in 1..7) {
                    val key = "b${blk}_${byteIdx}_p$pair"
                    val tv = makeCellView("b$byteIdx[${shift + 1}:$shift]")
                    ttsCellViews[key] = tv
                    row.addView(tv, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).apply { setMargins(3, 3, 3, 3) })
                }
                ttsGrid.addView(row)
            }
        }
    }

    private fun makeCellView(label: String): TextView = TextView(this).apply {
        text = "$label\n—"
        textSize = 10f
        gravity = Gravity.CENTER
        setPadding(4, 6, 4, 6)
        setTextColor(0xFF9E9E9E.toInt())
        background = GradientDrawable().apply {
            cornerRadius = 6f
            setColor(0xFF1A1D24.toInt())
            setStroke(1, 0xFF2E3440.toInt())
        }
    }

    private fun refreshTtsGrid() {
        val now = System.currentTimeMillis()
        for (cell in app.ttsMonitor.snapshot()) {
            val tv = ttsCellViews[cell.key] ?: continue
            val isB0Bit = cell.key.contains("_0_bit")
            val stateStr = if (isB0Bit) "${cell.val2Bit}" else when (cell.val2Bit) {
                0 -> "00 (OFF)"
                1 -> "01 (ON)"
                2 -> "10 (N/A)"
                else -> "11 (BLINK)"
            }
            tv.text = "${cell.label.substringAfter('·')}\n$stateStr"

            val bgColor = when {
                isB0Bit && cell.val2Bit == 1 -> 0xFF1B5E20.toInt()
                !isB0Bit && cell.val2Bit == 1 -> 0xFF1B5E20.toInt()
                !isB0Bit && cell.val2Bit == 3 -> 0xFF7A4F01.toInt()
                else -> 0xFF1A1D24.toInt()
            }
            val txtColor = when {
(isB0Bit && cell.val2Bit == 1) || (!isB0Bit && cell.val2Bit == 1) -> 0xFF7CFF00.toInt()
!isB0Bit && cell.val2Bit == 3 -> 0xFFFFD600.toInt()
else -> 0xFF868E96.toInt()
}
val recentChange = cell.changedAtMs > 0L && (now - cell.changedAtMs) < 8000L
tv.setTextColor(txtColor)
(tv.background as? GradientDrawable)?.apply {
setColor(bgColor)
setStroke(if (recentChange) 3 else 1, if (recentChange) 0xFFFFFFFF.toInt() else 0xFF2E3440.toInt())
}
}
}
override fun onResume() {
super.onResume()
val canOk = app.can != null
val espOk = app.esp?.isRunning() == true
tvStatus.text = "CAN: ${if (canOk) "OK" else "—"}   ESP: ${if (espOk) "OK" else "—"}"
tvStatus.setTextColor(if (canOk) Ui.GREEN else Ui.TEXT_DIM)
handler.post(refreshRunnable)
}
override fun onPause() {
super.onPause()
handler.removeCallbacks(refreshRunnable)
}
private fun toggleRecord() {
if (app.ascRecorder.isRecording()) app.ascRecorder.stop()
else app.ascRecorder.start()
refreshRecordUi()
}
private fun refreshRecordUi() {
val rec = app.ascRecorder
if (rec.isRecording()) {
btnRecord.text = "■ Стоп (${rec.getFrameCount()})"
tvRecStatus.text = "ASC запись: ${rec.getFrameCount()} кадров -> ${rec.getCurrentFile()?.name ?: ""}"
} else {
btnRecord.text = "● ASC"
tvRecStatus.text = rec.getCurrentFile()?.let { "Последний ASC: ${it.name} (${it.length()} Б)" } ?: "ASC: не записывается"
}
}
private fun shareAsc() {
val f = app.ascRecorder.getCurrentFile() ?: return
if (!f.exists()) return
val uri: Uri = FileProvider.getUriForFile(this, "com.scania.gauges.fileprovider", f)
startActivity(Intent.createChooser(Intent(Intent.ACTION_SEND).apply {
type = "text/plain"; putExtra(Intent.EXTRA_STREAM, uri); addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
}, "Поделиться ASC"))
}
private fun doSend() {
val id = etId.text.toString().trim().replace("0x", "", true).toLongOrNull(16)?.toInt() ?: return
val clean = etData.text.toString().replace(",", " ").replace("-", " ").trim()
val bytes = if (clean.isEmpty()) ByteArray(0) else clean.split(Regex("\\s+")).mapNotNull { it.toIntOrNull(16)?.toByte() }.toByteArray()
val ok = app.sendRawCan(id, bytes, bytes.size)
tvStatus.text = "TX ${String.format("%08X", id)} [${bytes.size}] ${if (ok) "OK" else "FAIL"}"
}
private fun refreshLog() {
val snapshot = app.canLog.snapshot()
val filter = etFilter.text.toString().trim().replace("0x", "", true).uppercase()
val filtered = if (filter.isEmpty()) snapshot else snapshot.filter { String.format("%08X", it.id).startsWith(filter) }
val tail = filtered.takeLast(200)
val sb = StringBuilder()
val now = System.currentTimeMillis()
for (e in tail) {
sb.append(String.format(Locale.US, "%5.1f  %08X  %d  %s\n", (now - e.timeMs) / 1000.0, e.id, e.dlc, e.hexData()))
}
tvLog.text = if (sb.isEmpty()) "— нет кадров —" else sb.toString()
}
}