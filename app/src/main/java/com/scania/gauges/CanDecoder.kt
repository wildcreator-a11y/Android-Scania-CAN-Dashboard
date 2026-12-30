package com.scania.gauges

class CanDecoder(private val store: SignalStore) {

    fun decode(frame: CanFrame, sink: (String, Float) -> Unit) {
        val list = store.byCanId(frame.id)
        for (idx in list.indices) {
            val def = list[idx]
            if (!def.enabled) continue

            if (def.selectorByte >= 0 && def.selectorByte < frame.dlc) {
                val sel = (frame.data[def.selectorByte].toInt() and 0xFF) and def.selectorMask
                if (sel != (def.selectorValue and def.selectorMask)) continue
            }

            val raw: Long = if (def.bitStart >= 0 && def.bitLength > 0) {
                if (def.startByte >= frame.dlc) continue
                val b = frame.data[def.startByte].toInt() and 0xFF
                ((b shr def.bitStart) and ((1 shl def.bitLength) - 1)).toLong()
            } else {
                if (def.startByte + def.length > frame.dlc) continue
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
                val invalid = when (def.length) {
                    1 -> v >= 0xFE
                    2 -> v >= 0xFE00
                    4 -> v >= 0xFE000000L
                    else -> false
                }
                if (invalid) continue
                v
            }

            val value = raw * def.scale + def.offset
            sink(def.id, value)
        }
    }
}
