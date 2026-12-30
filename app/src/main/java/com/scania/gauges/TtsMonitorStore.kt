package com.scania.gauges

import java.util.concurrent.ConcurrentHashMap

class TtsMonitorStore {

    data class CellState(
        val key: String,
        val label: String,
        val val2Bit: Int,       // 0..3 (для 2-битных ячеек) или 0..1 (для битов b0)
        val changedAtMs: Long,
        val lastSeenMs: Long
    )

    // Храним последние сырые байты по номеру блока (0..4)
    private val blockBytes = Array(5) { IntArray(8) { 0x88 } }
    private val blockInitialized = BooleanArray(5) { false }
    private val cells = ConcurrentHashMap<String, CellState>()

    fun onFrame(frame: CanFrame) {
        if (frame.id != 0x18FD7D17 || frame.dlc < 8) return
        val now = System.currentTimeMillis()
        val b0 = frame.data[0].toInt() and 0xFF
        val blk = b0 and 0x0F
        if (blk !in 0..4) return

        val prevInit = blockInitialized[blk]
        val prevB0 = blockBytes[blk][0]

        // 1. Отслеживаем старшие биты байта 0 (например, 0x81 -> 0xA1 дальний свет)
        for (bit in 4..7) {
            val v = (b0 shr bit) and 0x01
            val prevV = (prevB0 shr bit) and 0x01
            val k = "b${blk}_0_bit$bit"
            val old = cells[k]
            val chg = if (prevInit && v != prevV) now else (old?.changedAtMs ?: 0L)
            cells[k] = CellState(
                key = k,
                label = "Блок $blk · b0[$bit]",
                val2Bit = v,
                changedAtMs = chg,
                lastSeenMs = now
            )
        }
        blockBytes[blk][0] = b0

        // 2. Отслеживаем 2-битные ячейки в байтах b1..b7
        for (byteIdx in 1..7) {
            val bVal = frame.data[byteIdx].toInt() and 0xFF
            val prevByte = blockBytes[blk][byteIdx]
            for (pair in 0..3) {
                val shift = pair * 2
                val v2 = (bVal shr shift) and 0x03
                val prevV2 = (prevByte shr shift) and 0x03
                val k = "b${blk}_${byteIdx}_p$pair"
                val old = cells[k]
                val chg = if (prevInit && v2 != prevV2) now else (old?.changedAtMs ?: 0L)
                cells[k] = CellState(
                    key = k,
                    label = "8$blk·b$byteIdx[${shift + 1}:$shift]",
                    val2Bit = v2,
                    changedAtMs = chg,
                    lastSeenMs = now
                )
            }
            blockBytes[blk][byteIdx] = bVal
        }

        blockInitialized[blk] = true
    }

    fun snapshot(): List<CellState> = cells.values.sortedBy { it.key }

    fun clearHighlights() {
        val now = System.currentTimeMillis()
        for ((k, v) in cells) {
            cells[k] = v.copy(changedAtMs = 0L, lastSeenMs = now)
        }
    }
}

