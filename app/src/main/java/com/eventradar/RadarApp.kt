package com.eventradar

import android.app.Application
import com.eventradar.work.DailyCheckWorker
import com.eventradar.work.Notifier

class RadarApp : Application() {
    override fun onCreate() {
        super.onCreate()
        Notifier.createChannel(this)
        DailyCheckWorker.schedule(this)
    }
}
