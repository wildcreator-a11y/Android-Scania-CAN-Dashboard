package com.scania.gauges

import android.app.Activity
import android.content.Context
import android.hardware.usb.UsbDevice
import android.hardware.usb.UsbManager
import com.hoho.android.usbserial.driver.UsbSerialProber

class UsbConnectionManager(private val activity: Activity) {
    private val app: App get() = activity.application as App
    private val settings: AppSettings get() = app.settings

    private val mgr: UsbManager
        get() = activity.getSystemService(Context.USB_SERVICE) as UsbManager

    fun autoConnect() {
        if (app.esp == null && settings.espVendorId >= 0) {
            val dev = mgr.deviceList.values.firstOrNull {
                it.vendorId == settings.espVendorId && it.productId == settings.espProductId
            }
            if (dev != null && mgr.hasPermission(dev)) openEsp(dev)
        }
        if (app.can == null && settings.canEnabled && settings.canVendorId >= 0) {
            val dev = mgr.deviceList.values.firstOrNull {
                it.vendorId == settings.canVendorId && it.productId == settings.canProductId
            }
            if (dev != null && mgr.hasPermission(dev)) openCanable(dev)
        }
    }

    fun manualConnect() {
        if (app.esp == null && settings.espVendorId >= 0) {
            val dev = mgr.deviceList.values.firstOrNull {
                it.vendorId == settings.espVendorId && it.productId == settings.espProductId
            }
            if (dev != null) {
                if (mgr.hasPermission(dev)) openEsp(dev)
                else UsbPermissionHelper.request(mgr, dev, activity) { g ->
                    if (g) openEsp(dev)
                }
            }
        }
        if (app.can == null && settings.canEnabled && settings.canVendorId >= 0) {
            val dev = mgr.deviceList.values.firstOrNull {
                it.vendorId == settings.canVendorId && it.productId == settings.canProductId
            }
            if (dev != null) {
                if (mgr.hasPermission(dev)) openCanable(dev)
                else UsbPermissionHelper.request(mgr, dev, activity) { g ->
                    if (g) openCanable(dev)
                }
            }
        }
    }
    
    fun handleAttach(dev: UsbDevice) {
        if (dev.vendorId == settings.espVendorId && dev.productId == settings.espProductId) {
            app.esp?.close(); app.esp = null
        }
        if (dev.vendorId == settings.canVendorId && dev.productId == settings.canProductId) {
            app.can?.close(); app.can = null
        }
        manualConnect()
    }

    fun handleDetach(dev: UsbDevice) {
    if (dev.vendorId == settings.espVendorId && dev.productId == settings.espProductId) {
        app.esp?.close(); app.esp = null
    }
    if (dev.vendorId == settings.canVendorId && dev.productId == settings.canProductId) {
        app.j1939Client.stop()
        app.can?.close(); app.can = null
    }
    }

    fun isEspConnected(): Boolean = app.esp != null
    fun isCanConnected(): Boolean = app.can != null

    private fun openEsp(dev: UsbDevice) {
        val drivers = UsbSerialProber.getDefaultProber().findAllDrivers(mgr)
        val drv = drivers.firstOrNull { it.device == dev } ?: return
        val client = EspSerialClient()
        if (client.open(mgr, drv)) {
            app.esp = client
            app.repo.attachEsp(client)
        }
    }

    private fun openCanable(dev: UsbDevice) {
    val client = GsUsbCanClient(mgr, settings.canBrp())
    client.errorListener = {}
    if (client.open(dev)) {
        app.can = client
        app.repo.attachCan(client)
        app.j1939Client.start()
    }
}

    fun disconnectAll() {
    app.j1939Client.stop()
    app.esp?.close(); app.esp = null
    app.can?.close(); app.can = null
    }
}