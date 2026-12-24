package com.scania.hud

import android.app.Activity
import android.os.Bundle
import android.view.Gravity
import android.view.View
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import com.scania.hud.data.json.ScaniaJsonParser
import com.scania.hud.data.signals.SignalRegistry
import com.scania.hud.data.usb.UsbSerialManager
import java.util.concurrent.Executors

/** Temporary Stage 1 diagnostics UI. */
class MainActivity : Activity() {
    private val registry = SignalRegistry()
    private val parser = ScaniaJsonParser()
    private val parserExecutor = Executors.newSingleThreadExecutor()
    private lateinit var statusView: TextView
    private lateinit var countersView: TextView
    private lateinit var valuesLayout: LinearLayout
    private lateinit var usb: UsbSerialManager

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        buildDiagnosticScreen()
        usb = UsbSerialManager(this, onLine = { line ->
            parserExecutor.execute {
                try { registry.update(parser.parse(line)); runOnUiThread { renderSnapshot() } }
                catch (_: Exception) { registry.markMalformed(); runOnUiThread { renderCountersOnly() } }
            }
        }, onStatus = { status -> runOnUiThread { statusView.text = status } })
        usb.start()
    }

    private fun buildDiagnosticScreen() {
        val page = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(24, 24, 24, 24); setBackgroundColor(0xff101820.toInt()) }
        page.addView(TextView(this).apply { text = "SCANIA HUD 2  •  INPUT DIAGNOSTICS"; textSize = 19f; setTextColor(0xfff2f4f5.toInt()) })
        statusView = TextView(this).apply { text = "USB: initializing…"; textSize = 14f; setTextColor(0xff8bc4a8.toInt()); setPadding(0, 18, 0, 8) }
        countersView = TextView(this).apply { textSize = 12f; setTextColor(0xffaebbc4.toInt()); setPadding(0, 4, 0, 18) }
        page.addView(statusView); page.addView(countersView)
        page.addView(TextView(this).apply { text = "JSON input fields"; textSize = 16f; setTextColor(0xfff2f4f5.toInt()); setPadding(0, 8, 0, 12) })
        valuesLayout = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        page.addView(valuesLayout)
        setContentView(ScrollView(this).apply { addView(page) })
        renderSnapshot()
    }

    private fun renderCountersOnly() {
        val s = registry.snapshot(); countersView.text = "Packets: ${s.packetCount}    Invalid: ${s.malformedCount}"
    }
    private fun renderSnapshot() {
        val s = registry.snapshot(); val age = if (s.lastPacketAtMs == 0L) "no data" else "${System.currentTimeMillis() - s.lastPacketAtMs} ms ago"
        countersView.text = "Packets: ${s.packetCount}    Invalid: ${s.malformedCount}    Last packet: $age"
        valuesLayout.removeAllViews()
        if (s.signals.isEmpty()) {
            valuesLayout.addView(TextView(this).apply { text = "Waiting for the first JSON line from ESP32…"; setTextColor(0xffaebbc4.toInt()) }); return
        }
        s.signals.toSortedMap().forEach { (key, signal) ->
            val row = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL; setPadding(0, 8, 0, 8) }
            row.addView(TextView(this).apply { text = key; textSize = 14f; setTextColor(0xff9eb5c4.toInt()) }, LinearLayout.LayoutParams(0, -2, 1f))
            row.addView(TextView(this).apply { text = signal.displayValue(); textSize = 16f; setTextColor(0xfff2f4f5.toInt()); gravity = Gravity.END }, LinearLayout.LayoutParams(0, -2, 1f))
            valuesLayout.addView(row)
            valuesLayout.addView(View(this).apply { setBackgroundColor(0xff263640.toInt()) }, LinearLayout.LayoutParams(-1, 1))
        }
    }
    override fun onDestroy() { if (::usb.isInitialized) usb.stop(); parserExecutor.shutdownNow(); super.onDestroy() }
}
