package com.scania.gauges

data class CanFrame(
    val id: Int,
    val data: ByteArray,
    val dlc: Int
)