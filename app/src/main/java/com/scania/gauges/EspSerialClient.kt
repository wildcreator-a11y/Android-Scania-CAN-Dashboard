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
    @Volatile private var lastRxMs = 0L
    private var thread: Thread? = null
    var listener: ((String) -> Unit)? = null
    private val line = StringBuilder()

    fun isRunning(): Boolean = running && (thread?.isAlive == true)

    fun open(manager: UsbManager, driver: UsbSerialDriver): Boolean {
        close()
        return try {
            val dev: UsbDevice = driver.device
            connection = manager.openDevice(dev)
            if (connection == null) return false
            port = driver.ports[0]
            port?.open(connection)
            port?.setParameters(115200, 8, UsbSerialPort.STOPBITS_1, UsbSerialPort.PARITY_NONE)
            try {
                port?.dtr = true
                port?.rts = true
            } catch (_: Exception) {}
            running = true
            lastRxMs = System.currentTimeMillis()
            thread = Thread({ readLoop() }, "ESP-UART").also { it.start() }
            true
        } catch (_: Exception) {
            close()
            false
        }
    }

    private fun readLoop() {
        val buf = ByteArray(256)
        var errCount = 0
        try {
            while (running) {
                try {
                    val n = port?.read(buf, 250) ?: -1
                    if (n < 0) {
                        errCount++
                        if (errCount > 15) break
                        try { Thread.sleep(50) } catch (_: InterruptedException) { break }
                        continue
                    }
                    if (n > 0) {
                        errCount = 0
                        lastRxMs = System.currentTimeMillis()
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
                    }
                } catch (_: InterruptedException) {
                    break
                } catch (_: Exception) {
                    if (!running) break
                    errCount++
                    if (errCount > 15) break
                    try { Thread.sleep(50) } catch (_: InterruptedException) { break }
                }
            }
        } finally {
            running = false
            try { port?.close() } catch (_: Exception) {}
            try { connection?.close() } catch (_: Exception) {}
            port = null
            connection = null
        }
    }

    fun sendLine(s: String) {
        val p = port ?: return
        if (!running) return
        try {
            p.write((s + "\n").toByteArray(Charsets.UTF_8), 200)
        } catch (_: Exception) {
            // При ошибке записи помечаем соединение разорванным, чтобы сервис переподключил порт
            running = false
        }
    }

    fun close() {
        running = false
        thread?.interrupt()
        try { port?.close() } catch (_: Exception) {}
        try { connection?.close() } catch (_: Exception) {}
        port = null
        connection = null
    }
}
