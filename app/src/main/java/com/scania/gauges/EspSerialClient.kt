package com.scania.gauges

import android.hardware.usb.UsbDevice
import android.hardware.usb.UsbDeviceConnection
import android.hardware.usb.UsbManager
import com.hoho.android.usbserial.driver.UsbSerialDriver
import com.hoho.android.usbserial.driver.UsbSerialPort

class EspSerialClient {
    private var port: UsbSerialPort? = null
    private var connection: UsbDeviceConnection? = null
    @Volatile private var running = false
    private var thread: Thread? = null
    var listener: ((String) -> Unit)? = null
    private val line = StringBuilder()

    fun open(manager: UsbManager, driver: UsbSerialDriver): Boolean {
        return try {
            val dev: UsbDevice = driver.device
            connection = manager.openDevice(dev)
            if (connection == null) return false
            port = driver.ports[0]
            port?.open(connection)
            port?.setParameters(115200, 8, UsbSerialPort.STOPBITS_1, UsbSerialPort.PARITY_NONE)
            running = true
            thread = Thread({ readLoop() }, "ESP-UART").also { it.start() }
            true
        } catch (_: Exception) {
            false
        }
    }

    private fun readLoop() {
    val buf = ByteArray(256)
    var errCount = 0
    while (running) {
        try {
            val n = port?.read(buf, 200) ?: 0
            if (n > 0) errCount = 0
            for (i in 0 until n) {
                val c = (buf[i].toInt() and 0xFF).toChar()
                if (c == '\n' || c == '\r') {
                    if (line.isNotEmpty()) {
                        val s = line.toString()
                        line.setLength(0)
                        listener?.invoke(s)
                    }
                } else if (line.length < 4096) {
                    line.append(c)
                } else {
                    line.setLength(0)
                }
            }
        } catch (_: Exception) {
            if (!running) break
            errCount++
            if (errCount > 20) break
            try { Thread.sleep(50) } catch (_: InterruptedException) {}
        }
    }
}

    fun sendLine(s: String) {
        if (port == null || !running) return
        try {
            port?.write((s + "\n").toByteArray(), 200)
        } catch (_: Exception) {}
    }

    fun close() {
        running = false
        try { port?.close() } catch (_: Exception) {}
        try { connection?.close() } catch (_: Exception) {}
    }
}