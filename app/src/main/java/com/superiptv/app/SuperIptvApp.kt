package com.superiptv.app

import android.app.Application

class SuperIptvApp : Application() {
    override fun onCreate() {
        super.onCreate()
        AppGraph.init(this)
    }
}
