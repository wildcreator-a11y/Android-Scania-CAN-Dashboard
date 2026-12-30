package com.scania.gauges

import android.content.Context
import java.io.BufferedWriter
import java.io.File
import java.io.FileOutputStream
import java.io.OutputStreamWriter
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

class AscRecorder(private val ctx: Context) {
    @Volatile private var writer: BufferedWriter? = null
    @Volatile private var recording = false
    @Volatile private var frameCount = 0L
    @Volatile private var startNs = 0L
    @Volatile private var currentFile: File? = null
    @Volatile var lastError: String? = null
        private set

    fun isRecording(): Boolean = recording
    fun getFrameCount(): Long = frameCount
    fun getCurrentFile(): File? = currentFile
    fun getStartMs(): Long = startNs / 1_000_000L

    @Synchronized
    fun start(): File? {
        if (recording) return currentFile
        lastError = null
        return try {
            val dir = chooseDir()
            if (!dir.exists()) dir.mkdirs()
            if (!dir.exists() || !dir.canWrite()) {
                lastError = "Папка недоступна для записи: ${dir.absolutePath}"
                return null
            }
            val stamp = SimpleDateFormat("yyyyMMdd_HHmmss", Locale.US).format(Date())
            val file = File(dir, "scania_can_$stamp.asc")
            val fos = FileOutputStream(file)
            val bw = OutputStreamWriter(fos, Charsets.US_ASCII).buffered()
            val dateStr = SimpleDateFormat("EEE MMM dd hh:mm:ss.SSS a yyyy", Locale.US).format(Date())
            bw.write("date $dateStr\n")
            bw.write("base hex  timestamps absolute\n")
            bw.write("internal events logged\n")
            bw.write("// version 8.5.0\n")
            bw.write("Begin Triggerblock $dateStr\n")
            bw.write("   0.000000 Start of measurement\n")
            bw.flush()
            writer = bw
            currentFile = file
            frameCount = 0
            startNs = System.nanoTime()
            recording = true
            file
        } catch (e: Exception) {
            lastError = "${e.javaClass.simpleName}: ${e.message}"
            null
        }
    }

    private fun chooseDir(): File {
        // Внутренняя папка приложения — разрешения не нужны.
        val ext = ctx.getExternalFilesDir(null)
        if (ext != null) return ext
        return ctx.filesDir
    }

    @Synchronized
    fun stop() {
        if (!recording) return
        recording = false
        try {
            writer?.flush()
            writer?.close()
        } catch (_: Exception) {}
        writer = null
    }

    @Synchronized
    fun onFrame(frame: CanFrame, isTx: Boolean) {
        if (!recording) return
        val w = writer ?: return
        val elapsedSec = (System.nanoTime() - startNs) / 1_000_000_000.0
        val dir = if (isTx) "Tx" else "Rx"
        val idStr = String.format("%08Xx", frame.id and 0x1FFFFFFF)
        val dlc = frame.dlc.coerceIn(0, 8)
        val dataBytes = (0 until dlc).joinToString(" ") {
            String.format("%02X", frame.data[it].toInt() and 0xFF)
        }
        try {
            w.write(String.format(Locale.US, "%10.6f 1  %-12s %s   d %d %s\n",
                elapsedSec, idStr, dir, dlc, dataBytes))
            frameCount++
            if (frameCount % 200 == 0L) w.flush()
        } catch (e: Exception) {
            lastError = "write: ${e.message}"
        }
    }
}