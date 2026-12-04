package com.aksharganji23.plugo

import android.app.Application
import com.aksharganji23.plugo.data.Prefs
import com.aksharganji23.plugo.notify.Notifier

class PlugoApp : Application() {
    override fun onCreate() {
        super.onCreate()
        Prefs.init(this)
        Notifier.createChannels(this)
    }
}
