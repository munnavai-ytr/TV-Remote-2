package com.example

import android.app.Application
import com.example.nexremote.core.common.CrashReportStore
import dagger.hilt.android.HiltAndroidApp

@HiltAndroidApp
class NexRemoteApplication : Application() {
  override fun onCreate() {
    CrashReportStore.installUncaughtExceptionHandler(this)
    super.onCreate()
  }
}
