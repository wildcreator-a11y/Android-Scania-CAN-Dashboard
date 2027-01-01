package com.scania.gauges

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.hardware.usb.UsbManager
import android.os.Build
import android.os.IBinder
import android.os.PowerManager
import com.hoho.android.usbserial.driver.UsbSerialProber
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
    private var lastNightState = false
    private var brightnessBeforeNight = -1
    private var lastUsbCheckMs = 0L

    private var cachedGaugeVersion = -1L
    private var cachedTripIds: List<String> = emptyList()
    private var cachedFuelAccIds: List<String> = emptyList()

    private var cachedScalarGauges: List<GaugeConfig> = emptyList()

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
        app.mediaTracker.start()
        tryAutoConnectUsbBackground(app)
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
                    val now = System.currentTimeMillis()

                    if (now - lastUsbCheckMs >= 2000L) {
                        lastUsbCheckMs = now
                        tryAutoConnectUsbBackground(app)
			app.location.ensureActive()
                    }

                    val swSpd = app.settings.fuelSwitchSpeedKmh
                    app.virtualEngine.onTick(swSpd)

                    val ver = app.gaugeStore.version
                    if (ver != cachedGaugeVersion) {
                        val all = app.gaugeStore.all()
                        cachedTripIds = all.filter { it.gaugeType == "trip" }.map { it.id }
                        cachedFuelAccIds = all.filter { it.gaugeType == "fuel_acc" }.map { it.id }
			val incCfg = all.firstOrNull { it.gaugeType == "incline" }
			if (incCfg != null) app.virtualEngine.slopeWindowMeters = incCfg.inclineWindowM
			cachedScalarGauges = all.filter {
                            it.gaugeType in listOf("numeric", "bar", "digital", "arc_graph") && it.signalId.isNotEmpty()
                        }
                        cachedGaugeVersion = ver
                    }

                    if (cachedTripIds.isNotEmpty()) {
                        app.tripStore.updateAll(app.repo, cachedTripIds)
                    }

		    if (cachedFuelAccIds.isNotEmpty()) {
		    app.fuelAccStore.updateAll(app.repo, app.gaugeStore, cachedFuelAccIds)
		    }


                    for (i in cachedScalarGauges.indices) {
                        val cfg = cachedScalarGauges[i]
                        val raw = app.repo.get(cfg.signalId) ?: continue
                        val dep = if (cfg.conversionDep.isNotEmpty()) app.repo.get(cfg.conversionDep) else null
                        val conv = cfg.convert(raw, dep, swSpd)
                        if (conv != null) HistoryStore.record(cfg.id, conv, now)
                    }

                    app.repo.sendOverridesToEsp(app.settings.espTxIntervalMs)
                    app.mediaTracker.tick(app.esp)
                    applyAutoBrightness(app)
                    app.overlayManager.refreshValues()

                    Thread.sleep(100)
                } catch (_: InterruptedException) {
                    break
                } catch (_: Exception) {}
            }
        }, "Scania-BgWorker").also { it.start() }
    }
    private fun tryAutoConnectUsbBackground(app: App) {
        val settings = app.settings
        if (app.esp != null && !app.esp!!.isRunning()) {
            app.esp?.close()
            app.esp = null
        }

        val needEsp = (app.esp == null && settings.espVendorId >= 0)
        val needCan = (app.can == null && settings.canEnabled && settings.canVendorId >= 0)
        if (!needEsp && !needCan) return

        val mgr = getSystemService(Context.USB_SERVICE) as? UsbManager ?: return
        val devices = mgr.deviceList.values

        if (needEsp) {
            val dev = devices.firstOrNull {
                it.vendorId == settings.espVendorId && it.productId == settings.espProductId
            }
            if (dev != null && mgr.hasPermission(dev)) {
                val drivers = UsbSerialProber.getDefaultProber().findAllDrivers(mgr)
                val drv = drivers.firstOrNull { it.device == dev }
                if (drv != null) {
                    val client = EspSerialClient()
                    if (client.open(mgr, drv)) {
                        app.esp = client
                        app.repo.attachEsp(client)
                    }
                }
            }
        }

        if (needCan) {
            val dev = devices.firstOrNull {
                it.vendorId == settings.canVendorId && it.productId == settings.canProductId
            }
            if (dev != null && mgr.hasPermission(dev)) {
                val client = GsUsbCanClient(mgr, settings.canBrp())
                client.errorListener = {}
                if (client.open(dev)) {
                    app.can = client
                    app.repo.attachCan(client)
                    app.j1939Client.start()
                }
            }
        }
    }

    private fun applyAutoBrightness(app: App) {
        val ignRaw = app.repo.get("esp.ign") ?: app.repo.get("esp.acc") ?: 0f
        val ignOn = ignRaw > 0.5f
        val nightRaw = app.repo.get("esp.night")
        val isNight = ignOn && (nightRaw != null && app.repo.ageMs("esp.night") < 5000L && nightRaw > 0.5f)

        // 1. Ночной режим Scania (night = 1 при включенном зажигании/ACC)
        if (app.settings.nightModeActionEnabled) {
            if (isNight) {
                if (!lastNightState) {
                    brightnessBeforeNight = app.brightness.getBrightnessRaw().coerceAtLeast(30)
                }
                lastNightState = true
                val blackout = app.settings.nightBlackoutEnabled
                app.overlayManager.setNightBlackoutActive(blackout)

                val minBr = app.settings.minBrightnessRaw()
                val targetBr = if (blackout && !app.overlayManager.isNightWokenTemporarily()) 0 else minBr

                if (lastAppliedBrightness != targetBr) {
                    app.brightness.setBrightnessRaw(targetBr)
                    lastAppliedBrightness = targetBr
                    lastIllPercent = -1
                }
                return
            } else if (lastNightState) {
                lastNightState = false
                app.overlayManager.setNightBlackoutActive(false)
                val restoreBr = if (brightnessBeforeNight > 0) brightnessBeforeNight else 180
                app.brightness.setBrightnessRaw(restoreBr)
                lastAppliedBrightness = -1
                lastIllPercent = -1
                brightnessBeforeNight = -1
            }
        } else if (lastNightState) {
            lastNightState = false
            app.overlayManager.setNightBlackoutActive(false)
            val restoreBr = if (brightnessBeforeNight > 0) brightnessBeforeNight else 180
            app.brightness.setBrightnessRaw(restoreBr)
            lastAppliedBrightness = -1
            lastIllPercent = -1
            brightnessBeforeNight = -1
        }

        // 2. Обычная авто-яркость по ступеням ill_pct (когда night == 0)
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
        if (now - lastBrightnessApplyMs < 350) return
        if (lastAppliedBrightness >= 0 && abs(target - lastAppliedBrightness) < 2) {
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
        val app = application as App
        app.mediaTracker.stop()
        app.overlayManager.removeAll()
        wakeLock?.let { if (it.isHeld) it.release() }
        super.onDestroy()
    }

    override fun onBind(intent: Intent?): IBinder? = null
}
