	package com.scania.gauges

import android.app.Application

class App : Application() {
    lateinit var store: SignalStore
    lateinit var repo: TelemetryRepository
    lateinit var settings: AppSettings
    lateinit var textStore: TextInfoStore
    lateinit var brightness: BrightnessController
    lateinit var gaugeStore: GaugeStore
    lateinit var tripStore: TripComputerStore
    lateinit var fuelAccStore: FuelAccountingStore
    lateinit var virtualEngine: VirtualSignalEngine
    lateinit var overlayManager: OverlayWidgetManager
    lateinit var ttsMonitor: TtsMonitorStore
    lateinit var dtcStore: DtcStore
    lateinit var j1939Client: J1939Client
    lateinit var canLog: CanLogBuffer
    lateinit var ascRecorder: AscRecorder
    lateinit var location: LocationClient
    lateinit var mediaTracker: MediaTrackTracker

    var esp: EspSerialClient? = null
    var can: GsUsbCanClient? = null

    override fun onCreate() {
        super.onCreate()
        store = SignalStore(this)
        repo = TelemetryRepository(store)
        settings = AppSettings(this)
        textStore = TextInfoStore(this)
        brightness = BrightnessController(this)
        gaugeStore = GaugeStore(this)
        tripStore = TripComputerStore(this)
        fuelAccStore = FuelAccountingStore(this)
        virtualEngine = VirtualSignalEngine(repo)
        overlayManager = OverlayWidgetManager(this)
        ttsMonitor = TtsMonitorStore()
        dtcStore = DtcStore()
        canLog = CanLogBuffer()
        ascRecorder = AscRecorder(this)
        mediaTracker = MediaTrackTracker(this)
        j1939Client = J1939Client(
            repo = repo,
            dtcStore = dtcStore,
            sender = { canId, data, dlc -> sendRawCan(canId, data, dlc) }
        )
        location = LocationClient(this) { alt ->
            repo.put("gps.altitude", alt)
        }
        repo.attachTextParser(TextInfoParser(textStore))
        repo.attachJ1939(j1939Client)
        repo.attachTtsMonitor(ttsMonitor)
        repo.addRawListener { frame ->
            canLog.add(CanLogBuffer.Entry(
                timeMs = System.currentTimeMillis(),
                id = frame.id,
                dlc = frame.dlc,
                data = frame.data.copyOf(frame.dlc.coerceAtMost(8))
            ))
            ascRecorder.onFrame(frame, isTx = false)
        }
        registerActivityLifecycleCallbacks(object : ActivityLifecycleCallbacks {
            private var startedCount = 0
            override fun onActivityStarted(activity: android.app.Activity) {
                startedCount++
                overlayManager.setAppScreenVisible(startedCount > 0)
            }
            override fun onActivityStopped(activity: android.app.Activity) {
                startedCount = (startedCount - 1).coerceAtLeast(0)
                overlayManager.setAppScreenVisible(startedCount > 0)
            }
            override fun onActivityCreated(a: android.app.Activity, b: android.os.Bundle?) {}
            override fun onActivityResumed(a: android.app.Activity) {}
            override fun onActivityPaused(a: android.app.Activity) {}
            override fun onActivitySaveInstanceState(a: android.app.Activity, b: android.os.Bundle) {}
            override fun onActivityDestroyed(a: android.app.Activity) {}
        })

    }

    fun sendRawCan(canId: Int, data: ByteArray, dlc: Int): Boolean {
        val d = dlc.coerceIn(0, 8)
        val padded = data.copyOf(8)
        val frame = CanFrame(canId and 0x1FFFFFFF, padded, d)
        val ok = can?.sendFrame(canId and 0x1FFFFFFF, padded, d) ?: false
        if (ok) ascRecorder.onFrame(frame, isTx = true)
        return ok
    }
}
