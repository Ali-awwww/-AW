package com.example

import android.app.Application
import com.abumuadh.crashreporter.CrashReporter

class AwApp : Application() {
    override fun onCreate() {
        super.onCreate()
        CrashReporter.install(this, "aw", BuildConfig.VERSION_NAME)
    }
}
