package com.scania.gauges

import android.hardware.usb.*
import java.nio.ByteBuffer
import java.nio.ByteOrder

class GsUsbCanClient(
    private val manager: UsbManager,
    private val brp: Int = 24
) {
    private companion object {
        const val BREQ_HOST_FORMAT = 0
        const val BREQ_BITTIMING = 1
        const val BREQ_MODE = 2
        const val MODE_START = 1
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
            val conn = manager.openDevice(dev)
            if (conn == null) {
                errorListener?.invoke("openDevice=null (нет разрешения?)")
                return false
            }
            connection = conn

            var target: UsbInterface? = null
            for (i in 0 until dev.interfaceCount) {
                val intf = dev.getInterface(i)
                var inEp: UsbEndpoint? = null
                var outEp: UsbEndpoint? = null
                for (j in 0 until intf.endpointCount) {
                    val ep = intf.getEndpoint(j)
                    if (ep.type == UsbConstants.USB_ENDPOINT_XFER_BULK) {
                        if (ep.direction == UsbConstants.USB_DIR_IN) inEp = ep else outEp = ep
                    }
                }
                if (inEp != null && outEp != null) {
                    target = intf
                    epIn = inEp
                    epOut = outEp
                    intfId = intf.id
                    break
                }
            }
            if (target == null) {
                errorListener?.invoke("Нет интерфейса с двумя bulk-эндпоинтами")
                conn.close()
                return false
            }

            val claimed = conn.claimInterface(target, true)
            errorListener?.invoke("claimInterface=$claimed intfId=$intfId")
            if (!claimed) {
                conn.close()
                return false
            }

            val hf = ByteBuffer.allocate(4).order(ByteOrder.LITTLE_ENDIAN)
                .putInt(0x0000BEEF).array()
            val r1 = control(BREQ_HOST_FORMAT, hf)
            errorListener?.invoke("host_format=$r1 (ожидается 4)")
            if (r1 != 4) { conn.close(); return false }

            val bt = ByteBuffer.allocate(20).order(ByteOrder.LITTLE_ENDIAN)
            bt.putInt(1)      // prop_seg
            bt.putInt(4)      // phase_seg1
            bt.putInt(2)      // phase_seg2
            bt.putInt(1)      // sjw
            bt.putInt(brp)    // brp из настроек
            val r2 = control(BREQ_BITTIMING, bt.array())
            errorListener?.invoke("bittiming=$r2 (ожидается 20), brp=$brp")
            if (r2 != 20) { conn.close(); return false }

            val md = ByteBuffer.allocate(8).order(ByteOrder.LITTLE_ENDIAN)
            md.putInt(MODE_START); md.putInt(0)
            val r3 = control(BREQ_MODE, md.array())
            errorListener?.invoke("mode_start=$r3 (ожидается 8)")
            if (r3 != 8) { conn.close(); return false }

            running = true
            thread = Thread({ readLoop() }, "GSUSB-CAN").also { it.start() }
            true
        } catch (e: Exception) {
            errorListener?.invoke("Exception: ${e.javaClass.simpleName}: ${e.message}")
            false
        }
    }

    private fun control(request: Int, data: ByteArray): Int =
        connection?.controlTransfer(0x41, request, 0, intfId, data, data.size, 500) ?: -1

private fun readLoop() {
    val buf = ByteArray(20)
    val bb = ByteBuffer.wrap(buf).order(ByteOrder.LITTLE_ENDIAN)
    var firstFrame = true
    var errCount = 0
    while (running) {
        try {
            val n = connection?.bulkTransfer(epIn, buf, 20, 1000) ?: -1
            if (n < 0) {
                errCount++
                if (errCount > 20) break
                try { Thread.sleep(50) } catch (_: InterruptedException) {}
                continue
            }
            if (n != 20) continue
            errCount = 0
            if (firstFrame) {
                errorListener?.invoke("первый кадр CAN получен")
                firstFrame = false
            }
            bb.rewind()
            bb.int
            val canIdRaw = bb.int
            val dlc = bb.get().toInt() and 0xFF
            bb.get(); bb.get(); bb.get()
            val data = ByteArray(8); bb.get(data)
            val id = canIdRaw and 0x1FFFFFFF
            frameListener?.invoke(CanFrame(id, data, if (dlc > 8) 8 else dlc))
        } catch (e: Exception) {
            if (!running) break
            errCount++
            if (errCount > 20) break
            try { Thread.sleep(50) } catch (_: InterruptedException) {}
        }
    }
}
    fun close() {
        running = false
        try { connection?.close() } catch (_: Exception) {}
    }
}