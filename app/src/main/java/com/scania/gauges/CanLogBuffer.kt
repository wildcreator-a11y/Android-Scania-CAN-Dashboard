package com.scania.gauges

import android.os.Handler
import android.os.Looper
import java.util.concurrent.CopyOnWriteArrayList

class CanLogBuffer(private val capacity: Int = 4000) {
    data class Entry(val timeMs: Long, val id: Int, val dlc: Int, val data: ByteArray) {
        fun hexId(): String = String.format("%08X", id)
        fun hexData(): String = (0 until dlc).joinToString(" ") {
            String.format("%02X", data[it].toInt() and 0xFF)
        }
    }

    private val entries = ArrayDeque<Entry>(capacity)
    private val listeners = CopyOnWriteArrayList<(Entry) -> Unit>()

    @Synchronized
    fun add(e: Entry) {
        if (entries.size >= capacity) entries.removeFirst()
        entries.addLast(e)
        // уведомляем без удержания блокировки
    }

    @Synchronized
    fun snapshot(): List<Entry> = entries.toList()

    @Synchronized
    fun clear() { entries.clear() }

    fun addListener(l: (Entry) -> Unit) { listeners.add(l) }
    fun removeListener(l: (Entry) -> Unit) { listeners.remove(l) }
}