package com.scania.gauges

import android.hardware.usb.*
import java.nio.ByteBuffer
import java.nio.ByteOrder

class GsUsbCanClient(private val manager: UsbManager) {
    private companion object {
        const val BREQ_HOST_FORMAT = 0
        const val BREQ_BITTIMING = 1
        const val BREQ_MODE = 2
    }

    private var connection: UsbDeviceConnection? = null
    private var epIn: UsbEndpoint? = null
    private var epOut: UsbEndpoint? = null
    private var intfId: Int = 0
    @Volatile private var running = false
    private var thread: Thread? = null

    var frameListener: ((CanFrame) -> Unit)? = null
    var errorListener: ((String) -> Unit)? = null

    fun open(dev: UsbDevice): Boolean {
        return try {
            connection = manager.openDevice(dev) ?: return false

            var target: UsbInterface? = null
            for (i in 0 until dev.interfaceCount) {
                val intf = dev.getInterface(i)
                var inEp: UsbEndpoint? = null
                var outEp: UsbEndpoint? = null
                for (j in 0 until intf.endpointCount) {
                    val ep = intf.getEndpoint(j)
                    if (ep.type != UsbConstants.USB_ENDPOINT_XFER_BULK) continue
                    if (ep.direction == UsbConstants.USB_DIR_IN) inEp = ep else outEp = ep
                }
                if (inEp != null && outEp != null) {
                    target = intf
                    epIn = inEp
                    epOut = outEp
                    break
                }
            }
            if (target == null) return false
            intfId = target.id
            connection?.claimInterface(target, true)

            // host format 0x0000BEEF
            control(BREQ_HOST_FORMAT, ByteBuffer.allocate(4)
                .order(ByteOrder.LITTLE_ENDIAN).putInt(0x0000BEEF).array())

            // 500 kbit/s, 48 MHz: brp=12, prop=1, phase1=4, phase2=2, sjw=1
            val bt = ByteBuffer.allocate(20).order(ByteOrder.LITTLE_ENDIAN)
            bt.putInt(1); bt.putInt(4); bt.putInt(2); bt.putInt(1); bt.putInt(12)
            control(BREQ_BITTIMING, bt.array())

            // mode start=1, flags=0
            control(BREQ_MODE, ByteBuffer.allocate(8)
                .order(ByteOrder.LITTLE_ENDIAN).putInt(1).putInt(0).array())

            running = true
            thread = Thread({ readLoop() }, "GSUSB-CAN").also { it.start() }
            true
        } catch (e: Exception) {
            errorListener?.invoke(e.toString())
            false
        }
    }

    private fun control(request: Int, data: ByteArray): Int? =
        connection?.controlTransfer(0x41, request, 0, intfId, data, data.size, 500)

    private fun readLoop() {
        val buf = ByteArray(20)
        val bb = ByteBuffer.wrap(buf).order(ByteOrder.LITTLE_ENDIAN)
        while (running) {
            try {
                val n = connection?.bulkTransfer(epIn, buf, 20, 1000) ?: 0
                if (n != 20) continue
                bb.rewind()
                bb.int                 // echo_id
                val canIdRaw = bb.int
                val dlc = bb.get().toInt() and 0xFF
                bb.get(); bb.get(); bb.get()   // channel, flags, reserved
                val data = ByteArray(8)
                bb.get(data)
                val id = canIdRaw and 0x1FFFFFFF
                frameListener?.invoke(CanFrame(id, data, if (dlc > 8) 8 else dlc))
            } catch (e: Exception) {
                if (!running) break
                errorListener?.invoke(e.toString())
            }
        }
    }

    fun close() {
        running = false
        try { connection?.close() } catch (_: Exception) {}
    }
}