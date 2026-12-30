package com.scania.gauges

import android.os.Handler
import android.os.Looper

class J1939Client(
    private val repo: TelemetryRepository,
    private val dtcStore: DtcStore,
    private val sender: (Int, ByteArray, Int) -> Boolean
) {
    companion object {
        const val REQUEST_ID = 0x18EA25F9.toInt()
        const val BAM_CM_ID = 0x18ECFF25.toInt()
        const val BAM_DT_ID = 0x18EBFF25.toInt()
        const val SA_FMS = 0x25
        const val REQUEST_PERIOD_MS = 5000L
        const val REQUEST_DM2_PERIOD_MS = 30000L
    }

    private val handler = Handler(Looper.getMainLooper())
    @Volatile private var running = false
    private var lastDm2Ms = 0L

    // BAM reassembly
    private var bamPgn: Int = -1
    private var bamExpected: Int = 0
    private var bamReceived: Int = 0
    private val bamBuf = ByteArray(1785)
    private var bamCursor: Int = 0

    private val task = object : Runnable {
        override fun run() {
            if (!running) return
            request(0x00FECA)   // DM1 — активные ошибки
            request(0x00FEF7)   // VEP1 — напряжение
            request(0x00FEB7)   // HRLFC — расход
            request(0x00FEF4)   // TPMS
            val now = System.currentTimeMillis()
            if (now - lastDm2Ms >= REQUEST_DM2_PERIOD_MS) {
                request(0x00FECB)   // DM2 — сохранённые ошибки
                lastDm2Ms = now
            }
            handler.postDelayed(this, REQUEST_PERIOD_MS)
        }
    }

    fun start() {
        if (running) return
        running = true
        handler.post(task)
    }

    fun stop() {
        running = false
        handler.removeCallbacks(task)
    }

    private fun request(pgn: Int) {
        val data = byteArrayOf(
            (pgn and 0xFF).toByte(),
            ((pgn shr 8) and 0xFF).toByte(),
            ((pgn shr 16) and 0xFF).toByte()
        )
        sender(REQUEST_ID, data, 3)
    }

    fun onFrame(frame: CanFrame) {
        val sa = frame.id and 0xFF
        when (frame.id) {
            BAM_CM_ID -> { onBamCm(frame); return }
            BAM_DT_ID -> { onBamDt(frame); return }
        }
        if (sa != SA_FMS) return
        val pgn = extractPgn(frame.id)
        val data = frame.data
        val dlc = frame.dlc
        when (pgn) {
            0xFECA -> handleDm1(data, dlc)
            0xFECB -> handleDm2(data, dlc)
            0xFEF7 -> handleVep1(data, dlc)
            0xFEB7 -> handleHrlfс(data, dlc)
            0xFEF4 -> handleTpms(data, dlc)
            0xFEE6 -> handleTd(data, dlc)
        }
    }

    private fun extractPgn(canId: Int): Int {
        val dp = (canId shr 24) and 0x03
        val pf = (canId shr 16) and 0xFF
        val ps = (canId shr 8) and 0xFF
        return if (pf < 240) (dp shl 16) or (pf shl 8)
        else (dp shl 16) or (pf shl 8) or ps
    }

    // -------- BAM --------
    private fun onBamCm(f: CanFrame) {
        if (f.dlc < 8) return
        val control = f.data[0].toInt() and 0xFF
        if (control != 0x20) return
        val totalBytes = f.data[1].toInt() and 0xFF
        val packetsFromHeader = f.data[2].toInt() and 0xFF
        val packetsAlt = f.data[3].toInt() and 0xFF
        val expected = when {
            packetsFromHeader in 1..255 -> packetsFromHeader
            packetsAlt in 1..255 -> packetsAlt
            else -> (totalBytes + 6) / 7
        }
        val pgn = (f.data[5].toInt() and 0xFF) or
                ((f.data[6].toInt() and 0xFF) shl 8) or
                ((f.data[7].toInt() and 0xFF) shl 16)
        bamPgn = pgn
        bamExpected = expected
        bamReceived = 0
        bamCursor = 0
        bamBuf.fill(0)
        if (totalBytes > bamBuf.size || expected <= 0) bamPgn = -1
    }

    private fun onBamDt(f: CanFrame) {
        if (bamPgn < 0 || f.dlc < 8) return
        val seq = f.data[0].toInt() and 0xFF
        if (seq != bamReceived + 1) { bamPgn = -1; return }
        bamReceived = seq
        for (i in 1..7) {
            if (bamCursor < bamBuf.size) bamBuf[bamCursor++] = f.data[i]
        }
        if (bamReceived >= bamExpected) {
            val data = bamBuf.copyOf(bamCursor)
            when (bamPgn) {
                0xFECA -> handleDm1(data, data.size)
                0xFECB -> handleDm2(data, data.size)
                0xFEF7 -> handleVep1(data, data.size)
                0xFEB7 -> handleHrlfс(data, data.size)
                0xFEF4 -> handleTpms(data, data.size)
                0xFEE6 -> handleTd(data, data.size)
            }
            bamPgn = -1
        }
    }

    // -------- DM1 / DM2 --------
    private fun handleDm1(data: ByteArray, dlc: Int) {
        if (dlc < 2) return
        val lamp1 = data[0].toInt() and 0xFF
        val lamps = DtcStore.Lamps(
        mil = (lamp1 shr 6) and 0x03,
        red = (lamp1 shr 4) and 0x03,
        amber = (lamp1 shr 2) and 0x03,
        protect = lamp1 and 0x03
        )
        val list = parseDtcs(data, 2, dlc)
        dtcStore.setActive(list, lamps)
    }

    private fun handleDm2(data: ByteArray, dlc: Int) {
        if (dlc < 2) return
        val list = parseDtcs(data, 2, dlc)
        dtcStore.setInactive(list)
    }

    private fun parseDtcs(data: ByteArray, start: Int, dlc: Int): List<DtcStore.Dtc> {
        val out = mutableListOf<DtcStore.Dtc>()
        var i = start
        while (i + 3 < dlc) {
            val b0 = data[i].toInt() and 0xFF
            val b1 = data[i + 1].toInt() and 0xFF
            val b2 = data[i + 2].toInt() and 0xFF
            val b3 = data[i + 3].toInt() and 0xFF
            val spn = (b0 or (b1 shl 8) or ((b2 and 0xE0) shl 11)) and 0x7FFFF
            val fmi = b2 and 0x1F
            val cm = (b2 shr 5) and 1
            val oc = b3 and 0x7F
            if (spn != 0x7FFFF && spn != 0) {
                out.add(DtcStore.Dtc(spn, fmi, cm, oc))
            }
            i += 4
        }
        return out
    }

    // -------- VEP1 (0xFEF7) --------
    private fun handleVep1(data: ByteArray, dlc: Int) {
        if (dlc < 8) return
        val battRaw = readU16LE(data, 4)
        if (battRaw < 64255) repo.put("can.vep1_battery", battRaw * 0.05f)
        val swRaw = readU16LE(data, 6)
        if (swRaw < 64255) repo.put("can.vep1_switched", swRaw * 0.05f)
    }

    // -------- HRLFC (0xFEB7) --------
    private fun handleHrlfс(data: ByteArray, dlc: Int) {
        if (dlc < 8) return
        val tripRaw = readU32LE(data, 0)
        val totalRaw = readU32LE(data, 4)
        if (tripRaw < 0xFAFFFFFFL) repo.put("can.hrlfc_trip_fuel", tripRaw * 0.001f)
        if (totalRaw < 0xFAFFFFFFL) repo.put("can.hrlfc_total_fuel", totalRaw * 0.001f)
    }

    // -------- TPMS (0xFEF4) — заготовка --------
    private fun handleTpms(data: ByteArray, dlc: Int) {
        // Формат: позиция колеса (byte 0), давление (byte 1, 4 кПа/бит),
        // температура (bytes 2-3, 0.03125 °C/бит, offset -273).
        // Пока пропускаем; добавим по вашему дампу.
    }

    // -------- TD (0xFEE6) — заготовка --------
    private fun handleTd(data: ByteArray, dlc: Int) {
        // TODO: разбор даты/времени по J1939-71 TD1 — уточнить по дампу
    }

    private fun readU16LE(d: ByteArray, off: Int): Int =
        (d[off].toInt() and 0xFF) or ((d[off + 1].toInt() and 0xFF) shl 8)

    private fun readU32LE(d: ByteArray, off: Int): Long =
        (d[off].toLong() and 0xFF) or
        ((d[off + 1].toLong() and 0xFF) shl 8) or
        ((d[off + 2].toLong() and 0xFF) shl 16) or
        ((d[off + 3].toLong() and 0xFF) shl 24)
}