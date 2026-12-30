package com.scania.gauges

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.IBinder
import android.os.PowerManager
import kotlin.math.abs

class CanForegroundService : Service() {
    private companion object {
        const val CHANNEL_ID = "scania_gauges_can"
        const val NOTIFICATION_ID = 1
    }

    private var wakeLock: PowerManager.WakeLock? = null
    @Volatile private var workerRunning = false
    private var workerThread: Thread? = null

    private var lastAppliedBrightness = -1
    private var lastIllPercent = -1
    private var lastBrightnessApplyMs = 0L

    override fun onCreate() {
        super.onCreate()
        if (Build.VERSION.SDK_INT >= 26) {
            val channel = NotificationChannel(
                CHANNEL_ID, "Scania Gauges CAN", NotificationManager.IMPORTANCE_LOW
            ).apply {
                description = "Фоновый мониторинг CAN-шины"
                setShowBadge(false)
            }
            getSystemService(NotificationManager::class.java).createNotificationChannel(channel)
        }
        val pm = getSystemService(Context.POWER_SERVICE) as PowerManager
        wakeLock = pm.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "ScaniaGauges::CanWakeLock").apply {
            acquire()
        }

        val app = application as App
        app.location.start()
        app.overlayManager.syncWidgets()
        startBackgroundLoop(app)
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        val pi = PendingIntent.getActivity(
            this, 0, Intent(this, MainActivity::class.java),
            if (Build.VERSION.SDK_INT >= 23) PendingIntent.FLAG_IMMUTABLE else 0
        )
        val builder = if (Build.VERSION.SDK_INT >= 26) Notification.Builder(this, CHANNEL_ID)
                      else @Suppress("DEPRECATION") Notification.Builder(this)
        val notification = builder
            .setContentTitle("Scania Gauges")
            .setContentText("Фоновый сбор CAN, графики и виджеты")
            .setSmallIcon(R.drawable.ic_launcher_full)
            .setContentIntent(pi)
            .setOngoing(true)
            .build()

        if (Build.VERSION.SDK_INT >= 29) {
            startForeground(NOTIFICATION_ID, notification, ServiceInfo.FOREGROUND_SERVICE_TYPE_CONNECTED_DEVICE)
        } else {
            startForeground(NOTIFICATION_ID, notification)
        }
        return START_STICKY
    }

    private fun startBackgroundLoop(app: App) {
        workerRunning = true
        workerThread = Thread({
            while (workerRunning) {
                try {
                    val swSpd = app.settings.fuelSwitchSpeedKmh
                    app.virtualEngine.onTick(swSpd)

                    val allGauges = app.gaugeStore.all()
                    val tripIds = allGauges.filter { it.gaugeType == "trip" }.map { it.id }
                    if (tripIds.isNotEmpty()) {
                        app.tripStore.updateAll(app.repo, tripIds)
                    }

                    for (cfg in allGauges) {
                        if ((cfg.gaugeType == "digital" && cfg.showGraph) || cfg.gaugeType == "arc_graph") {
                            val raw = app.repo.get(cfg.signalId)
                            val dep = if (cfg.conversionDep.isNotEmpty()) app.repo.get(cfg.conversionDep) else null
                            val conv = cfg.convert(raw, dep, swSpd)
                            if (conv != null) HistoryStore.record(cfg.id, conv)
                        }
                    }

                    app.repo.sendOverridesToEsp(app.settings.espTxIntervalMs)
                    applyAutoBrightness(app)
                    app.overlayManager.refreshValues()

                    Thread.sleep(100)
                } catch (_: InterruptedException) {
                    break
                } catch (_: Exception) {}
            }
        }, "Scania-BgWorker").also { it.start() }
    }

    private fun applyAutoBrightness(app: App) {
        if (!app.settings.autoBrightness) return
        val ill = app.repo.get("esp.ill_pct") ?: return
        if (app.repo.ageMs("esp.ill_pct") > 5000) return
        val p = ill.toInt().coerceIn(0, 100)
        if (p == lastIllPercent) return
        val map = app.settings.brightnessMap()
        if (map.isEmpty()) return
        val step = map.keys.minByOrNull { abs(it - p) } ?: return
        val target = map[step] ?: return
        val now = System.currentTimeMillis()
        if (now - lastBrightnessApplyMs < 500) return
        if (lastAppliedBrightness >= 0 && abs(target - lastAppliedBrightness) < 3) {
            lastIllPercent = p
            return
        }
        app.brightness.setBrightnessRaw(target)
        lastAppliedBrightness = target
        lastIllPercent = p
        lastBrightnessApplyMs = now
    }

    override fun onDestroy() {
        workerRunning = false
        workerThread?.interrupt()
        (application as App).overlayManager.removeAll()
        wakeLock?.let { if (it.isHeld) it.release() }
        super.onDestroy()
    }

    override fun onBind(intent: Intent?): IBinder? = null
}
