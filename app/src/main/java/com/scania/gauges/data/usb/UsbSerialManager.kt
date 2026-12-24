package com.scania.gauges.data.usb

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
import java.io.ByteArrayOutputStream
import java.io.IOException
import java.util.concurrent.Executors

/** USB serial input for newline-delimited JSON. Uses the library's multi-driver default prober. */
class UsbSerialManager(
    context: Context,
    private val onLine: (String) -> Unit,
    private val onStatus: (String) -> Unit
) {
    private val appContext = context.applicationContext
    private val usbManager = appContext.getSystemService(Context.USB_SERVICE) as UsbManager
    private val ioExecutor = Executors.newSingleThreadExecutor()
    private val lineBuffer = ByteArrayOutputStream()
    private var droppingOverlongLine = false
    private var port: UsbSerialPort? = null
    private var ioManager: SerialInputOutputManager? = null
    @Volatile private var activeDeviceId: Int? = null
    private var activeDeviceLabel: String? = null
    private var pendingDeviceId: Int? = null
    private val permissionAction = "${appContext.packageName}.USB_PERMISSION"
    private var receiverRegistered = false

    private val usbReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context?, intent: Intent?) {
            when (intent?.action) {
                permissionAction -> {
                    val device = getUsbDevice(intent) 
                    if (device != null && intent.getBooleanExtra(UsbManager.EXTRA_PERMISSION_GRANTED, false)) {
                        pendingDeviceId = null
                        openDevice(device)
                    } else {
                        pendingDeviceId = null
                        onStatus("USB: permission denied")
                    }
                }
                UsbManager.ACTION_USB_DEVICE_ATTACHED -> {
                    onStatus("USB: adapter detected, checking driver…")
                    connect()
                }
                UsbManager.ACTION_USB_DEVICE_DETACHED -> {
                    val detached = getUsbDevice(intent)
                    if (detached != null && detached.deviceId == activeDeviceId) {
                        closePort()
                        onStatus("USB: adapter disconnected")
                        connect()
                    } else if (detached != null && detached.deviceId == pendingDeviceId) {
                        pendingDeviceId = null
                        onStatus("USB: adapter removed before permission")
                    }
                }
            }
        }
    }

    private fun getUsbDevice(intent: Intent): UsbDevice? {
        @Suppress("DEPRECATION")
        return if (Build.VERSION.SDK_INT >= 33) intent.getParcelableExtra(UsbManager.EXTRA_DEVICE, UsbDevice::class.java)
        else intent.getParcelableExtra(UsbManager.EXTRA_DEVICE)
    }

    fun start() {
        if (!receiverRegistered) {
            val filter = IntentFilter().apply {
                addAction(permissionAction)
                addAction(UsbManager.ACTION_USB_DEVICE_ATTACHED)
                addAction(UsbManager.ACTION_USB_DEVICE_DETACHED)
            }
            if (Build.VERSION.SDK_INT >= 33) appContext.registerReceiver(usbReceiver, filter, Context.RECEIVER_NOT_EXPORTED)
            else {
                @Suppress("DEPRECATION")
                appContext.registerReceiver(usbReceiver, filter)
            }
            receiverRegistered = true
        }
        connect()
    }

    /** Re-scan connected USB devices. Safe to call from the UI thread. */
    @Synchronized fun connect() {
        if (port != null) {
            onStatus(activeDescription())
            return
        }
        val drivers = try { UsbSerialProber.getDefaultProber().findAllDrivers(usbManager) }
        catch (e: Exception) {
            onStatus("USB: scan error — ${e.message ?: e.javaClass.simpleName}")
            return
        }
        val driver = drivers.firstOrNull()
        if (driver == null) {
            pendingDeviceId = null
            onStatus("USB: supported serial adapter not found. Connect a USB-to-Serial adapter and tap Rescan.")
            return
        }
        val device = driver.device
        if (!usbManager.hasPermission(device)) {
            if (pendingDeviceId == device.deviceId) {
                onStatus("USB: waiting for permission…")
                return
            }
            pendingDeviceId = device.deviceId
            val flags = PendingIntent.FLAG_UPDATE_CURRENT or
                (if (Build.VERSION.SDK_INT >= 31) PendingIntent.FLAG_MUTABLE else 0)
            val permissionIntent = PendingIntent.getBroadcast(
                appContext, device.deviceId,
                Intent(permissionAction).setPackage(appContext.packageName), flags
            )
            usbManager.requestPermission(device, permissionIntent)
            onStatus("USB: permission requested for ${deviceName(device)}")
        } else {
            openDevice(device)
        }
    }

    @Synchronized private fun openDevice(device: UsbDevice) {
        if (port != null && activeDeviceId == device.deviceId) return
        closePort()
        try {
            val driver = UsbSerialProber.getDefaultProber().findAllDrivers(usbManager)
                .firstOrNull { it.device.deviceId == device.deviceId }
                ?: throw IOException("No supported serial driver for this USB device")
            val serialPort = driver.ports.firstOrNull() ?: throw IOException("USB serial driver has no ports")
            val connection = usbManager.openDevice(device) ?: throw IOException("Cannot open USB device")
            try {
                serialPort.open(connection)
                serialPort.setParameters(115200, 8, UsbSerialPort.STOPBITS_1, UsbSerialPort.PARITY_NONE)
            } catch (e: Exception) {
                try { serialPort.close() } catch (_: Exception) { }
                connection.close()
                throw e
            }
            port = serialPort
            activeDeviceId = device.deviceId
            activeDeviceLabel = "${deviceName(device)} (${hex(device.vendorId)}:${hex(device.productId)})"
            resetLineBuffer()
            val manager = SerialInputOutputManager(serialPort, object : SerialInputOutputManager.Listener {
                override fun onNewData(data: ByteArray) { consume(data) }
                override fun onRunError(e: Exception) {
                    if (activeDeviceId != null) {
                        onStatus("USB: read error — ${e.message ?: e.javaClass.simpleName}")
                        closePort()
                    }
                }
            })
            ioManager = manager
            ioExecutor.submit(manager)
            onStatus("USB: connected — ${deviceName(device)} (${hex(device.vendorId)}:${hex(device.productId)}), 115200 8N1")
        } catch (e: Exception) {
            onStatus("USB: connection error — ${e.message ?: e.javaClass.simpleName}")
            closePort()
        }
    }

    private fun deviceName(device: UsbDevice): String =
        device.productName?.takeIf { it.isNotBlank() } ?: device.deviceName ?: "USB serial device"

    private fun hex(value: Int) = value.toString(16).uppercase().padStart(4, '0')

    private fun activeDescription(): String = "USB: connected — ${activeDeviceLabel ?: "serial adapter"}, 115200 8N1"

    private fun resetLineBuffer() = synchronized(lineBuffer) {
        lineBuffer.reset()
        droppingOverlongLine = false
    }

    /** Handles partial and multiple lines in one read; drops an overlong line until its newline. */
    private fun consume(bytes: ByteArray) = synchronized(lineBuffer) {
        bytes.forEach { byte ->
            if (byte == '\n'.code.toByte()) {
                if (!droppingOverlongLine) {
                    val line = lineBuffer.toByteArray().toString(Charsets.UTF_8).trim()
                    if (line.isNotEmpty()) onLine(line)
                }
                lineBuffer.reset()
                droppingOverlongLine = false
            } else if (!droppingOverlongLine && byte != '\r'.code.toByte()) {
                if (lineBuffer.size() < MAX_LINE_BYTES) lineBuffer.write(byte.toInt())
                else {
                    lineBuffer.reset()
                    droppingOverlongLine = true
                }
            }
        }
    }

    @Synchronized fun closePort() {
        try { ioManager?.stop() } catch (_: Exception) { }
        ioManager = null
        try { port?.close() } catch (_: Exception) { }
        port = null
        activeDeviceId = null
        activeDeviceLabel = null
        resetLineBuffer()
    }

    fun stop() {
        closePort()
        if (receiverRegistered) {
            try { appContext.unregisterReceiver(usbReceiver) } catch (_: Exception) { }
            receiverRegistered = false
        }
        ioExecutor.shutdownNow()
    }

    companion object { private const val MAX_LINE_BYTES = 8192 }
}
