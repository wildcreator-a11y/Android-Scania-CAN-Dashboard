package com.scania.gauges

import android.app.Application

class App : Application() {
    lateinit var store: SignalStore
    lateinit var repo: TelemetryRepository
    lateinit var settings: AppSettings
    lateinit var textStore: TextInfoStore
    lateinit var brightness: BrightnessController

    override fun onCreate() {
        super.onCreate()
        store = SignalStore(this)
        repo = TelemetryRepository(store)
        settings = AppSettings(this)
        textStore = TextInfoStore(this)
        brightness = BrightnessController(this)
        repo.attachTextParser(TextInfoParser(textStore))
    }
}