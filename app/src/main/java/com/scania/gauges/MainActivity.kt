package com.scania.gauges

import android.app.Activity
import android.os.Bundle
import android.view.Gravity
import android.view.View
import android.widget.Button
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import com.scania.gauges.data.json.ScaniaJsonParser
import com.scania.gauges.data.signals.SignalRegistry
import com.scania.gauges.data.usb.UsbSerialManager
import java.util.concurrent.Executors

/** Stage 1: USB serial connection and live JSON diagnostics. */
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
        usb = UsbSerialManager(
            this,
            onLine = { line ->
                parserExecutor.execute {
                    try {
                        registry.update(parser.parse(line))
                        runOnUiThread { renderSnapshot() }
                    } catch (_: Exception) {
                        registry.markMalformed()
                        runOnUiThread { renderCountersOnly() }
                    }
                }
            },
            onStatus = { status -> runOnUiThread { statusView.text = status } }
        )
        usb.start()
    }

    private fun buildDiagnosticScreen() {
        val page = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(24, 24, 24, 24)
            setBackgroundColor(0xff101820.toInt())
        }
        page.addView(TextView(this).apply {
            text = "SCANIA GAUGES  •  USB / JSON DIAGNOSTICS"
            textSize = 19f
            setTextColor(0xfff2f4f5.toInt())
        })
        statusView = TextView(this).apply {
            text = "USB: initializing…"
            textSize = 14f
            setTextColor(0xff8bc4a8.toInt())
            setPadding(0, 18, 0, 8)
        }
        page.addView(statusView)
        page.addView(Button(this).apply {
            text = "Rescan USB"
            isAllCaps = false
            setOnClickListener { usb.connect() }
        })
        countersView = TextView(this).apply {
            textSize = 12f
            setTextColor(0xffaebbc4.toInt())
            setPadding(0, 12, 0, 18)
        }
        page.addView(countersView)
        page.addView(TextView(this).apply {
            text = "Received JSON fields"
            textSize = 16f
            setTextColor(0xfff2f4f5.toInt())
            setPadding(0, 8, 0, 12)
        })
        valuesLayout = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        page.addView(valuesLayout)
        setContentView(ScrollView(this).apply { addView(page) })
        renderSnapshot()
    }

    private fun renderCountersOnly() {
        val snapshot = registry.snapshot()
        countersView.text = "Packets: ${snapshot.packetCount}    Invalid JSON: ${snapshot.malformedCount}"
    }

    private fun renderSnapshot() {
        val snapshot = registry.snapshot()
        val age = if (snapshot.lastPacketAtMs == 0L) "waiting" else "${System.currentTimeMillis() - snapshot.lastPacketAtMs} ms ago"
        countersView.text = "Packets: ${snapshot.packetCount}    Invalid JSON: ${snapshot.malformedCount}    Last packet: $age"
        valuesLayout.removeAllViews()
        if (snapshot.signals.isEmpty()) {
            valuesLayout.addView(TextView(this).apply {
                text = "Waiting for the first JSON line from ESP32…\n\nSerial: 115200 baud, 8 data bits, no parity, 1 stop bit"
                setTextColor(0xffaebbc4.toInt())
                textSize = 14f
            })
            return
        }
        snapshot.signals.toSortedMap().forEach { (key, signal) ->
            val row = LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                setPadding(0, 8, 0, 8)
            }
            val valueColumn = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; gravity = Gravity.END }
            valueColumn.addView(TextView(this).apply {
                text = signal.displayValue()
                textSize = 16f
                setTextColor(0xfff2f4f5.toInt())
                gravity = Gravity.END
            })
            valueColumn.addView(TextView(this).apply {
                text = "updated ${System.currentTimeMillis() - signal.receivedAtMs} ms ago"
                textSize = 10f
                setTextColor(0xff82939e.toInt())
                gravity = Gravity.END
            })
            row.addView(TextView(this).apply {
                text = key
                textSize = 14f
                setTextColor(0xff9eb5c4.toInt())
            }, LinearLayout.LayoutParams(0, -2, 1f))
            row.addView(valueColumn, LinearLayout.LayoutParams(0, -2, 2f))
            valuesLayout.addView(row)
            valuesLayout.addView(View(this).apply { setBackgroundColor(0xff263640.toInt()) }, LinearLayout.LayoutParams(-1, 1))
        }
    }

    override fun onDestroy() {
        if (::usb.isInitialized) usb.stop()
        parserExecutor.shutdownNow()
        super.onDestroy()
    }
}
