package com.scania.gauges

class CanDecoder(private val store: SignalStore) {

    fun decode(frame: CanFrame, sink: (String, Float) -> Unit) {
        store.byCanId(frame.id).forEach { def ->
            if (!def.enabled) return@forEach

            if (def.selectorByte >= 0 && def.selectorByte < frame.dlc) {
                val sel = frame.data[def.selectorByte].toInt() and 0xFF
                if (sel != def.selectorValue) return@forEach
            }

            val raw: Long = if (def.bitStart >= 0 && def.bitLength > 0) {
                if (def.startByte >= frame.dlc) return@forEach
                val b = frame.data[def.startByte].toInt() and 0xFF
                ((b shr def.bitStart) and ((1 shl def.bitLength) - 1)).toLong()
            } else {
                if (def.startByte + def.length > frame.dlc) return@forEach
                var v = 0L
                if (def.littleEndian) {
                    for (i in 0 until def.length) {
                        v = v or ((frame.data[def.startByte + i].toLong() and 0xFF) shl (8 * i))
                    }
                } else {
                    for (i in 0 until def.length) {
                        v = (v shl 8) or (frame.data[def.startByte + i].toLong() and 0xFF)
                    }
                }
                v
            }

            val value = raw * def.scale + def.offset
            sink(def.id, value)
        }
    }
}