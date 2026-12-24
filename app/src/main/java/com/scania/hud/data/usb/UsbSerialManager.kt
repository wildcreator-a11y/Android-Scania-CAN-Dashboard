package com.scania.hud.data.usb

import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.hardware.usb.UsbDevice
import android.hardware.usb.UsbManager
import android.os.Build
import com.hoho.android.usbserial.driver.UsbSerialPort
import com.hoho.android.usbserial.driver.UsbSerialProber
import com.hoho.android.usbserial.util.SerialInputOutputManager
import java.io.IOException
import java.util.concurrent.Executors

/** USB serial owner: newline-delimited JSON from ESP32, CH340-compatible, 115200 8N1. */
class UsbSerialManager(context: Context, private val onLine: (String) -> Unit, private val onStatus: (String) -> Unit) {
    private val appContext = context.applicationContext
    private val usbManager = appContext.getSystemService(Context.USB_SERVICE) as UsbManager
    private val executor = Executors.newSingleThreadExecutor()
    private var port: UsbSerialPort? = null
    private var ioManager: SerialInputOutputManager? = null
    private val lineBuffer = StringBuilder()
    private val permissionAction = "${appContext.packageName}.USB_PERMISSION"
    private var receiverRegistered = false

    private val permissionReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context?, intent: Intent?) {
            if (intent?.action != permissionAction) return
            @Suppress("DEPRECATION")
            val device = intent.getParcelableExtra<UsbDevice>(UsbManager.EXTRA_DEVICE)
            if (intent.getBooleanExtra(UsbManager.EXTRA_PERMISSION_GRANTED, false) && device != null) openDevice(device)
            else onStatus("USB: permission denied")
        }
    }

    fun start() {
        val filter = IntentFilter(permissionAction)
        if (Build.VERSION.SDK_INT >= 33) appContext.registerReceiver(permissionReceiver, filter, Context.RECEIVER_NOT_EXPORTED)
        else {
            @Suppress("DEPRECATION")
            appContext.registerReceiver(permissionReceiver, filter)
        }
        receiverRegistered = true
        connect()
    }

    fun connect() {
        val driver = UsbSerialProber.getDefaultProber().findAllDrivers(usbManager).firstOrNull()
        if (driver == null) { onStatus("USB: serial adapter not found"); return }
        val device = driver.device
        if (!usbManager.hasPermission(device)) {
            val permissionIntent = PendingIntent.getBroadcast(appContext, 0, Intent(permissionAction).setPackage(appContext.packageName), PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_MUTABLE)
            usbManager.requestPermission(device, permissionIntent)
            onStatus("USB: waiting for permission")
        } else openDevice(device)
    }

    @Synchronized private fun openDevice(device: UsbDevice) {
        closePort()
        try {
            val driver = UsbSerialProber.getDefaultProber().findAllDrivers(usbManager).firstOrNull { it.device.deviceId == device.deviceId }
                ?: throw IOException("Serial driver disappeared")
            val connection = usbManager.openDevice(device) ?: throw IOException("Cannot open USB device")
            val serialPort = driver.ports.first()
            serialPort.open(connection)
            serialPort.setParameters(115200, 8, UsbSerialPort.STOPBITS_1, UsbSerialPort.PARITY_NONE)
            port = serialPort
            synchronized(lineBuffer) { lineBuffer.setLength(0) }
            ioManager = SerialInputOutputManager(serialPort, object : SerialInputOutputManager.Listener {
                override fun onNewData(data: ByteArray) { consume(data) }
                override fun onRunError(e: Exception) { onStatus("USB: read error — ${e.message ?: e.javaClass.simpleName}"); closePort() }
            }).also { executor.submit(it) }
            onStatus("USB: connected (${device.vendorId.toString(16)}:${device.productId.toString(16)}) @ 115200")
        } catch (e: Exception) { onStatus("USB: connection error — ${e.message ?: e.javaClass.simpleName}"); closePort() }
    }

    private fun consume(bytes: ByteArray) = synchronized(lineBuffer) {
        bytes.forEach { byte ->
            when (val c = (byte.toInt() and 0xff).toChar()) {
                '\n' -> { val line = lineBuffer.toString().trim(); lineBuffer.setLength(0); if (line.isNotEmpty()) onLine(line) }
                '\r' -> Unit
                else -> if (lineBuffer.length < 8192) lineBuffer.append(c) else lineBuffer.setLength(0)
            }
        }
    }

    @Synchronized fun closePort() {
        try { ioManager?.stop() } catch (_: Exception) { }
        ioManager = null
        try { port?.close() } catch (_: Exception) { }
        port = null
    }
    fun stop() {
        closePort()
        if (receiverRegistered) try { appContext.unregisterReceiver(permissionReceiver) } catch (_: Exception) { }
        receiverRegistered = false
        executor.shutdownNow()
    }
}
