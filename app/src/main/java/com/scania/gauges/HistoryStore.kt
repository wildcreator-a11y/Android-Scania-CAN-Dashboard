package com.scania.gauges

import java.util.concurrent.ConcurrentHashMap

object HistoryStore {
    const val WINDOW_MS = 10 * 60 * 1000L
    private const val SAMPLE_PERIOD_MS = 1000L
    private const val MAX_POINTS = 650

    private val history = ConcurrentHashMap<String, ArrayDeque<Pair<Long, Float>>>()

    fun record(gaugeId: String, value: Float, nowMs: Long = System.currentTimeMillis()) {
        if (gaugeId.isEmpty() || value.isNaN() || value.isInfinite()) return
        val list = history.getOrPut(gaugeId) { ArrayDeque() }
        synchronized(list) {
            val last = list.lastOrNull()
            if (last == null || nowMs - last.first >= SAMPLE_PERIOD_MS) {
                list.addLast(nowMs to value)
                while (list.size > MAX_POINTS) list.removeFirst()
                while (list.isNotEmpty() && nowMs - list.first().first > WINDOW_MS + 5000L) {
                    list.removeFirst()
                }
            }
        }
    }

    fun snapshot(gaugeId: String): List<Pair<Long, Float>> {
        val list = history[gaugeId] ?: return emptyList()
        synchronized(list) {
            return if (list.size < 2) emptyList() else list.toList()
        }
    }
}

