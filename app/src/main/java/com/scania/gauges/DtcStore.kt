package com.scania.gauges

import java.util.concurrent.CopyOnWriteArrayList

class DtcStore {
    data class Dtc(val spn: Int, val fmi: Int, val cm: Int, val oc: Int) {
        fun spnHex(): String = String.format("0x%X", spn)
    }

    data class Lamps(val mil: Int, val red: Int, val amber: Int, val protect: Int) {
        fun name(v: Int): String = when (v) {
            0 -> "off"
            1 -> "on"
            3 -> "n/a"
            else -> "?"
        }
    }

    private val activeList = CopyOnWriteArrayList<Dtc>()
    private val inactiveList = CopyOnWriteArrayList<Dtc>()
    @Volatile var lamps: Lamps = Lamps(3, 3, 3, 3)
        private set
    @Volatile var dm1TimeMs: Long = 0L
        private set
    @Volatile var dm2TimeMs: Long = 0L
        private set

    private val listeners = CopyOnWriteArrayList<() -> Unit>()

    fun active(): List<Dtc> = activeList.toList()
    fun inactive(): List<Dtc> = inactiveList.toList()

    fun setActive(list: List<Dtc>, lamps: Lamps) {
        activeList.clear(); activeList.addAll(list)
        this.lamps = lamps
        dm1TimeMs = System.currentTimeMillis()
        listeners.forEach { it() }
    }

    fun setInactive(list: List<Dtc>) {
        inactiveList.clear(); inactiveList.addAll(list)
        dm2TimeMs = System.currentTimeMillis()
        listeners.forEach { it() }
    }

    fun addListener(l: () -> Unit) { listeners.add(l) }
    fun removeListener(l: () -> Unit) { listeners.remove(l) }
}