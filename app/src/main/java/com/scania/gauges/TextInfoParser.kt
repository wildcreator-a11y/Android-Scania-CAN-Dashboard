package com.scania.gauges

class TextInfoParser(private val store: TextInfoStore) {

    private companion object {
        const val CAN_TP_CM = 0x18ECFF25
        const val CAN_TP_DT = 0x18EBFF25
        const val PGN_VIN = 0x00FEEC
        const val PGN_DRIVER_CARD = 0x00FE6B
    }

    private var currentPgn: Int = -1
    private var expectedPackets: Int = 0
    private var receivedPackets: Int = 0
    private val buffer = ByteArray(1785)
    private var cursor = 0

    fun onFrame(frame: CanFrame) {
        when (frame.id) {
            CAN_TP_CM -> onTpCm(frame)
            CAN_TP_DT -> onTpDt(frame)
        }
    }

    private fun onTpCm(f: CanFrame) {
        if (f.dlc < 8) return
        val control = f.data[0].toInt() and 0xFF
        if (control != 0x20 && control != 0x10) return

        val totalBytes = f.data[1].toInt() and 0xFF
        val packetsFromHeader = f.data[2].toInt() and 0xFF
        val packetsAlt = f.data[3].toInt() and 0xFF

        // У Scania data[2] = 0, data[3] = реальное число пакетов.
        // Если оба нулевые — считаем из totalBytes.
        val expected = when {
            packetsFromHeader in 1..255 -> packetsFromHeader
            packetsAlt in 1..255 -> packetsAlt
            else -> (totalBytes + 6) / 7
        }

        val pgn = (f.data[5].toInt() and 0xFF) or
                ((f.data[6].toInt() and 0xFF) shl 8) or
                ((f.data[7].toInt() and 0xFF) shl 16)

        currentPgn = pgn
        expectedPackets = expected
        receivedPackets = 0
        cursor = 0
        buffer.fill(0)
        if (totalBytes > buffer.size || expected <= 0) currentPgn = -1
    }

    private fun onTpDt(f: CanFrame) {
        if (currentPgn < 0 || f.dlc < 8) return
        val seq = f.data[0].toInt() and 0xFF
        if (seq != receivedPackets + 1) {
            currentPgn = -1
            return
        }
        receivedPackets = seq
        for (i in 1..7) {
            if (cursor < buffer.size) buffer[cursor++] = f.data[i]
        }
        if (receivedPackets >= expectedPackets) finish()
    }

    private fun finish() {
        val data = buffer.copyOf(cursor)
        when (currentPgn) {
            PGN_VIN -> handleVin(data)
            PGN_DRIVER_CARD -> handleDriverCard(data)
        }
        currentPgn = -1
    }

    private fun handleVin(data: ByteArray) {
        val raw = asciiString(data)
        val clean = extractVin(raw)
        if (clean.isNotEmpty()) {
            store.vinRaw = raw
            store.vin = clean
        }
    }

    private fun handleDriverCard(data: ByteArray) {
        val raw = asciiString(data)
        if (raw.isNotBlank()) {
            store.driverCardRaw = raw
            store.driverCard = raw.trim()
        }
    }

    private fun asciiString(bytes: ByteArray): String {
        val sb = StringBuilder()
        for (b in bytes) {
            val c = b.toInt() and 0xFF
            if (c in 0x20..0x7E) sb.append(c.toChar())
            else if (c == 0) break
        }
        return sb.toString()
    }

    private fun extractVin(raw: String): String {
        val idx = raw.indexOf("YS")
        if (idx >= 0 && raw.length - idx >= 17) {
            return raw.substring(idx, idx + 17).filter { it.isLetterOrDigit() }
        }
        val candidate = raw.filter { it.isLetterOrDigit() }
        if (candidate.length >= 17) return candidate.substring(0, 17)
        return ""
    }
}